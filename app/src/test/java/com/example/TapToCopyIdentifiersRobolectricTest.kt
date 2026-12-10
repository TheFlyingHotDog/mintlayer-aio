package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.PoolDelegatorItem
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.TapToCopyIdentifier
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
    fun `tappingAddressAndTxHashCopiesRawIdentifierWithZeroCopyIcons`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val rawWalletAddr = "mtc1q8z97u2c48m7k3p1v0x5w8j9h2g6f5d4s3a2q1w"
        val rawTxHash = "9f8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a39281706f5e4d3c2b1a0"

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalBech32mDisplayMode provides Bech32mDisplayMode.COMPACT) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        TapToCopyIdentifier(
                            rawValue = rawWalletAddr,
                            copyLabel = "Wallet Address",
                            isBech32m = true,
                            modifier = Modifier.testTag("copy_wallet_addr_row")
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

        // 1. Tap wallet address in COMPACT mode -> copies full raw mtc1 address
        composeTestRule.onNodeWithTag("copy_wallet_addr_row")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(rawWalletAddr, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue(
            composeTestRule.onAllNodesWithText("✓ COPIED", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // 2. Tap raw Transaction Hash -> copies full 64-char hex hash
        composeTestRule.onNodeWithText(rawTxHash)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(rawTxHash, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun `poolSheetCopiesAllKeysAndTracksDelegatorWithZeroCopyIcons`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val rawPoolId = "mpool1q9x8v7c6b5n4m3l2k1j0h9g8f7d6s5a4atlas01"
        val rawVrfKey = "mvrfpk1q9x8v7c6b5n4m3l2k1j0h9g8f7d6s5a4atlasvrf"
        val rawDecomm = "mtc1qatlasoperator00001111222233334444555566"
        val rawDlgId = "mdelg1qdelegatoralpha000011112222333344440099"
        val rawSpendDest = "mtc1qspenddestination0000111122223333444477"

        var trackedFromSheet: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalBech32mDisplayMode provides Bech32mDisplayMode.COMPACT) {
                    DropdownOverlayHost {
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

        // Verify zero Copy icons exist anywhere in StakingPoolDetailBottomSheet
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
