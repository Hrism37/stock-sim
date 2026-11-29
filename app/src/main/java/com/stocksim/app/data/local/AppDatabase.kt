package com.stocksim.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        QuoteCacheEntity::class,
        KlineCacheEntity::class,
        WatchlistEntity::class,
        OrderEntity::class,
        FillEntity::class,
        PositionEntity::class,
        WalletEntity::class,
        CashLedgerEntity::class,
        SnapshotEntity::class,
        FxTradeEntity::class,
        FxQuoteEntity::class,
        FxKlineEntity::class,
        ConditionalOrderEntity::class,
        FxPositionEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun quoteCacheDao(): QuoteCacheDao
    abstract fun klineCacheDao(): KlineCacheDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun orderDao(): OrderDao
    abstract fun fillDao(): FillDao
    abstract fun positionDao(): PositionDao
    abstract fun walletDao(): WalletDao
    abstract fun cashLedgerDao(): CashLedgerDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun fxTradeDao(): FxTradeDao
    abstract fun fxQuoteDao(): FxQuoteDao
    abstract fun fxKlineDao(): FxKlineDao
    abstract fun conditionalOrderDao(): ConditionalOrderDao
    abstract fun fxPositionDao(): FxPositionDao

    companion object {
        const val NAME = "stock_sim.db"

        /**
         * v2 → v3：新增外汇行情缓存两张表。
         * G-1 要求 SQL 与 Room 生成的 schema 严格一致（列名、类型、非空、主键、唯一索引），
         * 否则 Room 打开数据库时会抛 IllegalStateException。
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `fx_quotes` ("
                        + "`pair` TEXT NOT NULL, "
                        + "`base` TEXT NOT NULL, "
                        + "`quote` TEXT NOT NULL, "
                        + "`displayName` TEXT NOT NULL, "
                        + "`mid` REAL NOT NULL, "
                        + "`prevClose` REAL NOT NULL, "
                        + "`bid` REAL NOT NULL, "
                        + "`ask` REAL NOT NULL, "
                        + "`changePercent` REAL NOT NULL, "
                        + "`timestampMillis` INTEGER NOT NULL, "
                        + "`fetchedAt` INTEGER NOT NULL, "
                        + "PRIMARY KEY(`pair`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `fx_klines` ("
                        + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                        + "`pair` TEXT NOT NULL, "
                        + "`period` TEXT NOT NULL, "
                        + "`date` TEXT NOT NULL, "
                        + "`open` REAL NOT NULL, "
                        + "`high` REAL NOT NULL, "
                        + "`low` REAL NOT NULL, "
                        + "`close` REAL NOT NULL, "
                        + "`volume` INTEGER NOT NULL, "
                        + "`fetchedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_fx_klines_pair_period_date` "
                        + "ON `fx_klines` (`pair`, `period`, `date`)"
                )
            }
        }

        /** v3 → v4：新增价格触发线（买入线 / 止损线 / 止盈线）表。 */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `conditional_orders` ("
                        + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                        + "`symbolKey` TEXT NOT NULL, "
                        + "`market` TEXT NOT NULL, "
                        + "`code` TEXT NOT NULL, "
                        + "`type` TEXT NOT NULL, "
                        + "`triggerPrice` TEXT NOT NULL, "
                        + "`quantity` INTEGER NOT NULL, "
                        + "`status` TEXT NOT NULL, "
                        + "`note` TEXT, "
                        + "`createdAt` INTEGER NOT NULL, "
                        + "`triggeredAt` INTEGER)"
                )
            }
        }

        /**
         * v4 → v5：新增外汇保证金持仓表。
         * id 不是 autoGenerate：开仓时由仓库层用 openedAt 生成并写入，平仓删行。
         * 列名/类型必须与 [FxPositionEntity] 完全一致，否则 Room 校验 schema 会失败。
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `fx_positions` ("
                        + "`id` INTEGER PRIMARY KEY NOT NULL, "
                        + "`pair` TEXT NOT NULL, "
                        + "`side` TEXT NOT NULL, "
                        + "`microLots` INTEGER NOT NULL, "
                        + "`openPriceRaw` INTEGER NOT NULL, "
                        + "`openPriceScale` INTEGER NOT NULL, "
                        + "`leverage` INTEGER NOT NULL, "
                        + "`marginMinor` INTEGER NOT NULL, "
                        + "`openedAt` INTEGER NOT NULL, "
                        + "`realizedPnlMinor` INTEGER NOT NULL, "
                        + "`accountCurrency` TEXT NOT NULL)"
                )
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
    }
}
