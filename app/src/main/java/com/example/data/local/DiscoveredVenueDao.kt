package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DiscoveredVenueDao {
    @Query("SELECT * FROM discovered_venues ORDER BY volume24hUsd DESC, firstDiscoveredAtMs DESC")
    fun observeAllDiscoveredVenues(): Flow<List<DiscoveredVenueEntity>>

    @Query("SELECT * FROM discovered_venues ORDER BY volume24hUsd DESC, firstDiscoveredAtMs DESC")
    suspend fun getAllSnapshot(): List<DiscoveredVenueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(venue: DiscoveredVenueEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(venues: List<DiscoveredVenueEntity>)

    @Query("UPDATE discovered_venues SET listingAlertSent = 1 WHERE venueId = :venueId")
    suspend fun markAlertSent(venueId: String)
    @Query("DELETE FROM discovered_venues WHERE venueId IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    suspend fun deleteByIdsChunked(ids: List<String>) {
        ids.chunked(500).forEach { chunk ->
            if (chunk.isNotEmpty()) deleteByIds(chunk)
        }
    }


    @Query("DELETE FROM discovered_venues")
    suspend fun clearAll()
}
