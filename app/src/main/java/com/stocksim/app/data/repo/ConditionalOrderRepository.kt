package com.stocksim.app.data.repo

import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

/** 一次触发/执行的记录，用于 UI 提示与日志。 */
data class ConditionalOrderEvent(
    val order: ConditionalOrder,
    val executed: Boolean,
    val message: String
)

/**
 * 价格触发线仓库：买入线 / 止损线 / 止盈线。
 *
 * 判定复用 [com.stocksim.app.core.engine.ConditionalOrderEvaluator]，执行复用 [TradingRepository]，
 * 保证和手动下单走同一条成交、费用、持仓路径。
 */
interface ConditionalOrderRepository {

    fun observeAll(): Flow<List<ConditionalOrder>>

    /** 整组替换某标的的三条线（传 null 表示清掉该条线）。返回给用户的提示文案。 */
    suspend fun saveLines(
        symbol: Symbol,
        buyLine: BigDecimal?,
        stopLoss: BigDecimal?,
        takeProfit: BigDecimal?,
        quantity: Int
    ): String

    suspend fun cancel(orderId: Long): Boolean

    /** 所有生效中的线涉及的标的（含不在自选里的），供后台轮询取行情。 */
    suspend fun activeSymbols(): List<Symbol>

    /** 用最新行情扫一遍所有生效中的线，返回本轮触发结果。 */
    suspend fun evaluate(quotes: Map<Symbol, Quote>): List<ConditionalOrderEvent>
}
