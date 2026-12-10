package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SeenDexOrderDao {
    @Query("SELECT * FROM seen_dex_orders ORDER BY lastUpdatedAtMs DESC LIMIT 1500")
    fun observeAllSeenDexOrders(): Flow<List<SeenDexOrderEntity>>

    @Query("SELECT * FROM seen_dex_orders ORDER BY lastUpdatedAtMs DESC LIMIT 1500")
    suspend fun getAllSnapshot(): List<SeenDexOrderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<SeenDexOrderEntity>)

    @Query("DELETE FROM seen_dex_orders WHERE lastUpdatedAtMs < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long)

    @Query("DELETE FROM seen_dex_orders")
    suspend fun clearAll()
}
