package com.stocksim.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        FxTradeEntity::class
    ],
    version = 2,
    exportSchema = false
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

    companion object {
        const val NAME = "stock_sim.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .fallbackToDestructiveMigration()
                .build()
    }
}
