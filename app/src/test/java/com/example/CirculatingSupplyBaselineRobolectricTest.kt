package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.SupplyBaselineMode
import com.example.data.repository.MintlayerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CirculatingSupplyBaselineRobolectricTest {

    @Test
    fun `coinGeckoPricePollNeverOverwritesMintlayerApiV2CirculatingSupply`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        try {
            val repo = MintlayerRepository(
                trackedWalletDao = db.trackedWalletDao(),
                scope = testScope,
                autoStartSimulation = false
            )

            // 1. Verify initial seed matches Mintlayer API v2 on-chain baseline (~399.995M ML), not CoinGecko's 218M
            assertEquals(399_995_490.0, repo.marketOverview.value.circulatingSupplyMl, 0.01)

            // 2. Apply Mintlayer API v2 /api/v2/statistics/coin response
            val mintlayerStatsJson = """
                {
                  "circulating_supply": { "decimal": "401250000.0", "atoms": "40125000000000000000" },
                  "staked": { "decimal": "191250000.0", "atoms": "19125000000000000000" },
                  "burned": { "decimal": "4800.0", "atoms": "480000000000000" },
                  "preminted": { "decimal": "400000000.0", "atoms": "40000000000000000000" }
                }
            """.trimIndent()
            repo.applyMintlayerCoinStatisticsJson(mintlayerStatsJson)

            assertEquals(401_250_000.0, repo.marketOverview.value.circulatingSupplyMl, 0.01)
            assertEquals(401_254_800.0, repo.marketOverview.value.totalSupplyMl, 0.01)
            assertEquals(191_250_000.0, repo.marketOverview.value.stakedSupplyMl, 0.01)
            assertEquals(210_000_000.0, repo.marketOverview.value.unstakedFloatSupplyMl, 0.01)

            // 3. Apply CoinGecko price response where usd_market_cap / usd = 218,000,000 ML
            // Verify circulatingSupplyMl stays locked to Mintlayer API v2 (401,250,000 ML) and never flips!
            val coinGeckoJson = """
                {
                  "mintlayer": {
                    "usd": 0.005,
                    "usd_24h_change": 6.25,
                    "usd_24h_vol": 250000.0,
                    "usd_market_cap": 1090000.0
                  }
                }
            """.trimIndent()
            repo.applyCoinGeckoPriceJson(coinGeckoJson)

            val updated = repo.marketOverview.value
            assertEquals(0.005, updated.price, 0.000001)
            assertEquals(401_250_000.0, updated.circulatingSupplyMl, 0.01)
            assertEquals(2_006_250.0, updated.marketCapUsd, 0.1)
            assertEquals(1_050_000.0, updated.effectiveMarketCapUsd(SupplyBaselineMode.UNSTAKED_FLOAT), 0.1)
        } finally {
            testScope.cancel()
            db.close()
        }
    }
}
