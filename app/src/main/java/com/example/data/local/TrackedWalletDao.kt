package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackedWalletDao {
    @Query("SELECT * FROM tracked_wallets ORDER BY isPinned DESC, pinnedTimestamp DESC, savedTimestamp DESC")
    fun getAllTrackedWallets(): Flow<List<TrackedWalletEntity>>

    @Query("SELECT * FROM tracked_wallets WHERE LOWER(address) = LOWER(:address) LIMIT 1")
    suspend fun getWalletDirect(address: String): TrackedWalletEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWallet(wallet: TrackedWalletEntity)

    /**
     * Pure SQL UPDATE so an in-flight balance refresh can NEVER resurrect a wallet row
     * that the user deleted while the scan was running.
     */
    @Query(
        "UPDATE tracked_wallets SET cachedBalance = :cachedBalance, " +
            "lastActiveTimestamp = CASE WHEN :lastActiveTimestamp > lastActiveTimestamp THEN :lastActiveTimestamp ELSE lastActiveTimestamp END " +
            "WHERE LOWER(address) = LOWER(:address)"
    )
    suspend fun updateCachedBalanceAndActivity(
        address: String,
        cachedBalance: Double,
        lastActiveTimestamp: Long
    )

    @Query("UPDATE tracked_wallets SET cachedBalance = :cachedBalance WHERE LOWER(address) = LOWER(:address)")
    suspend fun updateCachedBalance(address: String, cachedBalance: Double)

    @Query("UPDATE tracked_wallets SET cachedBalance = 0.0")
    suspend fun resetAllCachedBalances()

    @Query(
        "UPDATE tracked_wallets SET alertOnWithdrawal = :alertOnWithdrawal, alertOnTrade = :alertOnTrade " +
            "WHERE LOWER(address) = LOWER(:address)"
    )
    suspend fun updateAlertFlags(address: String, alertOnWithdrawal: Boolean, alertOnTrade: Boolean)

    @Query(
        "UPDATE tracked_wallets SET isPinned = :isPinned, pinnedTimestamp = :pinnedTimestamp " +
            "WHERE LOWER(address) = LOWER(:address)"
    )
    suspend fun updatePinState(address: String, isPinned: Boolean, pinnedTimestamp: Long)

    @Query("DELETE FROM tracked_wallets WHERE LOWER(address) = LOWER(:address)")
    suspend fun deleteWallet(address: String)

    @Query("SELECT COUNT(*) FROM tracked_wallets WHERE LOWER(address) = LOWER(:address)")
    suspend fun isWalletTracked(address: String): Int

    @Query("DELETE FROM tracked_wallets WHERE address LIKE 'ml1q%'")
    suspend fun purgeSyntheticLegacyWallets()
}

