package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "discovered_venues")
data class DiscoveredVenueEntity(
    @PrimaryKey
    val venueId: String,
    val displayName: String,
    val shortCode: String,
    val venueKind: String, // "CEX", "MINTLAYER_DEX", "CROSS_CHAIN_DEX"
    val pairLabel: String, // e.g., "ML/USDT", "ML/BTC"
    val mappedExchangeName: String?, // Matches ExchangeType.name when a native REST adapter exists
    val colorHex: Long,
    val lastPriceUsd: Double,
    val volume24hUsd: Double,
    val liquidityUsd: Double,
    val spreadPct: Double,
    val sourceLabel: String, // "CoinGecko Tickers", "Mintlayer DEX API v2", "DexScreener"
    val tradeUrl: String = "",
    val firstDiscoveredAtMs: Long = System.currentTimeMillis(),
    val lastSeenAtMs: Long = System.currentTimeMillis(),
    val listingAlertSent: Boolean = false
)
