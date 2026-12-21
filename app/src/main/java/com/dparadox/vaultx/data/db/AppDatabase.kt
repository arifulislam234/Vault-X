package com.dparadox.vaultx.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [TrashItem::class, Favorite::class, Recent::class,
        ShareLink::class, AccessLog::class, VaultItem::class, OperationLog::class],
    version = 7, exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trashDao(): TrashDao
    abstract fun favDao(): FavDao
    abstract fun shareDao(): ShareDao
    abstract fun logDao(): LogDao
    abstract fun vaultDao(): VaultDao
    abstract fun opLogDao(): OpLogDao
}
