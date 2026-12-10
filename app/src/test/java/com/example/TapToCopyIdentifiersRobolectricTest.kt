package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.PoolDelegatorItem
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletDelegationInfo
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.TradeCard
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.components.WithdrawalFlowCard
import com.example.ui.dialogs.StakingPoolDetailBottomSheet
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TapToCopyIdentifiersRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `tappingAddressCopiesRawIdentifierWithoutTriggeringCardInspectWhileCardTapInspects`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val rawTradeWallet = "mtc1q8z97u2c48m7k3p1v0x5w8j9h2g6f5d4s3a2q1w"
        val rawFlowSource = "mtc1qgatevault0d0707963952f2fba59dd06zkthn5"
        val rawFlowDest = "mtc1qwhalesinkhole9x8v7c6b5n4m3l2k1j0h9g8f7"
        val rawTxHash = "9f8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a39281706f5e4d3c2b1a0"

        var inspectedWallet: String? = null

        val sampleTrade = Trade(
            id = "trade_1",
            exchange = ExchangeType.GATE_IO,
            type = TradeType.BUY,
            price = 0.0412,
            amount = 75_000.0,
            totalUsd = 3_090.0,
            timestamp = System.currentTimeMillis(),
            txHash = rawTxHash,
            makerTakerWallet = rawTradeWallet,
            walletLabel = WalletLabelType.RETAIL,
            isWhale = true
        )

        val sampleFlow = ExchangeFlow(
            id = "flow_1",
            exchange = ExchangeType.MEXC,
            flowType = FlowType.WITHDRAWAL,
            amount = 120_000.0,
            totalUsd = 4_944.0,
            sourceAddress = rawFlowSource,
            destinationAddress = rawFlowDest,
            sourceWalletLabel = WalletLabelType.EXCHANGE_WALLET,
            destinationWalletLabel = WalletLabelType.RETAIL,
            txHash = rawTxHash,
            timestamp = System.currentTimeMillis()
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalBech32mDisplayMode provides Bech32mDisplayMode.COMPACT) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        TradeCard(
                            trade = sampleTrade,
                            isSaved = false,
                            onInspectWallet = { inspectedWallet = it },
                            onToggleSaveWallet = {}
                        )
                        WithdrawalFlowCard(
                            flow = sampleFlow,
                            isSaved = false,
                            onInspectWallet = { inspectedWallet = it },
                            onToggleSaveWallet = {}
                        )
                        TapToCopyIdentifier(
                            rawValue = rawTxHash,
                            copyLabel = "Transaction Hash",
                            isBech32m = false,
                            modifier = Modifier
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Zero Copy icon contentDescriptions anywhere
        assertTrue(
            composeTestRule.onAllNodes(hasContentDescription("Copy", substring = true, ignoreCase = true), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // 1. Tap TradeCard address in COMPACT mode -> copies full raw mtc1 address WITHOUT opening wallet inspect
        composeTestRule.onNodeWithTag("copy_trade_wallet_trade_1")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(rawTradeWallet, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertNull("Tapping address must copy only and not trigger card inspection", inspectedWallet)
        assertTrue(
            composeTestRule.onAllNodesWithText("✓ COPIED", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // 2. Tap WithdrawalFlowCard destination address in COMPACT mode -> copies full raw destination address
        composeTestRule.onNodeWithTag("copy_flow_dest_flow_1")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(rawFlowDest, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertNull(inspectedWallet)

        // 3. Tap raw Transaction Hash -> copies full 64-char hex hash
        composeTestRule.onNodeWithText(rawTxHash)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(rawTxHash, clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // 4. Tap card header label ("TO (SELF-CUSTODY)") -> triggers wallet inspection cleanly!
        composeTestRule.onNodeWithText("TO (", substring = true)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(rawFlowDest, inspectedWallet)
    }

    @Test
    fun `walletTrackerAndPoolSheetCopyAllKeysAndExportReportWithZeroCopyIcons`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val rawWalletAddr = "mtc1qprimaryseed0000111122223333444455556666"
        val rawPoolId = "mpool1q9x8v7c6b5n4m3l2k1j0h9g8f7d6s5a4atlas01"
        val rawVrfKey = "mvrfpk1q9x8v7c6b5n4m3l2k1j0h9g8f7d6s5a4atlasvrf"
        val rawDecomm = "mtc1qatlasoperator00001111222233334444555566"
        val rawDlgId = "mdelg1qdelegatoralpha000011112222333344440099"
        val rawSpendDest = "mtc1qspenddestination0000111122223333444477"

        val wallet = WalletSummary(
            address = rawWalletAddr,
            nickname = "Alpha Staker",
            category = "Self-Custody & Staker",
            walletLabel = WalletLabelType.RETAIL,
            classificationConfidence = 100,
            classificationReason = "Verified self-custody staker",
            estimatedBalance = 200_000.0,
            liquidBalanceMl = 50_000.0,
            stakedBalanceMl = 150_000.0,
            lockedBalanceMl = 0.0,
            totalControlledMl = 200_000.0,
            totalReceivedMl = 200_000.0,
            totalSentMl = 0.0,
            hasStakedCoins = true,
            delegationCount = 1,
            delegatedPoolCount = 1,
            delegations = listOf(
                WalletDelegationInfo(
                    delegationId = rawDlgId,
                    poolId = rawPoolId,
                    poolName = "Atlas Pool",
                    stakedAmountMl = 150_000.0,
                    poolEffectiveApyPercent = 18.4,
                    spendDestination = rawSpendDest
                )
            )
        )

        var trackedFromSheet: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalBech32mDisplayMode provides Bech32mDisplayMode.COMPACT) {
                    DropdownOverlayHost {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            WalletLiveFlowTrackerCard(
                                wallet = wallet,
                                currentPriceUsd = 0.04,
                                isStreaming = false,
                                onSelectCounterpartyWallet = {},
                                onToggleSaveWallet = {},
                                focusedSection = -1
                            )
                        }
                        StakingPoolDetailBottomSheet(
                            pool = StakingPoolLeaderboardEntry(
                                rank = 1,
                                poolId = rawPoolId,
                                poolName = "Atlas Pool",
                                operatorAddress = rawDecomm,
                                operatorPledgeMl = 120_000.0,
                                delegatedBalanceMl = 900_000.0,
                                totalStakedMl = 1_020_000.0,
                                costPerBlockMl = 4.0,
                                marginPercent = 3.5,
                                effectiveApyPercent = 18.4,
                                saturationPercent = 34.0,
                                delegatorCount = 12,
                                statusLabel = "OPTIMAL YIELD",
                                vrfPublicKey = rawVrfKey,
                                decommissionDestination = rawDecomm,
                                isDecommissioned = false
                            ),
                            delegators = listOf(
                                PoolDelegatorItem(
                                    delegationId = rawDlgId,
                                    spendDestination = rawSpendDest,
                                    stakedAmountMl = 150_000.0,
                                    poolSharePercent = 14.7
                                )
                            ),
                            isLoadingDelegators = false,
                            spotPriceUsd = 0.04,
                            onDismiss = {},
                            onTrackWallet = { trackedFromSheet = it }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify zero Copy icons exist anywhere in WalletLiveFlowTrackerCard or StakingPoolDetailBottomSheet
        assertTrue(
            composeTestRule.onAllNodes(hasContentDescription("Copy", substring = true, ignoreCase = true), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // Tap Pool ID, VRF Key, Delegation ID, and Spend Destination inside sheet while COMPACT mode is active
        composeTestRule.onNodeWithTag("copy_pool_sheet_pool_id").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(rawPoolId, clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        composeTestRule.onNodeWithTag("copy_pool_sheet_vrf_key").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(rawVrfKey, clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        composeTestRule.onNodeWithTag("copy_delegator_id_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(rawDlgId, clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        composeTestRule.onNodeWithTag("copy_delegator_spend_dest_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(rawSpendDest, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertNull("Tapping spend destination should copy only, not trigger TRACK", trackedFromSheet)

        // Tapping TRACK button still tracks wallet cleanly
        composeTestRule.onNodeWithTag("track_delegator_wallet_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(rawSpendDest, trackedFromSheet)
    }
}
