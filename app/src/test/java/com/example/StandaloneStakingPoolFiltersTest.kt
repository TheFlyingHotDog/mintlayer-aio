package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.PoolAdvancedFilterCriteria
import com.example.data.model.PoolFilterStatus
import com.example.data.model.PoolQuickPreset
import com.example.data.model.PoolSortOption
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.filterAndSortPools
import com.example.ui.components.StakingPoolStatusExplorerCard
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class StandaloneStakingPoolFiltersTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun samplePools(): List<StakingPoolLeaderboardEntry> = listOf(
        StakingPoolLeaderboardEntry(
            rank = 1,
            poolId = "mpool1qlowcostoptimal0000000000000000000001",
            poolName = "Alpine Zero-Cost Pool",
            operatorAddress = "mtc1qalpineop0000000000000000000000000001",
            totalStakedMl = 3_200_000.0,
            operatorPledgeMl = 120_000.0,
            marginPercent = 1.8,
            effectiveApyPercent = 20.4,
            saturationPercent = 58.0,
            delegatorCount = 42,
            statusLabel = "OPTIMAL YIELD",
            costPerBlockMl = 0.0,
            delegatedBalanceMl = 3_080_000.0,
            vrfPublicKey = "mvrfpk1qalpinevrf000000000000000000000001",
            decommissionDestination = "mtc1qalpineop0000000000000000000000000001",
            isDecommissioned = false
        ),
        StakingPoolLeaderboardEntry(
            rank = 2,
            poolId = "mpool1qhighpledgepool0000000000000000000002",
            poolName = "Fortress High Pledge Pool",
            operatorAddress = "mtc1qfortressop00000000000000000000000002",
            totalStakedMl = 6_500_000.0,
            operatorPledgeMl = 800_000.0,
            marginPercent = 4.0,
            effectiveApyPercent = 18.9,
            saturationPercent = 72.5,
            delegatorCount = 155,
            statusLabel = "HIGH PLEDGE",
            costPerBlockMl = 12.0,
            delegatedBalanceMl = 5_700_000.0,
            vrfPublicKey = "mvrfpk1qfortressvrf0000000000000000000002",
            decommissionDestination = "mtc1qfortressop00000000000000000000000002",
            isDecommissioned = false
        ),
        StakingPoolLeaderboardEntry(
            rank = 3,
            poolId = "mpool1qnearsatpool0000000000000000000000003",
            poolName = "Mega Whale Saturated Pool",
            operatorAddress = "mtc1qmegawhaleop0000000000000000000000003",
            totalStakedMl = 19_000_000.0,
            operatorPledgeMl = 45_000.0,
            marginPercent = 8.5,
            effectiveApyPercent = 14.2,
            saturationPercent = 94.0,
            delegatorCount = 410,
            statusLabel = "NEAR SATURATION",
            costPerBlockMl = 45.0,
            delegatedBalanceMl = 18_955_000.0,
            vrfPublicKey = "mvrfpk1qmegawhalevrf000000000000000000003",
            decommissionDestination = "mtc1qmegawhaleop0000000000000000000000003",
            isDecommissioned = false
        ),
        StakingPoolLeaderboardEntry(
            rank = 4,
            poolId = "mpool1qdecommpool0000000000000000000000004",
            poolName = "Retired Legacy Pool",
            operatorAddress = "mtc1qretiredop000000000000000000000000004",
            totalStakedMl = 90_000.0,
            operatorPledgeMl = 0.0,
            marginPercent = 1.0,
            effectiveApyPercent = 0.0,
            saturationPercent = 0.0,
            delegatorCount = 5,
            statusLabel = "DECOMMISSIONED",
            costPerBlockMl = 0.0,
            delegatedBalanceMl = 90_000.0,
            vrfPublicKey = "mvrfpk1qretiredvrf000000000000000000000004",
            decommissionDestination = "mtc1qretiredop000000000000000000000000004",
            isDecommissioned = true
        )
    )

    @Test
    fun `filterAndSortPools applies advanced standalone thresholds, watched-only filter, and new sort orders`() {
        val pools = samplePools()

        // 1. Advanced thresholds: maxMargin <= 5%, maxCost <= 20 ML, minPledge >= 100k, hideDecommissioned
        val strictCriteria = PoolAdvancedFilterCriteria(
            maxMarginPercent = 5.0,
            maxCostPerBlockMl = 20.0,
            minOperatorPledgeMl = 100_000.0,
            maxSaturationPercent = 85.0,
            minEffectiveApyPercent = 18.0,
            minDelegatorsCount = 10,
            hideDecommissioned = true
        )
        assertEquals(7, strictCriteria.activeCount)
        assertFalse(strictCriteria.isDefault)

        val strictResult = pools.filterAndSortPools(
            query = "",
            statusFilter = PoolFilterStatus.ALL,
            sortOption = PoolSortOption.LOWEST_COST_PER_BLOCK,
            advancedCriteria = strictCriteria
        )
        assertEquals(2, strictResult.size)
        assertEquals("Alpine Zero-Cost Pool", strictResult[0].poolName)
        assertEquals("Fortress High Pledge Pool", strictResult[1].poolName)

        // 2. Sort by LOWEST_SATURATION (active pools first, lowest saturation first, decommissioned last)
        val byLowestSat = pools.filterAndSortPools("", PoolFilterStatus.ALL, PoolSortOption.LOWEST_SATURATION)
        assertEquals("Alpine Zero-Cost Pool", byLowestSat[0].poolName)
        assertEquals("Fortress High Pledge Pool", byLowestSat[1].poolName)
        assertEquals("Mega Whale Saturated Pool", byLowestSat[2].poolName)
        assertTrue(byLowestSat.last().isDecommissioned)

        // 3. Sort by MOST_DELEGATORS
        val byDelegators = pools.filterAndSortPools("", PoolFilterStatus.ALL, PoolSortOption.MOST_DELEGATORS)
        assertEquals("Mega Whale Saturated Pool", byDelegators.first().poolName)
        assertTrue(byDelegators.last().isDecommissioned)

        // 4. Watched-only filter (case-insensitive)
        val watchedResult = pools.filterAndSortPools(
            query = "",
            statusFilter = PoolFilterStatus.ALL,
            sortOption = PoolSortOption.NET_APY,
            advancedCriteria = PoolAdvancedFilterCriteria(onlyWatchedPools = true),
            watchedPoolIds = setOf("MPOOL1QHIGHPLEDGEPOOL0000000000000000000002")
        )
        assertEquals(1, watchedResult.size)
        assertEquals("Fortress High Pledge Pool", watchedResult.first().poolName)

        // 5. Quick presets
        val lowFeePreset = PoolQuickPreset.LOW_FEE_LOW_COST
        val lowFeeResult = pools.filterAndSortPools(
            query = "",
            statusFilter = lowFeePreset.statusFilter,
            sortOption = lowFeePreset.sortOption,
            advancedCriteria = lowFeePreset.criteria
        )
        assertEquals(1, lowFeeResult.size)
        assertEquals("Alpine Zero-Cost Pool", lowFeeResult.first().poolName)

        val highPledgePreset = PoolQuickPreset.HIGH_SKIN_IN_GAME
        val highPledgeResult = pools.filterAndSortPools(
            query = "",
            statusFilter = highPledgePreset.statusFilter,
            sortOption = highPledgePreset.sortOption,
            advancedCriteria = highPledgePreset.criteria
        )
        assertEquals(1, highPledgeResult.size)
        assertEquals("Fortress High Pledge Pool", highPledgeResult.first().poolName)
    }

    @Test
    fun `StakingPoolStatusExplorerCard standalone advanced filters, presets, and watch toggle work end-to-end`() {
        val pools = samplePools()
        var watchedIds by mutableStateOf(setOf<String>())

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    StakingPoolStatusExplorerCard(
                        pools = pools,
                        spotPriceUsd = 0.01,
                        onInspectPool = {},
                        onTrackOperatorWallet = {},
                        watchedPoolIds = watchedIds,
                        onToggleWatchPool = { pool ->
                            val key = pool.poolId.lowercase()
                            watchedIds = if (key in watchedIds) watchedIds - key else watchedIds + key
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initially shows 4 / 4 pools
        assertTrue(
            composeTestRule.onAllNodesWithText("SHOWING 4 / 4 POOLS", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Open standalone Advanced Filters drawer
        composeTestRule.onNodeWithTag("pool_advanced_filters_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_advanced_filters_panel").assertIsDisplayed()

        // Apply Max Cost = 0 ML + Hide Decommissioned -> only Alpine Zero-Cost Pool remains
        composeTestRule.onNodeWithTag("pool_filter_cost_0_0").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("pool_filter_hide_decomm_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            composeTestRule.onAllNodesWithText("SHOWING 1 / 4 POOLS", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("Alpine Zero-Cost Pool", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Tap WATCH ALERTS on Alpine Zero-Cost Pool -> toggles watched state
        composeTestRule.onNodeWithTag("watch_pool_alerts_btn_mpool1qlowcostoptimal0000000000000000000001")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue("mpool1qlowcostoptimal0000000000000000000001" in watchedIds)

        // Inline reset restores all 4 pools
        composeTestRule.onNodeWithTag("pool_inline_reset_filters_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("SHOWING 4 / 4 POOLS", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Enable WATCHED ONLY toggle -> filters down to the 1 watched pool
        composeTestRule.onNodeWithTag("pool_filter_watched_only_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("SHOWING 1 / 4 POOLS", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Tap preset HIGH_SKIN_IN_GAME -> switches to Fortress High Pledge Pool
        composeTestRule.onNodeWithTag("pool_preset_chip_HIGH_SKIN_IN_GAME").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("Fortress High Pledge Pool", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }
}
