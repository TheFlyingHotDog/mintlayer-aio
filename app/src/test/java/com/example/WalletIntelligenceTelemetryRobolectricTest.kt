package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.data.model.ExchangeType
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.WalletCoinFlowEvent
import com.example.data.model.WalletFlowCategory
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.theme.MyApplicationTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class WalletIntelligenceTelemetryRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun walletIntelligenceSeparatesOnChainFlowsFromVerifiedCexTelemetryWithoutFallbackInflation() {
        val addr = "mtc1qstrictverifiedwallethubtest0000000001"
        val walletSummary = WalletSummary(
            address = addr,
            nickname = "Verified Self-Custody Staker",
            category = "Retail Self-Custody",
            walletLabel = WalletLabelType.RETAIL,
            classificationConfidence = 100,
            classificationReason = "Strict co-spend & staking cluster",
            estimatedBalance = 120_500.0,
            liquidBalanceMl = 20_500.0,
            lockedBalanceMl = 0.0,
            stakedBalanceMl = 100_000.0,
            totalControlledMl = 120_500.0,
            hasStakedCoins = true,
            delegationCount = 1,
            delegatedPoolCount = 1,
            derivedAddressCount = 1,
            derivedAddresses = listOf(
                HdDerivedAddressInfo(
                    address = addr,
                    roleLabel = "Primary Seed Address",
                    liquidBalanceMl = 20_500.0,
                    stakedBalanceMl = 100_000.0,
                    totalReceivedMl = 145_000.0,
                    totalSentMl = 24_500.0,
                    txCount = 4,
                    hopDepth = 0,
                    discoveryDirection = "SEED"
                )
            ),
            liveFlows = listOf(
                WalletCoinFlowEvent(
                    id = "f1",
                    txHash = "tx_cex_in",
                    timestamp = System.currentTimeMillis() - 60_000L,
                    isIncoming = true,
                    amountMl = 1_250.0,
                    totalUsd = 50.0,
                    counterpartyAddress = "ml1qgatevault0d0707963952f2fba59dd06f2b425",
                    counterpartyLabel = WalletLabelType.EXCHANGE_WALLET,
                    counterpartyName = "Gate.io",
                    exchange = ExchangeType.GATE_IO,
                    flowTitle = "RECEIVED +1,250.00 ML INTO HD WALLET",
                    flowDescription = "Verified withdrawal from Gate.io",
                    flowCategory = WalletFlowCategory.RECEIVED,
                    derivedAddressUsed = addr
                ),
                WalletCoinFlowEvent(
                    id = "f2",
                    txHash = "tx_peer_out",
                    timestamp = System.currentTimeMillis() - 30_000L,
                    isIncoming = false,
                    amountMl = 24_500.0,
                    totalUsd = 980.0,
                    counterpartyAddress = "mtc1qexternalpeerrecipient0000000000000099",
                    counterpartyLabel = WalletLabelType.RETAIL,
                    counterpartyName = "External Mainnet Wallet",
                    exchange = null,
                    flowTitle = "SENT -24,500.00 ML (EXTERNAL TRANSFER)",
                    flowDescription = "Peer-to-peer transfer",
                    flowCategory = WalletFlowCategory.SENT,
                    derivedAddressUsed = addr
                )
            ),
            totalReceivedMl = 145_000.0,
            totalSentMl = 24_500.0,
            totalWithdrawnFromExchanges = 1_250.0,
            totalDepositedToExchanges = 0.0,
            associatedExchanges = listOf(ExchangeType.GATE_IO)
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                DropdownOverlayHost {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        WalletLiveFlowTrackerCard(
                            wallet = walletSummary,
                            currentPriceUsd = 0.04,
                            isStreaming = false,
                            onSelectCounterpartyWallet = {},
                            onToggleSaveWallet = {}
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        // 1. Both On-Chain Wallet Flows and Verified Exchange Telemetry sections exist distinctly
        composeTestRule.onNodeWithTag("wallet_intel_onchain_inflows_box", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("wallet_intel_onchain_outflows_box", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("wallet_intel_net_wallet_flow_box", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("wallet_intel_cex_withdrawals_box", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("wallet_intel_cex_deposits_box", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag("wallet_intel_net_exchange_flow_box", useUnmergedTree = true).assertExists()

        // 2. Verify each specific tile shows its exact separated total without CEX fallback inflation
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wallet_intel_onchain_inflows_box")) and hasText("+145,000.00 ML"),
            useUnmergedTree = true
        ).assertExists()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wallet_intel_onchain_outflows_box")) and hasText("-24,500.00 ML"),
            useUnmergedTree = true
        ).assertExists()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wallet_intel_net_wallet_flow_box")) and hasText("+120,500.00 ML"),
            useUnmergedTree = true
        ).assertExists()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wallet_intel_cex_withdrawals_box")) and hasText("+1,250.00 ML"),
            useUnmergedTree = true
        ).assertExists()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wallet_intel_cex_deposits_box")) and hasText("0.00 ML"),
            useUnmergedTree = true
        ).assertExists()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wallet_intel_cex_deposits_box")) and hasText("No verified CEX sends"),
            useUnmergedTree = true
        ).assertExists()
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag("wallet_intel_net_exchange_flow_box")) and hasText("+1,250.00 ML"),
            useUnmergedTree = true
        ).assertExists()
    }
}
