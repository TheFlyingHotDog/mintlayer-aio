package com.example

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.MarketOverview
import com.example.data.model.SupplyBaselineMode
import com.example.data.repository.MintlayerRepository
import com.example.ui.screens.CirculatingSupplyBreakdownCard
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CirculatingSupplyBaselineRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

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

    @Test
    fun `circulatingSupplyCardToggleSwitchesMarketCapAndCohortSharesDeterministically`() {
        val sampleMarket = MarketOverview(
            price = 0.005,
            marketCapUsd = 2_000_000.0,
            circulatingSupplyMl = 400_000_000.0,
            premintedSupplyMl = 400_000_000.0,
            maxSupplyMl = 600_000_000.0,
            stakedSupplyMl = 190_000_000.0,
            burnedSupplyMl = 5_000.0,
            exchangeLiquidSupplyMl = 30_000_000.0,
            latestBlockHeight = 690_000L,
            activeStakingPools = 250
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                var mode by remember { mutableStateOf(SupplyBaselineMode.ON_CHAIN_SUPPLY) }
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CirculatingSupplyBreakdownCard(
                        market = sampleMarket,
                        flows = emptyList(),
                        baselineMode = mode,
                        onSelectBaselineMode = { mode = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Default: ON-CHAIN SUPPLY (400.00M ML, 66.7% MAX, $2,000,000 Market Cap)
        composeTestRule.onNodeWithText("ON-CHAIN CIRCULATING").assertIsDisplayed()
        composeTestRule.onNodeWithText("400.00M ML", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("66.7% MAX", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("$2,000,000", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.onNodeWithTag("cohort_pos_staking_row").performScrollTo()
        composeTestRule.onNodeWithText("47.5%", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("cohort_self_custody_row").performScrollTo()
        composeTestRule.onNodeWithText("45.0%", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("cohort_cex_float_row").performScrollTo()
        composeTestRule.onNodeWithText("7.5%", useUnmergedTree = true).assertIsDisplayed()

        // Switch to UNSTAKED FLOAT (400M - 190M = 210.00M ML, 35.0% MAX, $1,050,000 Market Cap)
        composeTestRule.onNodeWithTag("supply_baseline_toggle_unstaked").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("supply_pct_of_max_badge").performScrollTo()
        composeTestRule.onNodeWithText("35.0% MAX", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("supply_active_baseline_row").performScrollTo()
        composeTestRule.onNodeWithText("UNSTAKED LIQUID FLOAT").assertIsDisplayed()
        composeTestRule.onNodeWithText("210.00M ML", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("supply_active_mcap_row").performScrollTo()
        composeTestRule.onNodeWithText("$1,050,000", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.onNodeWithTag("cohort_pos_staking_row").performScrollTo()
        composeTestRule.onNodeWithText("EXCLUDED (LOCKED)", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("cohort_self_custody_row").performScrollTo()
        composeTestRule.onNodeWithText("85.7%", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("cohort_cex_float_row").performScrollTo()
        composeTestRule.onNodeWithText("14.3%", useUnmergedTree = true).assertIsDisplayed()

        // Switch back to ON-CHAIN SUPPLY
        composeTestRule.onNodeWithTag("supply_baseline_toggle_onchain").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("supply_active_baseline_row").performScrollTo()
        composeTestRule.onNodeWithText("ON-CHAIN CIRCULATING").assertIsDisplayed()
        composeTestRule.onNodeWithText("400.00M ML", useUnmergedTree = true).assertIsDisplayed()
    }
}
