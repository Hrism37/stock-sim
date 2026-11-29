package com.stocksim.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface QuoteCacheDao {
    @Query("SELECT * FROM quote_cache WHERE symbolKey IN (:keys)")
    suspend fun getQuotes(keys: List<String>): List<QuoteCacheEntity>

    @Upsert
    suspend fun upsertAll(entities: List<QuoteCacheEntity>)

    @Query("SELECT COUNT(*) FROM quote_cache")
    suspend fun count(): Int

    @Query("DELETE FROM quote_cache")
    suspend fun clear()
}

@Dao
interface KlineCacheDao {
    @Query(
        "SELECT * FROM kline_cache WHERE symbolKey = :key AND period = :period " +
            "ORDER BY date DESC LIMIT :limit"
    )
    suspend fun getRecent(key: String, period: String, limit: Int): List<KlineCacheEntity>

    @Query(
        "SELECT MAX(fetchedAt) FROM kline_cache WHERE symbolKey = :key AND period = :period"
    )
    suspend fun latestFetchedAt(key: String, period: String): Long?

    @Upsert
    suspend fun upsertAll(entities: List<KlineCacheEntity>)

    @Query("DELETE FROM kline_cache WHERE symbolKey = :key AND period = :period")
    suspend fun clearFor(key: String, period: String)
}

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watchlist ORDER BY sortOrder ASC, addedAt ASC")
    fun observeAll(): Flow<List<WatchlistEntity>>

    @Query("SELECT * FROM watchlist ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun getAll(): List<WatchlistEntity>

    @Query("SELECT COUNT(*) FROM watchlist")
    suspend fun count(): Int

    @Query("SELECT MAX(sortOrder) FROM watchlist")
    suspend fun maxSortOrder(): Int?

    @Upsert
    suspend fun upsert(entity: WatchlistEntity)

    @Query("DELETE FROM watchlist WHERE symbolKey = :key")
    suspend fun delete(key: String)
}

@Dao
interface OrderDao {
    @Query("SELECT * FROM orders ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders ORDER BY createdAt DESC, id DESC")
    suspend fun getAll(): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE status = 'PENDING' ORDER BY createdAt ASC, id ASC")
    suspend fun pending(): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun byId(id: Long): OrderEntity?

    @Insert
    suspend fun insert(entity: OrderEntity): Long

    @Update
    suspend fun update(entity: OrderEntity)

    @Query("DELETE FROM orders")
    suspend fun clear()
}

@Dao
interface FillDao {
    @Query("SELECT * FROM fills ORDER BY filledAt DESC, id DESC")
    fun observeAll(): Flow<List<FillEntity>>

    @Query("SELECT * FROM fills ORDER BY filledAt DESC, id DESC")
    suspend fun getAll(): List<FillEntity>

    @Insert
    suspend fun insert(entity: FillEntity): Long

    /** 已实现盈亏合计（按市场过滤：ASHARE→CNY 账户，US→USD 账户）。 */
    @Query(
        "SELECT COALESCE(SUM(realizedPnlMinor), 0) FROM fills " +
            "WHERE market = :market AND side = 'SELL'"
    )
    suspend fun realizedSum(market: String): Long

    @Query("DELETE FROM fills")
    suspend fun clear()
}

@Dao
interface PositionDao {
    @Query("SELECT * FROM positions ORDER BY symbolKey ASC")
    fun observeAll(): Flow<List<PositionEntity>>

    @Query("SELECT * FROM positions ORDER BY symbolKey ASC")
    suspend fun getAll(): List<PositionEntity>

    @Query("SELECT * FROM positions WHERE symbolKey = :key")
    suspend fun byKey(key: String): PositionEntity?

    @Upsert
    suspend fun upsert(entity: PositionEntity)

    @Query("DELETE FROM positions WHERE symbolKey = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM positions")
    suspend fun clear()
}

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallets ORDER BY currency ASC")
    fun observeAll(): Flow<List<WalletEntity>>

    @Query("SELECT * FROM wallets ORDER BY currency ASC")
    suspend fun getAll(): List<WalletEntity>

    @Query("SELECT * FROM wallets WHERE currency = :currency")
    suspend fun byCurrency(currency: String): WalletEntity?

    @Upsert
    suspend fun upsert(entity: WalletEntity)

    @Query("DELETE FROM wallets")
    suspend fun clear()
}

@Dao
interface CashLedgerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CashLedgerEntity): Long

    @Query("DELETE FROM cash_ledger")
    suspend fun clear()
}

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM snapshots ORDER BY day ASC")
    fun observeAll(): Flow<List<SnapshotEntity>>

    @Query("SELECT * FROM snapshots ORDER BY day ASC")
    suspend fun getAll(): List<SnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SnapshotEntity): Long
}

@Dao
interface FxTradeDao {
    @Query("SELECT * FROM fx_trades ORDER BY at DESC, id DESC")
    fun observeAll(): Flow<List<FxTradeEntity>>

    @Query("SELECT * FROM fx_trades ORDER BY at DESC, id DESC")
    suspend fun getAll(): List<FxTradeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: FxTradeEntity): Long

    @Query("DELETE FROM fx_trades")
    suspend fun clear()
}

@Dao
interface FxQuoteDao {
    @Query("SELECT * FROM fx_quotes ORDER BY pair ASC")
    fun observeAll(): Flow<List<FxQuoteEntity>>

    @Query("SELECT * FROM fx_quotes ORDER BY pair ASC")
    suspend fun getAll(): List<FxQuoteEntity>

    @Query("SELECT * FROM fx_quotes WHERE pair = :pair")
    suspend fun get(pair: String): FxQuoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FxQuoteEntity>)

    @Query("DELETE FROM fx_quotes")
    suspend fun clear()
}

@Dao
interface FxKlineDao {
    @Query("SELECT * FROM fx_klines WHERE pair = :pair AND period = :period ORDER BY date ASC")
    suspend fun get(pair: String, period: String): List<FxKlineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FxKlineEntity>)

    @Query("DELETE FROM fx_klines WHERE pair = :pair AND period = :period")
    suspend fun clear(pair: String, period: String)
}

@Dao
interface ConditionalOrderDao {
    @Query("SELECT * FROM conditional_orders ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ConditionalOrderEntity>>

    @Query("SELECT * FROM conditional_orders WHERE status = 'ACTIVE'")
    suspend fun active(): List<ConditionalOrderEntity>

    @Query("SELECT * FROM conditional_orders ORDER BY createdAt DESC")
    suspend fun getAll(): List<ConditionalOrderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConditionalOrderEntity): Long

    @Query("DELETE FROM conditional_orders WHERE symbolKey = :symbolKey")
    suspend fun deleteForSymbol(symbolKey: String)

    @Query("DELETE FROM conditional_orders WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("UPDATE conditional_orders SET status = :status, triggeredAt = :triggeredAt WHERE id = :id")
    suspend fun markStatus(id: Long, status: String, triggeredAt: Long?)

    @Query("DELETE FROM conditional_orders")
    suspend fun clear()
}

/** 外汇保证金持仓（第 9 轮）：id 由开仓时生成，平仓即删行。 */
@Dao
interface FxPositionDao {
    @Query("SELECT * FROM fx_positions ORDER BY openedAt DESC, id DESC")
    fun observeAll(): Flow<List<FxPositionEntity>>

    @Query("SELECT * FROM fx_positions ORDER BY openedAt ASC, id ASC")
    suspend fun getAll(): List<FxPositionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<FxPositionEntity>)

    @Upsert
    suspend fun upsert(entity: FxPositionEntity)

    @Query("DELETE FROM fx_positions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM fx_positions")
    suspend fun clear()
}
