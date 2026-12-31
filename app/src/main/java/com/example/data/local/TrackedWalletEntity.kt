package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tracked_wallets")
data class TrackedWalletEntity(
    @PrimaryKey
    val address: String,
    val nickname: String,
    val category: String, // "Whale", "Exchange Outflow", "Staking Pool", "Personal"
    val notes: String = "",
    val alertOnWithdrawal: Boolean = true,
    val alertOnTrade: Boolean = true,
    val minAlertAmount: Double = 5000.0,
    val savedTimestamp: Long = System.currentTimeMillis(),
    val lastActiveTimestamp: Long = System.currentTimeMillis(),
    val cachedBalance: Double = 0.0,
    val isPinned: Boolean = false,
    val pinnedTimestamp: Long = 0L
)
