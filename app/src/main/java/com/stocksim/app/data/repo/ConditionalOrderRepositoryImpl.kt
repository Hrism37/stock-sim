package com.stocksim.app.data.repo

import com.stocksim.app.core.engine.ConditionalOrderEvaluator
import com.stocksim.app.core.engine.OrderResult
import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.ConditionalOrderStatus
import com.stocksim.app.core.model.ConditionalOrderType
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderType
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.local.AppDatabase
import com.stocksim.app.data.local.ConditionalOrderEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.math.BigDecimal

class ConditionalOrderRepositoryImpl(
    private val database: AppDatabase,
    private val tradingRepository: TradingRepository,
    private val now: () -> Long = System::currentTimeMillis
) : ConditionalOrderRepository {

    private val dao get() = database.conditionalOrderDao()

    override fun observeAll(): Flow<List<ConditionalOrder>> =
        dao.observeAll().map { list -> list.map { it.toModel() } }

    override suspend fun saveLines(
        symbol: Symbol,
        buyLine: BigDecimal?,
        stopLoss: BigDecimal?,
        takeProfit: BigDecimal?,
        quantity: Int
    ): String {
        dao.deleteForSymbol(symbol.key)
        val lines = buildList {
            buyLine?.let { add(ConditionalOrderType.BUY_ENTRY to it) }
            stopLoss?.let { add(ConditionalOrderType.STOP_LOSS to it) }
            takeProfit?.let { add(ConditionalOrderType.TAKE_PROFIT to it) }
        }
        for ((type, price) in lines) {
            dao.insert(
                ConditionalOrderEntity(
                    symbolKey = symbol.key,
                    market = symbol.market.name,
                    code = symbol.code,
                    type = type.name,
                    triggerPrice = price.stripTrailingZeros().toPlainString(),
                    quantity = quantity,
                    status = ConditionalOrderStatus.ACTIVE.name,
                    note = null,
                    createdAt = now(),
                    triggeredAt = null
                )
            )
        }
        return if (lines.isEmpty()) "已清除 ${symbol.code} 的价格线" else "已保存 ${lines.size} 条价格线"
    }

    override suspend fun cancel(orderId: Long): Boolean = dao.deleteById(orderId) > 0

    override suspend fun activeSymbols(): List<Symbol> =
        dao.active().map { it.toModel().symbol }.distinct()

    override suspend fun evaluate(quotes: Map<Symbol, Quote>): List<ConditionalOrderEvent> {
        val active = dao.active()
        if (active.isEmpty()) return emptyList()
        val account = tradingRepository.accountState()
        val events = mutableListOf<ConditionalOrderEvent>()
        active.groupBy { it.symbolKey }.forEach { (symbolKey, entities) ->
            val symbol = entities.first().toModel().symbol
            val quote = quotes[symbol] ?: return@forEach
            // 外汇保证金在第 9 轮接入持仓模型后启用触发；现在只保存不执行，避免误动股票钱包。
            if (symbol.market == Market.FX) return@forEach
            val price = BigDecimal.valueOf(quote.latestPrice)
            val position = account.positions[symbol]
            val hasPosition = (position?.quantity ?: 0) > 0
            val picked = ConditionalOrderEvaluator.selectToTrigger(
                orders = entities.map { it.toModel() },
                latestPrice = price,
                hasPosition = hasPosition
            ) ?: return@forEach

            val side = if (picked.type == ConditionalOrderType.BUY_ENTRY) OrderSide.BUY else OrderSide.SELL
            val quantity = if (side == OrderSide.BUY) {
                picked.quantity
            } else {
                position?.availableQuantity?.takeIf { it > 0 } ?: position?.quantity ?: 0
            }
            if (quantity <= 0) {
                events += ConditionalOrderEvent(picked, executed = false, message = "${picked.type.displayName}触发，可卖数量为 0（T+1 冻结）")
                return@forEach
            }
            val request = PlaceOrderRequest(
                symbol = symbol,
                side = side,
                quantity = quantity,
                orderType = OrderType.MARKET
            )
            when (val result = tradingRepository.placeOrder(request, quote)) {
                is OrderResult.Filled -> {
                    dao.markStatus(picked.id, ConditionalOrderStatus.TRIGGERED.name, now())
                    events += ConditionalOrderEvent(
                        picked,
                        executed = true,
                        message = "${picked.type.displayName} ${picked.priceText()} 触发，已${if (side == OrderSide.BUY) "买入" else "卖出"} ${quantity} 股"
                    )
                }
                is OrderResult.Rejected -> {
                    // 交易时段/停牌/涨跌停/资金不足等：保留生效状态，等下一轮行情再试。
                    events += ConditionalOrderEvent(
                        picked,
                        executed = false,
                        message = "${picked.type.displayName}触发但下单被拒：${result.message}"
                    )
                }
                is OrderResult.Pending -> events += ConditionalOrderEvent(
                    picked,
                    executed = false,
                    message = "${picked.type.displayName}触发但订单进入挂单，等待成交"
                )
            }
        }
        return events
    }

    private fun ConditionalOrderEntity.toModel(): ConditionalOrder = ConditionalOrder(
        id = id,
        symbol = Symbol(Market.valueOf(market), code),
        type = ConditionalOrderType.valueOf(type),
        triggerPrice = runCatching { BigDecimal(triggerPrice) }.getOrDefault(BigDecimal.ZERO),
        quantity = quantity,
        status = ConditionalOrderStatus.valueOf(status),
        note = note,
        createdAt = createdAt,
        triggeredAt = triggeredAt
    )
}
