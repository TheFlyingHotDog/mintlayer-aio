package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.ExchangeFlow
import com.example.data.model.FlowType
import com.example.data.model.MarketOverview
import com.example.data.model.PoolDelegatorItem
import com.example.data.model.PoolFilterStatus
import com.example.data.model.PoolSortOption
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.WalletDelegationInfo
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.data.model.computeStakeAnalyticsSummary
import com.example.data.model.filterAndSortPools
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.PoolConcentrationAndApyChartCard
import com.example.ui.components.StakingPoolStatusExplorerCard
import com.example.ui.components.SupplyAndNakamotoDecentralizationCard
import com.example.ui.dialogs.StakingPoolDetailBottomSheet
import com.example.ui.screens.GuideScreen
import com.example.ui.screens.MainScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PoolStatusAndStakeAnalyticsRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun samplePools(): List<StakingPoolLeaderboardEntry> = listOf(
        StakingPoolLeaderboardEntry(
            rank = 1,
            poolId = "mpool1qrbbatlasprime00000000000000000000001",
            poolName = "RBB Atlas Prime Staking Pool",
            operatorAddress = "mtc1qrbboperator0000000000000000000000001",
            totalStakedMl = 14_200_000.0,
            operatorPledgeMl = 650_000.0,
            marginPercent = 1.5,
            effectiveApyPercent = 19.65,
            saturationPercent = 68.0,
            delegatorCount = 320,
            statusLabel = "OPTIMAL YIELD",
            costPerBlockMl = 35.0,
            delegatedBalanceMl = 13_550_000.0,
            vrfPublicKey = "mvrfpk1qrbbatlasvrfkey0000000000000000000001",
            decommissionDestination = "mtc1qrbboperator0000000000000000000000001",
            isDecommissioned = false
        ),
        StakingPoolLeaderboardEntry(
            rank = 2,
            poolId = "mpool1qhighpledgepool0000000000000000000002",
            poolName = "Genesis High Pledge Pool",
            operatorAddress = "mtc1qgenesisop000000000000000000000000002",
            totalStakedMl = 9_800_000.0,
            operatorPledgeMl = 1_200_000.0,
            marginPercent = 2.4,
            effectiveApyPercent = 19.10,
            saturationPercent = 49.0,
            delegatorCount = 190,
            statusLabel = "HIGH PLEDGE",
            costPerBlockMl = 38.0,
            delegatedBalanceMl = 8_600_000.0,
            vrfPublicKey = "mvrfpk1qgenesisvrfkey0000000000000000000002",
            decommissionDestination = "mtc1qgenesisop000000000000000000000000002",
            isDecommissioned = false
        ),
        StakingPoolLeaderboardEntry(
            rank = 3,
            poolId = "mpool1qnearsatpool0000000000000000000000003",
            poolName = "ZK-Thunder Saturated Pool",
            operatorAddress = "mtc1qzksatop00000000000000000000000000003",
            totalStakedMl = 18_400_000.0,
            operatorPledgeMl = 450_000.0,
            marginPercent = 4.2,
            effectiveApyPercent = 17.85,
            saturationPercent = 91.2,
            delegatorCount = 510,
            statusLabel = "NEAR SATURATION",
            costPerBlockMl = 48.0,
            delegatedBalanceMl = 17_950_000.0,
            vrfPublicKey = "mvrfpk1qzksatvrfkey000000000000000000000003",
            decommissionDestination = "mtc1qzksatop00000000000000000000000000003",
            isDecommissioned = false
        ),
        StakingPoolLeaderboardEntry(
            rank = 4,
            poolId = "mpool1qlegacyretired00000000000000000000004",
            poolName = "Legacy Epoch-1 Retired Pool",
            operatorAddress = "mtc1qlegacyretiredop000000000000000000004",
            totalStakedMl = 184_250.0,
            operatorPledgeMl = 0.0,
            marginPercent = 5.0,
            effectiveApyPercent = 0.0,
            saturationPercent = 0.0,
            delegatorCount = 14,
            statusLabel = "DECOMMISSIONED",
            costPerBlockMl = 50.0,
            delegatedBalanceMl = 184_250.0,
            vrfPublicKey = "mvrfpk1qlegacyretiredvrf0000000000000000004",
            decommissionDestination = "mtc1qlegacyretiredop000000000000000000004",
            isDecommissioned = true
        )
    )

    @Test
    fun `filterAndSortPools filters by status and VRF or pool ID query and sorts accurately`() {
        val pools = samplePools()

        val activeOnly = pools.filterAndSortPools("", PoolFilterStatus.ACTIVE, PoolSortOption.NET_APY)
        assertEquals(3, activeOnly.size)
        assertTrue(activeOnly.none { it.isDecommissioned })
        assertEquals("mpool1qrbbatlasprime00000000000000000000001", activeOnly.first().poolId)

        val decommOnly = pools.filterAndSortPools("", PoolFilterStatus.DECOMMISSIONED, PoolSortOption.NET_APY)
        assertEquals(1, decommOnly.size)
        assertTrue(decommOnly.first().isDecommissioned)

        val vrfQuery = pools.filterAndSortPools("mvrfpk1qgenesisvrfkey", PoolFilterStatus.ALL, PoolSortOption.NET_APY)
        assertEquals(1, vrfQuery.size)
        assertEquals("Genesis High Pledge Pool", vrfQuery.first().poolName)

        val sortedByPledge = pools.filterAndSortPools("", PoolFilterStatus.ALL, PoolSortOption.OPERATOR_PLEDGE)
        assertEquals("Genesis High Pledge Pool", sortedByPledge.first().poolName)
        assertTrue(sortedByPledge.last().isDecommissioned)

        val sortedByTotalStake = pools.filterAndSortPools("", PoolFilterStatus.ALL, PoolSortOption.TOTAL_STAKE)
        assertEquals("ZK-Thunder Saturated Pool", sortedByTotalStake.first().poolName)
    }

    @Test
    fun `computeStakeAnalyticsSummary calculates Nakamoto consensus index, flow windows, and wallet yield benchmark`() {
        val market = MarketOverview(
            price = 0.01,
            circulatingSupplyMl = 220_000_000.0,
            stakedSupplyMl = 185_000_000.0,
            exchangeLiquidSupplyMl = 22_000_000.0,
            activeStakingPools = 248,
            latestBlockHeight = 686_600L
        )
        val pools = samplePools()
        val suboptimalWallet = WalletSummary(
            address = "mtc1qtrackedbenchmarkwallet000000000000001",
            nickname = "Tracked Benchmark Staker",
            category = "Self-Custody & Staker",
            walletLabel = WalletLabelType.RETAIL,
            classificationConfidence = 100,
            classificationReason = "Verified Staker",
            estimatedBalance = 250_000.0,
            liquidBalanceMl = 50_000.0,
            lockedBalanceMl = 0.0,
            stakedBalanceMl = 200_000.0,
            totalControlledMl = 250_000.0,
            hasStakedCoins = true,
            delegationCount = 2,
            delegatedPoolCount = 2,
            delegations = listOf(
                WalletDelegationInfo(
                    delegationId = "mdelg1qsatdlg0000000000000000000000000001",
                    poolId = "mpool1qnearsatpool0000000000000000000000003",
                    poolName = "ZK-Thunder Saturated Pool",
                    spendDestination = "mtc1qtrackedbenchmarkwallet000000000000001",
                    stakedAmountMl = 150_000.0,
                    poolMarginPercent = 4.2,
                    poolEffectiveApyPercent = 17.85,
                    poolStatusLabel = "NEAR SATURATION"
                ),
                WalletDelegationInfo(
                    delegationId = "mdelg1qdecommdlg0000000000000000000000002",
                    poolId = "mpool1qlegacyretired00000000000000000000004",
                    poolName = "Legacy Epoch-1 Retired Pool",
                    spendDestination = "mtc1qtrackedbenchmarkwallet000000000000001",
                    stakedAmountMl = 50_000.0,
                    isPoolDecommissioned = true,
                    poolEffectiveApyPercent = 0.0,
                    poolStatusLabel = "DECOMMISSIONED"
                )
            )
        )

        val liveStakeFlows = listOf(
            ExchangeFlow(
                id = "stake_in_1",
                exchange = null,
                flowType = FlowType.WITHDRAWAL,
                amount = 125_000.0,
                totalUsd = 1_250.0,
                sourceAddress = "mtc1qtrackedbenchmarkwallet000000000000001",
                destinationAddress = "mdelg1qsatdlg0000000000000000000000000001",
                sourceWalletLabel = WalletLabelType.RETAIL,
                destinationWalletLabel = WalletLabelType.RETAIL,
                txHash = "tx_stake_1",
                timestamp = System.currentTimeMillis() - 3_600_000L
            )
        )
        val summary7d = computeStakeAnalyticsSummary(market, pools, suboptimalWallet, "7D", liveStakeFlows)
        assertTrue(summary7d.nakamoto33Count >= 3)
        assertTrue(summary7d.nakamoto50Count >= summary7d.nakamoto33Count)
        assertTrue(summary7d.apyTierBuckets.any { it.avgApyPercent > 0.0 })

        // Benchmark detects decommissioned delegation and calculates positive annual upside vs #1 Optimal Pool
        val bm = summary7d.walletBenchmark
        assertTrue(bm.hasTrackedWallet)
        assertEquals(1, bm.decommissionedDelegationCount)
        assertEquals("RBB Atlas Prime Staking Pool", bm.topOptimalPoolName)
        assertTrue(bm.potentialExtraAnnualMl > 5_000.0)
        assertTrue(bm.benchmarkBadge.contains("DECOMMISSIONED"))
    }

    @Test
    fun `StakingPoolStatusExplorerCard filters decommissioned pools, resets empty search, and triggers inspect callback`() {
        val pools = samplePools()
        var inspectedPool: StakingPoolLeaderboardEntry? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    StakingPoolStatusExplorerCard(
                        pools = pools,
                        spotPriceUsd = 0.005,
                        onInspectPool = { inspectedPool = it },
                        onTrackOperatorWallet = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("staking_pool_status_explorer_card").assertIsDisplayed()

        // Filter to DECOMMISSIONED pools
        composeTestRule.onNodeWithTag("pool_filter_chip_DECOMMISSIONED").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("Legacy Epoch-1 Retired Pool", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("RBB Atlas Prime Staking Pool", substring = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // Enter unmatched search query and reset via RESET POOL FILTERS
        composeTestRule.onNodeWithTag("pool_status_search_input").performTextReplacement("mpool1qnonexistent999999")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_status_reset_filters_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Tap INSPECT VRF & DELEGATORS on Rank #1 pool
        composeTestRule.onNodeWithTag("inspect_pool_btn_mpool1qrbbatlasprime00000000000000000000001")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertNotNull(inspectedPool)
        assertEquals("mpool1qrbbatlasprime00000000000000000000001", inspectedPool?.poolId)
    }

    @Test
    fun `StakingPoolDetailBottomSheet respects Bech32m COMPACT mode and copies full raw VRF and Pool ID`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val pool = samplePools().first()
        val delegators = listOf(
            PoolDelegatorItem(
                delegationId = "mdelg1qdelegatoralpha000000000000000000099",
                spendDestination = "mtc1qdelegatorspend00000000000000000000088",
                stakedAmountMl = 420_000.0,
                poolSharePercent = 2.96
            )
        )
        var mode by mutableStateOf(Bech32mDisplayMode.COMPACT)
        var trackedAddr: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalBech32mDisplayMode provides mode) {
                    StakingPoolDetailBottomSheet(
                        pool = pool,
                        delegators = delegators,
                        isLoadingDelegators = false,
                        spotPriceUsd = 0.005,
                        onDismiss = {},
                        onTrackWallet = { trackedAddr = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify COMPACT Bech32m rendering for Pool ID, VRF Key, and Delegation ID
        assertTrue(
            composeTestRule.onAllNodesWithText("mvrfpk1qrbbat···000001", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("mdelg1qdeleg···000099", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Copy VRF Public Key while in COMPACT mode -> clipboard MUST receive full raw mvrfpk1 string!
        composeTestRule.onNodeWithTag("copy_pool_sheet_vrf_key").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            "mvrfpk1qrbbatlasvrfkey0000000000000000000001",
            clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        )

        // Switch to FULL mode -> full raw VRF key is displayed
        mode = Bech32mDisplayMode.FULL
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("mvrfpk1qrbbatlasvrfkey0000000000000000000001", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Track delegator wallet passes full raw mtc1 Spend Destination
        composeTestRule.onNodeWithTag("track_delegator_wallet_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("mtc1qdelegatorspend00000000000000000000088", trackedAddr)
    }

    @Test
    fun `MainScreen and GuideScreen expose Stake Analytics and Staking Pool Status View with official terminology`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
        vm.openStakingPoolsAnalyticsHub()

        composeTestRule.setContent {
            MyApplicationTheme {
                MainScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Verify Delegate & Pools renders Staking Pool Directory directly without legacy surveillance cards,
        // and expands optional Supply/Nakamoto + Pool Concentration charts on demand.
        composeTestRule.onNodeWithTag("market_analytics_screen")
            .performScrollToNode(hasTestTag("staking_pool_status_explorer_card"))
        composeTestRule.onNodeWithTag("staking_pool_status_explorer_card").assertIsDisplayed()

        composeTestRule.onNodeWithTag("stake_analytics_wallet_benchmark_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stake_analytics_flow_maturity_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stake_analytics_supply_nakamoto_card").assertDoesNotExist()

        composeTestRule.onNodeWithTag("market_analytics_screen")
            .performScrollToNode(hasTestTag("delegate_advanced_analytics_toggle"))
        composeTestRule.onNodeWithTag("delegate_advanced_analytics_toggle").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("market_analytics_screen")
            .performScrollToNode(hasTestTag("stake_analytics_supply_nakamoto_card"))
        composeTestRule.onNodeWithTag("stake_analytics_supply_nakamoto_card").assertIsDisplayed()
        // Provable-accuracy regression check: never display stale CEX misnomer or unverified network-wide maturity slice
        assertTrue(
            composeTestRule.onAllNodesWithText("Native DEX Locked (mordr1 Orders)", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("Unstaked Liquid Supply (Ex-Staked)", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("CEX Liquid Order-Book Float", substring = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("Maturity Lock Cooldown", substring = true)
                .fetchSemanticsNodes().isEmpty()
        )

        composeTestRule.onNodeWithTag("market_analytics_screen")
            .performScrollToNode(hasTestTag("stake_analytics_concentration_apy_card"))
        composeTestRule.onNodeWithTag("stake_analytics_concentration_apy_card").assertIsDisplayed()

        // Open Guide tab and search inline for "mpool1" -> verify staking pool guide entry and zero "validator" strings
        vm.setNavIndex(5)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("guide_search_input").assertIsDisplayed().performTextReplacement("mpool1")
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("Browsing Staking Pools (mpool1)", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertFalse(
            composeTestRule.onAllNodes(hasText("validator", substring = true, ignoreCase = true))
                .fetchSemanticsNodes().isNotEmpty()
        )
        } finally {
            vm.closeForTest()
        }
    }
}
