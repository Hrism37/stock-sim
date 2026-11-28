package com.stocksim.app.data.provider.fx

import com.stocksim.app.core.model.Currency
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 汇率解析（三个源共用一套字段路径，集中在这里）。
 *
 * - Frankfurter latest：`{"amount":1.0,"base":"USD","date":"2026-11-27","rates":{"CNY":6.6544,...}}`
 * - Frankfurter 区间：`{"base":"USD","rates":{"2026-11-27":{"CNY":7.08,...}}}`
 * - open.er-api：`{"result":"success","rates":{"CNY":7.1,...}}`
 * - fawazahmed0：`{"date":"2026-11-27","usd":{"cny":7.09,...}}`（键为小写币种代码）
 *
 * 三个源都给出「1 USD 兑多少外币」，统一换算成「1 外币 = ? CNY」。
 */
object FxRateParsing {

    private val json = Json { ignoreUnknownKeys = true }

    /** 交叉校验阈值：两源价差超过 0.5% 时以 ECB（Frankfurter）为准。 */
    const val CROSS_CHECK_TOLERANCE: Double = 0.005

    data class UsdRates(val date: String?, val perUsd: Map<Currency, BigDecimal>)

    fun parseFrankfurterLatest(text: String): UsdRates? = parseLatestShape(text, lowercaseKeys = false)

    fun parseErApi(text: String): UsdRates? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val result = (root["result"] as? JsonPrimitive)?.content
        if (result != null && result != "success") return null
        return parseLatestShape(text, lowercaseKeys = false)
    }

    fun parseFawazLatest(text: String): UsdRates? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val date = (root["date"] as? JsonPrimitive)?.content
        val usd = root["usd"] as? JsonObject ?: return null
        return UsdRates(date, extractPerUsd(usd, lowercaseKeys = true))
    }

    /** Frankfurter 历史区间：按日期返回，用于 52 周高低与回溯日线。 */
    fun parseFrankfurterRange(text: String): List<UsdRates> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val rates = root["rates"] as? JsonObject ?: return emptyList()
        return rates.entries.mapNotNull { (date, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            val perUsd = extractPerUsd(obj, lowercaseKeys = false)
            if (perUsd.isEmpty()) null else UsdRates(date, perUsd)
        }.sortedBy { it.date }
    }

    /** 每单位外币可兑换多少 CNY（CNY 自己为 1）。 */
    fun crossToCny(perUsd: Map<Currency, BigDecimal>): Map<Currency, BigDecimal> {
        val cnyPerUsd = perUsd[Currency.CNY]?.takeIf { it.signum() > 0 } ?: return emptyMap()
        val out = linkedMapOf<Currency, BigDecimal>()
        out[Currency.CNY] = BigDecimal.ONE
        out[Currency.USD] = cnyPerUsd
        for (currency in Currency.entries) {
            if (currency == Currency.CNY || currency == Currency.USD) continue
            val per = perUsd[currency]?.takeIf { it.signum() > 0 } ?: continue
            out[currency] = cnyPerUsd.divide(per, 6, RoundingMode.HALF_UP)
        }
        return out
    }

    /** 两源价差是否在容差内（|a-b|/a ≤ 0.5%）。 */
    fun withinTolerance(reference: BigDecimal, candidate: BigDecimal): Boolean {
        if (reference.signum() <= 0 || candidate.signum() <= 0) return false
        val diff = reference.subtract(candidate).abs().divide(reference, 8, RoundingMode.HALF_UP)
        return diff <= BigDecimal.valueOf(CROSS_CHECK_TOLERANCE)
    }

    private fun parseLatestShape(text: String, lowercaseKeys: Boolean): UsdRates? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val rates = root["rates"] as? JsonObject ?: return null
        val date = (root["date"] as? JsonPrimitive)?.content
        val perUsd = extractPerUsd(rates, lowercaseKeys)
        return if (perUsd.isEmpty()) null else UsdRates(date, perUsd)
    }

    private fun extractPerUsd(rates: JsonObject, lowercaseKeys: Boolean): Map<Currency, BigDecimal> {
        val out = linkedMapOf<Currency, BigDecimal>()
        for (currency in Currency.entries) {
            val key = if (lowercaseKeys) currency.code.lowercase() else currency.code
            val value = (rates[key] as? JsonPrimitive)?.doubleOrNull ?: continue
            if (!value.isFinite() || value <= 0.0) continue
            out[currency] = BigDecimal.valueOf(value)
        }
        return out
    }
}
