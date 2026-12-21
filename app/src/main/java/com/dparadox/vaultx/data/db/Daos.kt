package com.dparadox.vaultx.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface TrashDao {
    @Query("SELECT * FROM recycle_bin ORDER BY deletedAt DESC") fun all(): Flow<List<TrashItem>>
    @Query("SELECT * FROM recycle_bin") suspend fun list(): List<TrashItem>
    @Insert suspend fun insert(i: TrashItem)
    @Delete suspend fun delete(i: TrashItem)
}

@Dao
interface FavDao {
    @Query("SELECT * FROM recents ORDER BY openedAt DESC LIMIT 15") fun recents(): Flow<List<Recent>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addRecent(r: Recent)
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC") fun favorites(): Flow<List<Favorite>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addFav(f: Favorite)
    @Query("DELETE FROM favorites WHERE path = :p") suspend fun removeFav(p: String)
    @Query("SELECT COUNT(*) FROM favorites WHERE path = :p") suspend fun isFav(p: String): Int
}

@Dao
interface ShareDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(s: ShareLink)
    @Query("UPDATE share_links SET active = 0 WHERE id = :id") suspend fun deactivate(id: String)
    @Query("UPDATE share_links SET active = 0") suspend fun deactivateAll()
}

@Dao
interface LogDao {
    @Insert suspend fun insert(l: AccessLog)
    @Query("SELECT * FROM access_logs WHERE linkId = :id ORDER BY at DESC LIMIT 500") suspend fun forLink(id: String): List<AccessLog>
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items ORDER BY addedAt DESC") fun all(): Flow<List<VaultItem>>
    @Insert suspend fun insert(v: VaultItem)
    @Delete suspend fun delete(v: VaultItem)
}

@Dao
interface OpLogDao {
    @Query("SELECT * FROM operation_log ORDER BY at DESC LIMIT 200") fun all(): Flow<List<OperationLog>>
    @Insert suspend fun insert(o: OperationLog)
    @Query("DELETE FROM operation_log WHERE id NOT IN (SELECT id FROM operation_log ORDER BY at DESC LIMIT 500)") suspend fun prune()
    @Query("DELETE FROM operation_log") suspend fun clear()
}
