package com.stocksim.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Money

/**
 * 一笔外汇保证金持仓的持久化形态（第 9 轮）。
 *
 * 价格用「定点整数 + 小数位」保存：外汇 5 位、日元对 3 位，Double 会把 0.00001 抹平，
 * 所以宁可存两列。金额继续沿用股票侧的约定：整数分（minorUnits）。
 */
@Entity(tableName = "fx_positions")
data class FxPositionEntity(
    @PrimaryKey val id: Long,
    val pair: String,
    val side: String,
    val microLots: Long,
    val openPriceRaw: Long,
    val openPriceScale: Int,
    val leverage: Int,
    val marginMinor: Long,
    val openedAt: Long,
    val realizedPnlMinor: Long,
    val accountCurrency: String
)

/**
 * 还原模型。未知 pair / 脏数据返回 null，由调用方过滤——不猜标的、不默认币种，
 * 以免把不认识的持仓当成 CNY 仓位算进权益。
 */
fun FxPositionEntity.toModel(): FxPosition? {
    val instrument = FxInstruments.fromPairOrNull(pair) ?: return null
    val fxSide = FxSide.entries.firstOrNull { it.name == side } ?: return null
    val currency = Currency.fromCode(accountCurrency) ?: return null
    return FxPosition(
        id = id,
        instrument = instrument,
        side = fxSide,
        microLots = microLots,
        openPrice = FxPrice(openPriceRaw, openPriceScale),
        leverage = leverage,
        margin = Money(marginMinor),
        openedAt = openedAt,
        realizedPnl = Money(realizedPnlMinor),
        accountCurrency = currency
    )
}

fun FxPosition.toEntity(): FxPositionEntity = FxPositionEntity(
    id = id,
    pair = instrument.pair,
    side = side.name,
    microLots = microLots,
    openPriceRaw = openPrice.raw,
    openPriceScale = openPrice.scale,
    leverage = leverage,
    marginMinor = margin.minorUnits,
    openedAt = openedAt,
    realizedPnlMinor = realizedPnl.minorUnits,
    accountCurrency = accountCurrency.name
)
