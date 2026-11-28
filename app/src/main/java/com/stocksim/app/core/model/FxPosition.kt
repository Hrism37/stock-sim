package com.stocksim.app.core.model

/** 外汇持仓方向。BUY 买 base 卖 quote，SELL 反之。 */
enum class FxSide(val label: String) {
    BUY("多"),
    SELL("空");

    val isBuy: Boolean get() = this == BUY
}

/**
 * 一笔外汇保证金持仓。
 *
 * [margin] 是从账户币种钱包冻结的保证金；[openPrice] 是**成交价**（BUY 为 ask、SELL 为 bid），
 * 因此刚开仓就会因为点差产生浮亏，测试要覆盖这一点。
 */
data class FxPosition(
    val id: Long = 0L,
    val instrument: FxInstrument,
    val side: FxSide,
    val microLots: Long,
    val openPrice: FxPrice,
    val leverage: Int,
    val margin: Money,
    val openedAt: Long = 0L,
    val realizedPnl: Money = Money.ZERO,
    val accountCurrency: Currency = Currency.CNY
) {
    /** 手数（0.10 手 → "0.10"），展示用。 */
    val lotsText: String get() = java.math.BigDecimal.valueOf(microLots, 6).stripTrailingZeros().toPlainString()
}
