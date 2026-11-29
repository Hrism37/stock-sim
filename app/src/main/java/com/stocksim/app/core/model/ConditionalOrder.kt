package com.stocksim.app.core.model

import java.math.BigDecimal

/**
 * 价格触发线的类型（用户口语：买入线 / 止损线 / 止盈线）。
 *
 * 语义（股票多头；外汇多头同样的比较方向，空头在 evaluate 时反转）：
 * - [BUY_ENTRY]：空仓时，最新价 **≤** 线 就市价买入；
 * - [STOP_LOSS]：持仓时，最新价 **≤** 线 就市价卖出（风控优先）；
 * - [TAKE_PROFIT]：持仓时，最新价 **≥** 线 就市价卖出。
 */
enum class ConditionalOrderType(val displayName: String) {
    BUY_ENTRY("买入线"),
    STOP_LOSS("止损线"),
    TAKE_PROFIT("止盈线");

    /** UI 里统一叫 label，避免各处再写 displayName。 */
    val label: String get() = displayName
}

enum class ConditionalOrderStatus(val displayName: String) {
    ACTIVE("生效中"),
    TRIGGERED("已触发"),
    CANCELLED("已取消"),
    FAILED("执行失败");

    val label: String get() = displayName
}

/**
 * 一条价格触发线。
 *
 * 价格用 [BigDecimal] 而不是 Double：外汇 5 位小数、日元对 3 位小数都要原样保存，
 * 用 Double 存会在 152.341 vs 152.34 这类边界上把线挪位。
 */
data class ConditionalOrder(
    val id: Long = 0L,
    val symbol: Symbol,
    val type: ConditionalOrderType,
    val triggerPrice: BigDecimal,
    /** 股票买卖股数；外汇暂不使用（由手数面板下单）。 */
    val quantity: Int = 0,
    val status: ConditionalOrderStatus = ConditionalOrderStatus.ACTIVE,
    val note: String? = null,
    val createdAt: Long = 0L,
    val triggeredAt: Long? = null
) {
    /** 152.34100 -> "152.341"（去掉无意义的尾零，不补位）。 */
    fun priceText(): String = triggerPrice.stripTrailingZeros().toPlainString().let {
        // stripTrailingZeros 对整数会得到 1E+2 这样的科学计数法，这里兜底
        if (it.contains('E') || it.contains('e')) triggerPrice.toPlainString() else it
    }
}
