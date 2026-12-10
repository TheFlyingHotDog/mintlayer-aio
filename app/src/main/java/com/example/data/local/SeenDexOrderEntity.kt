package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "seen_dex_orders")
data class SeenDexOrderEntity(
    @PrimaryKey
    val orderKey: String, // "api_order_<mordr1...>" or "api_dex_tx_<txHash>"
    val orderIdBech32: String,
    val giveAssetSymbol: String,
    val askAssetSymbol: String,
    val giveAmount: Double,
    val askAmount: Double,
    val initiallyGivenAmount: Double,
    val initiallyAskedAmount: Double,
    val htlcState: String,
    val firstSeenAtMs: Long,
    val lastUpdatedAtMs: Long
)
