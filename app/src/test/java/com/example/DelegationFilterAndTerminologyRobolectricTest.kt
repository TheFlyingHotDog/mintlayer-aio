package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DelegationFilterConfig
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.WalletCoinFlowEvent
import com.example.data.model.WalletDelegationInfo
import com.example.data.model.WalletFlowCategory
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.data.model.projectForDelegationFilter
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.screens.GuideScreen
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
class DelegationFilterAndTerminologyRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildSampleStakingWallet(): WalletSummary {
        val seedAddr = "mtc1qseedprimarystaker00000000000000000001"
        val activeSpendDest = "mtc1qactivespenddest0000000000000000000002"
        val dustZeroLiquidSpendDest = "mtc1qdustretiredspenddest00000000000000003"
        val dustWithLiquidSpendDest = "mtc1qdustliquidspenddest000000000000000004"
        val withdrawnSpendDest = "mtc1qwithdrawnspenddest0000000000000000005"

        val activeDlgId = "mdelg1qactivedelegationlarge50000ml000000001"
        val dustDlgOneId = "mdelg1qleftoverdustdelegation425ml0000000002"
        val dustDlgTwoId = "mdelg1qleftoverdustwithliquid150ml0000000003"
        val withdrawnDlgId = "mdelg1qwithdrawndelegationzerobalance0000004"
        val pledgePoolId = "mpool1qoperatorpledgestakingpool40000ml00005"

        val targetPoolA = "mpool1qrbbatlasstakingpool000000000000000001"
        val targetPoolB = "mpool1qmojitostakingpool00000000000000000002"

        return WalletSummary(
            address = seedAddr,
            nickname = "Multi-Delegation Staker",
            category = "Self-Custody & Staker",
            walletLabel = WalletLabelType.RETAIL,
            classificationConfidence = 100,
            classificationReason = "Verified Mainnet Staker",
            estimatedBalance = 105_505.75,
            liquidBalanceMl = 12_500.0,
            lockedBalanceMl = 3_000.0,
            stakedBalanceMl = 90_005.75,
            totalControlledMl = 105_505.75,
            hasStakedCoins = true,
            delegationCount = 5,
            delegatedPoolCount = 3,
            delegations = listOf(
                WalletDelegationInfo(
                    delegationId = activeDlgId,
                    poolId = targetPoolA,
                    poolName = "Staking Pool #1",
                    stakedAmountMl = 50_000.0,
                    poolMarginPercent = 2.4,
                    poolCostPerBlockMl = 36.0,
                    isPoolOperatorPledge = false,
                    spendDestination = activeSpendDest
                ),
                WalletDelegationInfo(
                    delegationId = pledgePoolId,
                    poolId = pledgePoolId,
                    poolName = "Staking Pool Pledge (Operator)",
                    stakedAmountMl = 40_000.0,
                    poolMarginPercent = 1.8,
                    poolCostPerBlockMl = 40.0,
                    isPoolOperatorPledge = true,
                    spendDestination = seedAddr
                ),
                WalletDelegationInfo(
                    delegationId = dustDlgOneId,
                    poolId = targetPoolB,
                    poolName = "Staking Pool #2",
                    stakedAmountMl = 4.25,
                    poolMarginPercent = 3.0,
                    poolCostPerBlockMl = 38.0,
                    isPoolOperatorPledge = false,
                    spendDestination = dustZeroLiquidSpendDest
                ),
                WalletDelegationInfo(
                    delegationId = dustDlgTwoId,
                    poolId = targetPoolB,
                    poolName = "Staking Pool #2",
                    stakedAmountMl = 1.50,
                    poolMarginPercent = 3.0,
                    poolCostPerBlockMl = 38.0,
                    isPoolOperatorPledge = false,
                    spendDestination = dustWithLiquidSpendDest
                ),
                WalletDelegationInfo(
                    delegationId = withdrawnDlgId,
                    poolId = targetPoolB,
                    poolName = "Staking Pool #2",
                    stakedAmountMl = 0.0,
                    poolMarginPercent = 3.0,
                    poolCostPerBlockMl = 38.0,
                    isPoolOperatorPledge = false,
                    spendDestination = withdrawnSpendDest,
                    historicalStakedMl = 15_000.0,
                    historicalUnstakedMl = 15_000.0,
                    isHistoricalUnstaked = true
                )
            ),
            derivedAddressCount = 5,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(
                    address = seedAddr,
                    roleLabel = "Primary Seed Address",
                    liquidBalanceMl = 12_000.0,
                    stakedBalanceMl = 40_000.0,
                    totalReceivedMl = 120_000.0,
                    totalSentMl = 0.0,
                    txCount = 6,
                    hopDepth = 0,
                    discoveryDirection = "SEED"
                ),
                HdDerivedAddressInfo(
                    address = activeSpendDest,
                    roleLabel = "HD Delegation Spend Destination ($activeDlgId)",
                    liquidBalanceMl = 0.0,
                    stakedBalanceMl = 50_000.0,
                    totalReceivedMl = 50_000.0,
                    totalSentMl = 0.0,
                    txCount = 2,
                    hopDepth = 1,
                    discoveryDirection = "DOWNSTREAM"
                ),
                HdDerivedAddressInfo(
                    address = dustZeroLiquidSpendDest,
                    roleLabel = "HD Delegation Spend Destination ($dustDlgOneId)",
                    liquidBalanceMl = 0.0,
                    stakedBalanceMl = 4.25,
                    totalReceivedMl = 4.25,
                    totalSentMl = 0.0,
                    txCount = 1,
                    hopDepth = 1,
                    discoveryDirection = "DOWNSTREAM"
                ),
                HdDerivedAddressInfo(
                    address = dustWithLiquidSpendDest,
                    roleLabel = "HD Delegation Spend Destination ($dustDlgTwoId)",
                    liquidBalanceMl = 500.0,
                    stakedBalanceMl = 1.50,
                    totalReceivedMl = 501.50,
                    totalSentMl = 0.0,
                    txCount = 2,
                    hopDepth = 1,
                    discoveryDirection = "DOWNSTREAM"
                ),
                HdDerivedAddressInfo(
                    address = withdrawnSpendDest,
                    roleLabel = "HD Delegation Spend Destination ($withdrawnDlgId)",
                    liquidBalanceMl = 0.0,
                    stakedBalanceMl = 0.0,
                    totalReceivedMl = 15_000.0,
                    totalSentMl = 15_000.0,
                    txCount = 2,
                    hopDepth = 1,
                    discoveryDirection = "DOWNSTREAM"
                )
            ),
            liveFlows = listOf(
                WalletCoinFlowEvent(
                    id = "flow_active_dlg",
                    txHash = "tx_active_dlg",
                    timestamp = 1_710_000_000_000L,
                    isIncoming = true,
                    amountMl = 50_000.0,
                    totalUsd = 2_000.0,
                    counterpartyAddress = activeDlgId,
                    counterpartyLabel = WalletLabelType.RETAIL,
                    counterpartyName = "Delegation ($activeDlgId)",
                    exchange = null,
                    flowTitle = "DELEGATED +50,000.00 ML TO STAKING POOL",
                    flowDescription = "Funded Delegation $activeDlgId",
                    flowCategory = WalletFlowCategory.STAKED,
                    derivedAddressUsed = activeSpendDest
                ),
                WalletCoinFlowEvent(
                    id = "flow_dust_dlg",
                    txHash = "tx_dust_dlg",
                    timestamp = 1_709_900_000_000L,
                    isIncoming = true,
                    amountMl = 4.25,
                    totalUsd = 0.17,
                    counterpartyAddress = dustDlgOneId,
                    counterpartyLabel = WalletLabelType.RETAIL,
                    counterpartyName = "Delegation ($dustDlgOneId)",
                    exchange = null,
                    flowTitle = "DELEGATED +4.25 ML TO STAKING POOL",
                    flowDescription = "Funded Delegation $dustDlgOneId",
                    flowCategory = WalletFlowCategory.STAKED,
                    derivedAddressUsed = dustZeroLiquidSpendDest
                ),
                WalletCoinFlowEvent(
                    id = "flow_withdrawn_dlg",
                    txHash = "tx_withdrawn_dlg",
                    timestamp = 1_709_800_000_000L,
                    isIncoming = true,
                    amountMl = 15_000.0,
                    totalUsd = 600.0,
                    counterpartyAddress = withdrawnDlgId,
                    counterpartyLabel = WalletLabelType.RETAIL,
                    counterpartyName = "Delegation ($withdrawnDlgId)",
                    exchange = null,
                    flowTitle = "WITHDRAWN +15,000.00 ML FROM DELEGATION",
                    flowDescription = "Maturity Lock output from $withdrawnDlgId",
                    flowCategory = WalletFlowCategory.UNSTAKED,
                    derivedAddressUsed = withdrawnSpendDest
                )
            )
        )
    }

    @Test
    fun `projectForDelegationFilter filters lists counts retired spend nodes and flows without altering balances`() {
        val wallet = buildSampleStakingWallet()

        // 1. Default ALL projection keeps everything
        val allProj = wallet.projectForDelegationFilter(DelegationFilterConfig())
        assertFalse(allProj.filterConfig.isActive)
        assertEquals(5, allProj.visibleDelegations.size)
        assertEquals(0, allProj.hiddenDelegationsCount)
        assertEquals(5, allProj.filteredDerivedAddresses.size)
        assertEquals(3, allProj.filteredLiveFlows.size)

        // 2. HIDE 0 ML removes only the 0 ML withdrawn delegation, its zero-liquid Spend Destination, and its flow
        val hideZeroProj = wallet.projectForDelegationFilter(
            DelegationFilterConfig(minAmountMl = 0.0, hideZeroBalance = true)
        )
        assertTrue(hideZeroProj.filterConfig.isActive)
        assertEquals(4, hideZeroProj.visibleDelegations.size)
        assertEquals(1, hideZeroProj.hiddenDelegationsCount)
        assertEquals(0.0, hideZeroProj.hiddenDelegations.sumOf { it.stakedAmountMl }, 0.001)
        assertEquals(4, hideZeroProj.filteredDerivedAddresses.size)
        assertEquals(2, hideZeroProj.filteredLiveFlows.size)

        // 3. < 10 ML cutoff removes 0 ML withdrawn + 4.25 ML + 1.50 ML dust delegations (3 hidden),
        // hides zero-liquid retired Spend Destinations, but KEEPS the Spend Destination that holds 500 ML liquid!
        val underTenProj = wallet.projectForDelegationFilter(
            DelegationFilterConfig(minAmountMl = 10.0, hideZeroBalance = true)
        )
        assertTrue(underTenProj.filterConfig.isActive)
        assertEquals(2, underTenProj.visibleDelegations.size)
        assertEquals(3, underTenProj.hiddenDelegationsCount)
        assertEquals(5.75, underTenProj.hiddenDelegations.sumOf { it.stakedAmountMl }, 0.001)
        assertEquals(2, underTenProj.visiblePoolCount)
        // Seed + Active Spend Dest + Dust Spend Dest that holds 500.0 liquid ML = 3 visible HD nodes
        assertEquals(3, underTenProj.filteredDerivedAddresses.size)
        assertTrue(
            underTenProj.filteredDerivedAddresses.any {
                it.address == "mtc1qdustliquidspenddest000000000000000004" && it.liquidBalanceMl == 500.0
            }
        )
        // Flows referencing dustDlgOneId and withdrawnDlgId are hidden; activeDlgId flow remains
        assertEquals(1, underTenProj.filteredLiveFlows.size)
        assertEquals("flow_active_dlg", underTenProj.filteredLiveFlows.single().id)

        // 4. Exact on-chain balances on WalletSummary remain 100% intact
        assertEquals(105_505.75, wallet.totalControlledMl, 0.001)
        assertEquals(12_500.0, wallet.liquidBalanceMl, 0.001)
        assertEquals(90_005.75, wallet.stakedBalanceMl, 0.001)
        assertEquals(3_000.0, wallet.lockedBalanceMl, 0.001)

        // 5. High custom cutoff (100,000 ML) hides all 5 delegations cleanly
        val highCutoffProj = wallet.projectForDelegationFilter(
            DelegationFilterConfig(minAmountMl = 100_000.0, hideZeroBalance = true)
        )
        assertEquals(0, highCutoffProj.visibleDelegations.size)
        assertEquals(5, highCutoffProj.hiddenDelegationsCount)
    }

    @Test
    fun `viewModel persists delegation filter across restarts and resets cleanly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences(MintlayerSurveillanceViewModel.DELEGATION_FILTER_PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        // Default on fresh/migrated prefs now hides 0 ML emptied delegations
        val vm1 = MintlayerSurveillanceViewModel(app)
        assertTrue(vm1.delegationFilterConfig.value.isActive)
        assertTrue(vm1.delegationFilterConfig.value.hideZeroBalance)
        assertEquals(0.0, vm1.delegationFilterConfig.value.minAmountMl, 0.001)

        vm1.setDelegationMinAmountFilter(100.0)
        assertEquals(100.0, vm1.delegationFilterConfig.value.minAmountMl, 0.001)
        assertTrue(vm1.delegationFilterConfig.value.hideZeroBalance)

        // New ViewModel instance must restore persisted cutoff from SharedPreferences
        val vm2 = MintlayerSurveillanceViewModel(app)
        assertEquals(100.0, vm2.delegationFilterConfig.value.minAmountMl, 0.001)
        assertTrue(vm2.delegationFilterConfig.value.hideZeroBalance)

        // Reset restores ALL (hideZeroBalance = false) and persists explicit override across restarts
        vm2.resetDelegationFilter()
        assertFalse(vm2.delegationFilterConfig.value.isActive)
        assertFalse(vm2.delegationFilterConfig.value.hideZeroBalance)
        assertEquals(0.0, vm2.delegationFilterConfig.value.minAmountMl, 0.001)

        val vm3 = MintlayerSurveillanceViewModel(app)
        assertFalse(vm3.delegationFilterConfig.value.isActive)
        assertFalse(vm3.delegationFilterConfig.value.hideZeroBalance)
    }

    @Test
    fun `liveTrackerRendersDelegationFilterChipsCustomInputAndOfficialMintlayerTerminology`() {
        val wallet = buildSampleStakingWallet()
        var filterState by mutableStateOf(DelegationFilterConfig())

        composeTestRule.setContent {
            MyApplicationTheme {
                DropdownOverlayHost {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        WalletLiveFlowTrackerCard(
                            wallet = wallet,
                            currentPriceUsd = 0.04,
                            isStreaming = false,
                            onSelectCounterpartyWallet = {},
                            onToggleSaveWallet = {},
                            focusedSection = -1,
                            delegationFilterConfig = filterState,
                            onUpdateDelegationMinMl = { minMl ->
                                filterState = DelegationFilterConfig(
                                    minAmountMl = minMl,
                                    hideZeroBalance = minMl > 0.0
                                )
                            },
                            onSetHideZeroDelegations = { hideZero ->
                                filterState = DelegationFilterConfig(
                                    minAmountMl = 0.0,
                                    hideZeroBalance = hideZero
                                )
                            },
                            onResetDelegationFilter = {
                                filterState = DelegationFilterConfig()
                            }
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify official Mintlayer labels and filter bar render
        composeTestRule.onNodeWithTag("delegation_filter_bar", useUnmergedTree = true).assertExists()
        assertTrue(composeTestRule.onAllNodesWithText("Delegation #1", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Staking Pool Pledge #2", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Withdrawn Delegation #5", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("STAKED TO POOL (POOL ID)", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("SPEND DESTINATION", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("DELEGATED + POOL PLEDGE", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("LOCKED ML (MATURITY LOCK)", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        // Tap < 10 ML quick threshold chip -> hides 3 small/withdrawn delegations while keeping exact Total Controlled ML
        composeTestRule.onNodeWithTag("delegation_filter_chip_lt_10").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(10.0, filterState.minAmountMl, 0.001)
        composeTestRule.onNodeWithTag("delegation_hidden_notice_pill").assertExists()
        assertTrue(composeTestRule.onAllNodesWithText("Withdrawn Delegation", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("105,505.75 ML", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        // Tap CUSTOM chip and apply 60000 ML -> triggers empty filtered state with 1-tap reset button
        composeTestRule.onNodeWithTag("delegation_filter_chip_custom").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("delegation_custom_min_input").performScrollTo().performTextReplacement("60000")
        composeTestRule.onNodeWithTag("delegation_custom_apply_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(60_000.0, filterState.minAmountMl, 0.001)
        composeTestRule.onNodeWithTag("delegation_empty_filter_reset_btn").assertExists()

        // Tap reset button -> restores ALL 5 delegations
        composeTestRule.onNodeWithTag("delegation_empty_filter_reset_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(filterState.isActive)
        assertTrue(composeTestRule.onAllNodesWithText("Withdrawn Delegation #5", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `guideScreenDocumentsSmallDelegationFilterAndOfficialStakingTerminology`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                DropdownOverlayHost {
                    Box(modifier = Modifier.height(900.dp)) {
                        GuideScreen()
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Search inline in GuideScreen for "Delegation" and verify official Mintlayer staking terminology
        composeTestRule.onNodeWithTag("guide_search_input").assertIsDisplayed().performTextReplacement("Delegation")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("guide_card_guide_stake_delegations").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText(
                "Creating, Funding & Withdrawing Delegations (mdelg1)",
                substring = true,
                useUnmergedTree = true
            ).fetchSemanticsNodes().isNotEmpty()
        )
        assertFalse(
            composeTestRule.onAllNodes(hasText("validator", substring = true, ignoreCase = true), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }
}
