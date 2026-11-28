package com.stocksim.app.data.provider

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.data.remote.HttpFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 实时汇率：只用公开免费接口，按顺序降级，全部失败返回 null（绝不 1:1 冒充）。
 *
 * 1. Frankfurter（欧洲央行参考汇率，工作日 16:00 CET 更新）
 * 2. fawazahmed0/currency-api（每日更新，无速率限制）
 * 3. open.er-api.com（备用）
 *
 * 每个源都返回“1 USD 兑多少外币”，这里统一换算成「1 外币 = ? CNY」：
 * 外币/人民币 = 美元/人民币 ÷ 美元/该外币。
 */
object FxRateProvider {

    private val json = Json { ignoreUnknownKeys = true }

    private const val PROVIDER_ID = "fx"

    /** 除 USD 之外要抓取的币种（USD/CNY 本身也由这些响应得出）。 */
    private val SYMBOLS: List<Currency> = listOf(
        Currency.CNY, Currency.AUD, Currency.JPY, Currency.GBP,
        Currency.EUR, Currency.CHF, Currency.HKD
    )
    private val SYMBOL_LIST: String = SYMBOLS.joinToString(",") { it.code }

    private const val FRANKFURTER =
        "https://api.frankfurter.dev/v1/latest?base=USD&symbols="
    private const val FAWAZ =
        "https://unpkg.com/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json"
    private const val ER_API = "https://open.er-api.com/v6/latest/USD"

    suspend fun fetch(now: () -> Long = System::currentTimeMillis): FxRates? {
        val api = runCatching { fetchErShape(FRANKFURTER + SYMBOL_LIST) }.getOrNull()
            ?: runCatching { fetchFawaz() }.getOrNull()
            ?: runCatching { fetchErShape(ER_API) }.getOrNull()
            ?: return null
        return FxRates(
            cny = api.first,
            providerId = "$PROVIDER_ID:${api.second}",
            fetchedAt = now()
        )
    }

    /** 返回（各币种兑 CNY 的汇率，数据源名）。 */
    private suspend fun fetchErShape(url: String): Pair<Map<Currency, BigDecimal>, String>? {
        val text = HttpFactory.getText(url)
        val root = json.parseToJsonElement(text).jsonObject
        val rates = root["rates"] as? JsonObject ?: return null
        val source = when {
            url.contains("frankfurter") -> "frankfurter"
            url.contains("er-api") -> "er-api"
            else -> "fx"
        }
        return crossRates(rates, source, lowercaseKeys = false)
    }

    private suspend fun fetchFawaz(): Pair<Map<Currency, BigDecimal>, String>? {
        val text = HttpFactory.getText(FAWAZ)
        val root = json.parseToJsonElement(text).jsonObject
        val usd = root["usd"] as? JsonObject ?: return null
        return crossRates(usd, "fawazahmed0", lowercaseKeys = true)
    }

    /** 把「每美元多少外币」的表换算成「每单位外币多少人民币」。 */
    private fun crossRates(
        rates: JsonObject,
        source: String,
        lowercaseKeys: Boolean
    ): Pair<Map<Currency, BigDecimal>, String>? {
        fun perUsd(currency: Currency): BigDecimal? {
            val key = if (lowercaseKeys) currency.code.lowercase() else currency.code
            val value = (rates[key] as? JsonPrimitive)?.doubleOrNull ?: return null
            if (!value.isFinite() || value <= 0.0) return null
            return BigDecimal.valueOf(value)
        }
        val cnyPerUsd = perUsd(Currency.CNY) ?: return null
        val map = linkedMapOf<Currency, BigDecimal>()
        map[Currency.USD] = cnyPerUsd.setScale(4, RoundingMode.HALF_UP)
        for (currency in SYMBOLS) {
            val per = perUsd(currency) ?: continue
            map[currency] = cnyPerUsd.divide(per, 6, RoundingMode.HALF_UP)
        }
        return map to source
    }
}
