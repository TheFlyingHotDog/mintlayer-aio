package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import android.os.Looper
import org.robolectric.Shadows
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.MarketOverview
import com.example.data.model.NotificationPreferences
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.WalletDelegationInfo
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.data.model.computeNetworkStakingStats
import com.example.data.model.computeStakingStatusStats
import com.example.data.model.formatBech32mIdentifier
import com.example.data.model.formatEmbeddedBech32mInText
import com.example.ui.components.AddressChip
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.screens.GuideScreen
import com.example.ui.screens.MainScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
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
class StakingStatsAndBech32mToggleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `formatBech32mIdentifier and formatEmbeddedBech32mInText handle FULL vs COMPACT modes cleanly`() {
        val mtcAddr = "mtc1q8z97u3x5p2v8j9k6l3d2s1a0q7r5ts3a2q1w"
        val poolId = "mpool1qrbbatlasstakingpool00000000000000099"
        val dlgId = "mdelg1qactivedelegationlarge50000ml00000077"
        val tokenId = "mmltk1qmlstokenidentifier00000000000000abcd"
        val orderId = "mordr1qatomicswaporderid000000000000000ef12"
        val btcAddr = "bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh"
        val nonBechText = "Multi-Delegation Staker #1 (50,000.00 ML)"

        // FULL mode returns raw identifiers unchanged
        assertEquals(mtcAddr, formatBech32mIdentifier(mtcAddr, Bech32mDisplayMode.FULL))
        assertEquals(poolId, formatBech32mIdentifier(poolId, Bech32mDisplayMode.FULL))
        assertEquals(dlgId, formatBech32mIdentifier(dlgId, Bech32mDisplayMode.FULL))
        assertEquals(tokenId, formatBech32mIdentifier(tokenId, Bech32mDisplayMode.FULL))
        assertEquals(orderId, formatBech32mIdentifier(orderId, Bech32mDisplayMode.FULL))
        assertEquals(btcAddr, formatBech32mIdentifier(btcAddr, Bech32mDisplayMode.FULL))
        assertEquals(nonBechText, formatBech32mIdentifier(nonBechText, Bech32mDisplayMode.FULL))

        // COMPACT mode preserves full HRP + 6 payload chars + ··· + 6 checksum chars
        assertEquals("mtc1q8z97u···3a2q1w", formatBech32mIdentifier(mtcAddr, Bech32mDisplayMode.COMPACT))
        assertEquals("mpool1qrbbat···000099", formatBech32mIdentifier(poolId, Bech32mDisplayMode.COMPACT))
        assertEquals("mdelg1qactiv···000077", formatBech32mIdentifier(dlgId, Bech32mDisplayMode.COMPACT))
        assertEquals("mmltk1qmlsto···00abcd", formatBech32mIdentifier(tokenId, Bech32mDisplayMode.COMPACT))
        assertEquals("mordr1qatomi···00ef12", formatBech32mIdentifier(orderId, Bech32mDisplayMode.COMPACT))
        assertEquals("bc1qxy2kgd···hx0wlh", formatBech32mIdentifier(btcAddr, Bech32mDisplayMode.COMPACT))
        assertEquals(nonBechText, formatBech32mIdentifier(nonBechText, Bech32mDisplayMode.COMPACT))

        // Embedded Bech32m formatting replaces only Bech32m substrings inside descriptive sentences
        val sentence = "Funded Delegation $dlgId on Staking Pool $poolId from $mtcAddr for 50,000 ML"
        assertEquals(sentence, formatEmbeddedBech32mInText(sentence, Bech32mDisplayMode.FULL))
        assertEquals(
            "Funded Delegation mdelg1qactiv···000077 on Staking Pool mpool1qrbbat···000099 from mtc1q8z97u···3a2q1w for 50,000 ML",
            formatEmbeddedBech32mInText(sentence, Bech32mDisplayMode.COMPACT)
        )
    }

    @Test
    fun `computeStakingStatusStats and computeNetworkStakingStats calculate all 4 staking telemetry pillars`() {
        val wallet = WalletSummary(
            address = "mtc1qstaketelemetrywallet000000000000000001",
            nickname = "Staking Telemetry Wallet",
            category = "Self-Custody & Staker",
            walletLabel = WalletLabelType.RETAIL,
            classificationConfidence = 100,
            classificationReason = "Verified Staker",
            estimatedBalance = 100_000.0,
            liquidBalanceMl = 15_000.0,
            lockedBalanceMl = 5_000.0,
            stakedBalanceMl = 80_000.0,
            totalControlledMl = 100_000.0,
            hasStakedCoins = true,
            delegationCount = 3,
            delegatedPoolCount = 2,
            delegations = listOf(
                WalletDelegationInfo(
                    delegationId = "mdelg1qoptimalactive60k0000000000000000001",
                    poolId = "mpool1qoptimalpool000000000000000000000001",
                    poolName = "Staking Pool #1",
                    stakedAmountMl = 60_000.0,
                    poolMarginPercent = 2.0,
                    poolCostPerBlockMl = 36.0,
                    poolTotalStakedMl = 420_000.0,
                    poolOperatorPledgeMl = 65_000.0,
                    poolSaturationPercent = 56.0,
                    poolEffectiveApyPercent = 20.0,
                    isPoolDecommissioned = false,
                    poolStatusLabel = "OPTIMAL YIELD",
                    spendDestination = "mtc1qspenddestoptimal000000000000000000001"
                ),
                WalletDelegationInfo(
                    delegationId = "mdelg1qdecommissioned20k000000000000000002",
                    poolId = "mpool1qdecommissionedpool00000000000000002",
                    poolName = "Staking Pool #2",
                    stakedAmountMl = 20_000.0,
                    poolMarginPercent = 5.0,
                    poolCostPerBlockMl = 45.0,
                    poolTotalStakedMl = 0.0,
                    poolOperatorPledgeMl = 0.0,
                    poolSaturationPercent = 0.0,
                    poolEffectiveApyPercent = 0.0,
                    isPoolDecommissioned = true,
                    poolStatusLabel = "DECOMMISSIONED",
                    spendDestination = "mtc1qspenddestdecomm0000000000000000000002"
                ),
                WalletDelegationInfo(
                    delegationId = "mdelg1qwithdrawnhistorical0000000000000003",
                    poolId = "mpool1qoptimalpool000000000000000000000001",
                    poolName = "Staking Pool #1",
                    stakedAmountMl = 0.0,
                    poolMarginPercent = 2.0,
                    poolCostPerBlockMl = 36.0,
                    poolEffectiveApyPercent = 20.0,
                    spendDestination = "mtc1qspenddestwithdrawn0000000000000000003",
                    historicalStakedMl = 25_000.0,
                    historicalUnstakedMl = 25_000.0,
                    isHistoricalUnstaked = true
                )
            )
        )

        val stats = wallet.computeStakingStatusStats(spotPriceUsd = 0.05)

        // Pillar 1: Ratios & Weighted Net APY (60k @ 20% + 20k @ 0% decommissioned = 15.0% weighted APY)
        assertEquals(80.0, stats.stakedRatioPercent, 0.01)
        assertEquals(15.0, stats.liquidRatioPercent, 0.01)
        assertEquals(5.0, stats.lockedRatioPercent, 0.01)
        assertEquals(15.0, stats.effectiveNetApyPercent, 0.01)

        // Annual = 80,000 * 15% = 12,000 ML ($600 USD); Monthly = 1,000 ML ($50 USD)
        assertEquals(12_000.0, stats.estimatedAnnualYieldMl, 0.01)
        assertEquals(600.0, stats.estimatedAnnualYieldUsd, 0.01)
        assertEquals(1_000.0, stats.estimatedMonthlyYieldMl, 0.01)
        assertEquals(50.0, stats.estimatedMonthlyYieldUsd, 0.01)
        assertEquals(12_000.0 / 365.0, stats.estimatedDailyYieldMl, 0.01)

        // Pillar 2 & 3: Active vs Withdrawn, Decommissioned alert, and LockThenTransfer Maturity Lock
        assertEquals(2, stats.activeDelegationCount)
        assertEquals(1, stats.withdrawnDelegationCount)
        assertEquals(2, stats.activePoolsCount)
        assertEquals(1, stats.decommissionedActiveDelegationCount)
        assertTrue(stats.isInMaturityCooldown)
        assertEquals(5_000.0, stats.maturityLockedMl, 0.01)
        assertEquals(250.0, stats.maturityLockedUsd, 0.01)
        assertEquals(7_200, stats.maturityCooldownBlocks)
        assertEquals("ACTION NEEDED • POOL DECOMMISSIONED", stats.stakingPostureBadge)
        assertEquals(105_000.0, stats.lifetimeDelegatedMl, 0.01)
        assertEquals(25_000.0, stats.lifetimeWithdrawnMl, 0.01)

        // Pillar 4: Network-Wide Staked ML Supply Share & Active Pool Count
        val market = MarketOverview(
            price = 0.05,
            circulatingSupplyMl = 200_000_000.0,
            totalSupplyMl = 400_000_000.0,
            stakedSupplyMl = 150_000_000.0,
            activeStakingPools = 250,
            minPoolPledgeMl = 40_000.0,
            latestBlockHeight = 700_000L
        )
        val pools = listOf(
            StakingPoolLeaderboardEntry(
                rank = 1,
                poolId = "mpool1qpoolone000000000000000000000000001",
                poolName = "Staking Pool Alpha",
                operatorAddress = "mtc1qopone0000000000000000000000000000001",
                totalStakedMl = 500_000.0,
                operatorPledgeMl = 80_000.0,
                marginPercent = 2.0,
                effectiveApyPercent = 20.0,
                saturationPercent = 60.0,
                delegatorCount = 42,
                statusLabel = "OPTIMAL YIELD"
            ),
            StakingPoolLeaderboardEntry(
                rank = 2,
                poolId = "mpool1qpooltwo000000000000000000000000002",
                poolName = "Staking Pool Beta",
                operatorAddress = "mtc1qoptwo0000000000000000000000000000002",
                totalStakedMl = 600_000.0,
                operatorPledgeMl = 50_000.0,
                marginPercent = 4.0,
                effectiveApyPercent = 18.0,
                saturationPercent = 80.0,
                delegatorCount = 35,
                statusLabel = "ACTIVE POOL"
            )
        )
        val netStats = market.computeNetworkStakingStats(pools)
        assertEquals(75.0, netStats.stakedShareOfCirculatingPercent, 0.01)
        assertEquals(37.5, netStats.stakedShareOfTotalSupplyPercent, 0.01)
        assertEquals(7_500_000.0, netStats.stakedSupplyUsd, 0.01)
        assertEquals(250, netStats.activeStakingPoolsCount)
        assertEquals(40_000.0, netStats.minPoolPledgeMl, 0.01)
        assertEquals(19.0, netStats.networkAvgEffectiveApyPercent, 0.01)
        assertEquals(70.0, netStats.avgPoolSaturationPercent, 0.01)
    }

    @Test
    fun `notificationHelper and viewModel persist Bech32mDisplayMode across restarts`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        MintlayerNotificationHelper.savePreferences(
            app,
            NotificationPreferences(bech32mDisplayMode = Bech32mDisplayMode.FULL)
        )
        assertEquals(
            Bech32mDisplayMode.FULL,
            MintlayerNotificationHelper.loadPreferences(app).bech32mDisplayMode
        )

        val vm1 = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        assertEquals(Bech32mDisplayMode.FULL, vm1.notificationPreferences.value.bech32mDisplayMode)

        vm1.toggleBech32mDisplayMode()
        assertEquals(Bech32mDisplayMode.COMPACT, vm1.notificationPreferences.value.bech32mDisplayMode)
        assertEquals(
            Bech32mDisplayMode.COMPACT,
            MintlayerNotificationHelper.loadPreferences(app).bech32mDisplayMode
        )

        // Fresh ViewModel instance restores COMPACT from SharedPreferences
        val vm2 = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        assertEquals(Bech32mDisplayMode.COMPACT, vm2.notificationPreferences.value.bech32mDisplayMode)

        vm2.setBech32mDisplayMode(Bech32mDisplayMode.FULL)
        assertEquals(Bech32mDisplayMode.FULL, vm2.notificationPreferences.value.bech32mDisplayMode)
    }

    @Test
    fun `bech32mToggleUpdatesUiDisplayWhilePreservingFullRawClipboardCopyAndRendersStakingStats`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val rawSeedAddr = "mtc1q8z97u3x5p2v8j9k6l3d2s1a0q7r5ts3a2q1w"
        val rawDlgId = "mdelg1qactivedelegationlarge50000ml00000077"
        val rawPoolId = "mpool1qrbbatlasstakingpool00000000000000099"
        val rawSpendDest = "mtc1qactivespenddest0000000000000000000088"

        val wallet = WalletSummary(
            address = rawSeedAddr,
            nickname = "Live Staker Node",
            category = "Self-Custody & Staker",
            walletLabel = WalletLabelType.RETAIL,
            classificationConfidence = 100,
            classificationReason = "Verified Staker",
            estimatedBalance = 60_000.0,
            liquidBalanceMl = 8_000.0,
            lockedBalanceMl = 2_000.0,
            stakedBalanceMl = 50_000.0,
            totalControlledMl = 60_000.0,
            hasStakedCoins = true,
            delegationCount = 1,
            delegatedPoolCount = 1,
            delegations = listOf(
                WalletDelegationInfo(
                    delegationId = rawDlgId,
                    poolId = rawPoolId,
                    poolName = "Staking Pool #1",
                    stakedAmountMl = 50_000.0,
                    poolMarginPercent = 2.2,
                    poolCostPerBlockMl = 36.0,
                    poolTotalStakedMl = 480_000.0,
                    poolOperatorPledgeMl = 60_000.0,
                    poolSaturationPercent = 64.0,
                    poolEffectiveApyPercent = 19.4,
                    isPoolDecommissioned = false,
                    poolStatusLabel = "OPTIMAL YIELD",
                    spendDestination = rawSpendDest
                )
            )
        )
        val netStats = MarketOverview(price = 0.04).computeNetworkStakingStats()
        var currentMode by mutableStateOf(Bech32mDisplayMode.FULL)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalBech32mDisplayMode provides currentMode) {
                    DropdownOverlayHost {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            AddressChip(address = rawSeedAddr)
                            WalletLiveFlowTrackerCard(
                                wallet = wallet,
                                currentPriceUsd = 0.04,
                                isStreaming = false,
                                onSelectCounterpartyWallet = {},
                                onToggleSaveWallet = {},
                                focusedSection = -1,
                                networkStakingStats = netStats
                            )
                        }
                    }
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.mainClock.advanceTimeByFrame()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // 1. Verify Staking Status Telemetry cards & Target Pool Status Box exist in FULL mode
        composeTestRule.onNodeWithTag("network_staking_status_strip", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("wallet_staking_status_telemetry_card", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("delegation_target_pool_status_$rawDlgId", useUnmergedTree = true).assertExists()
        assertTrue(
            composeTestRule.onAllNodesWithText("POOL STATUS: OPTIMAL YIELD", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText(rawSeedAddr, substring = false, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // 2. Switch mode to COMPACT -> updates AddressChip, Wallet Header, and Delegation Card
        currentMode = Bech32mDisplayMode.COMPACT
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.mainClock.advanceTimeByFrame()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            composeTestRule.onAllNodesWithText("mtc1q8z97u···3a2q1w", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("mpool1qrbbat···000099", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // 3. Tap AddressChip directly while COMPACT mode is active -> Clipboard MUST receive 100% raw unbroken Bech32m string
        composeTestRule.onNodeWithTag("address_chip_$rawSeedAddr")
            .performClick()
        repeat(4) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.mainClock.advanceTimeBy(16L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.mainClock.advanceTimeBy(16L)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copiedText = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals(rawSeedAddr, copiedText)
        assertTrue(
            composeTestRule.onAllNodesWithText("✓ COPIED", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }





}



