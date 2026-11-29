package com.stocksim.app.data

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Money
import com.stocksim.app.data.local.FxPositionEntity
import com.stocksim.app.data.local.toEntity
import com.stocksim.app.data.local.toModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 只测实体↔模型的往返与脏数据防御，不需要 Room，纯 JVM 运行。 */
class FxPositionMappingTest {

    @Test
    fun roundTrip_preservesEveryField() {
        val position = FxPosition(
            id = 1_764_241_234_567L,
            instrument = FxInstruments.EURUSD,
            side = FxSide.SELL,
            microLots = 250_000L,
            openPrice = FxPrice(108_456L, 5),
            leverage = 30,
            margin = Money(36_152L),
            openedAt = 1_764_241_234_567L,
            realizedPnl = Money(-1_234L),
            accountCurrency = Currency.CNY
        )

        val restored = position.toEntity().toModel()

        assertEquals(position, restored)
        assertEquals(108_456L, restored!!.openPrice.raw)
        assertEquals(5, restored.openPrice.scale)
        assertEquals("1.08456", restored.openPrice.toDisplayString())
        assertEquals(-1_234L, restored.realizedPnl.minorUnits)
    }

    @Test
    fun unknownPair_returnsNull() {
        val entity = sampleEntity().copy(pair = "XAUUSD")
        assertNull(entity.toModel())
    }

    @Test
    fun unknownSide_returnsNull() {
        val entity = sampleEntity().copy(side = "HEDGE")
        assertNull(entity.toModel())
    }

    @Test
    fun unknownAccountCurrency_returnsNull() {
        val entity = sampleEntity().copy(accountCurrency = "XXX")
        assertNull(entity.toModel())
    }

    @Test
    fun realizedPnl_keepsNegativeSignAcrossRoundTrip() {
        val entity = sampleEntity().copy(realizedPnlMinor = -250_000L)

        val model = entity.toModel()!!

        assertEquals(-250_000L, model.realizedPnl.minorUnits)
        assertEquals(entity, model.toEntity())
    }

    @Test
    fun priceRawAndScale_surviveForJpyPair() {
        val entity = sampleEntity().copy(
            pair = "USDJPY",
            openPriceRaw = 152_341L,
            openPriceScale = 3
        )

        val model = entity.toModel()!!

        assertEquals("152.341", model.openPrice.toDisplayString())
        assertEquals(entity, model.toEntity())
    }

    private fun sampleEntity(): FxPositionEntity = FxPositionEntity(
        id = 42L,
        pair = "EURUSD",
        side = FxSide.BUY.name,
        microLots = 10_000L,
        openPriceRaw = 108_456L,
        openPriceScale = 5,
        leverage = 30,
        marginMinor = 36_152L,
        openedAt = 1_764_241_000_000L,
        realizedPnlMinor = 0L,
        accountCurrency = Currency.CNY.name
    )
}
