package com.example.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletCoinFlowEvent
import com.example.data.model.WalletFlowCategory
import com.example.data.model.WalletLabelType
import com.example.ui.screens.CompactSideBySideOrderCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TradeCardProofTierRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun tradeCard_displaysConfirmedProofTierAndBlockHeightChip() {
        val confirmedTrade = Trade(
            id = "trade_confirmed_1",
            timestamp = 1_732_900_000_000L,
            exchange = ExchangeType.MINTLAYER_DEX,
            type = TradeType.BUY,
            price = 0.052,
            amount = 1_250.0,
            totalUsd = 65.0,
            makerTakerWallet = "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq1",
            txHash = "tx_confirmed_1",
            confirmedBlockHeight = 1489200L,
            originProofTier = "ON_CHAIN_CONFIRMED"
        )

        composeTestRule.setContent {
            TradeCard(
                trade = confirmedTrade,
                isSaved = false,
                nowMs = 1_732_900_030_000L,
                onInspectWallet = {},
                onToggleSaveWallet = {}
            )
        }

        composeTestRule.onNode(
            hasText("CONFIRMED") and hasAnyAncestor(hasTestTag("proof_tier_badge_trade_confirmed_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNode(
            hasText("#1489200") and hasAnyAncestor(hasTestTag("confirmed_block_height_trade_confirmed_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()
    }

    @Test
    fun tradeCard_displaysMempoolBadgeAndHidesBlockHeightForUnconfirmedTx() {
        val mempoolTrade = Trade(
            id = "trade_mempool_1",
            timestamp = 1_732_900_000_000L,
            exchange = ExchangeType.MINTLAYER_DEX,
            type = TradeType.SELL,
            price = 0.051,
            amount = 800.0,
            totalUsd = 40.8,
            makerTakerWallet = "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq2",
            txHash = "tx_mempool_1",
            confirmedBlockHeight = null,
            originProofTier = "MEMPOOL_UNCONFIRMED"
        )

        composeTestRule.setContent {
            TradeCard(
                trade = mempoolTrade,
                isSaved = false,
                nowMs = 1_732_900_010_000L,
                onInspectWallet = {},
                onToggleSaveWallet = {}
            )
        }

        composeTestRule.onNode(
            hasText("MEMPOOL") and hasAnyAncestor(hasTestTag("proof_tier_badge_trade_mempool_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNodeWithTag("confirmed_block_height_trade_mempool_1", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun tradeCard_displaysBridgeBadgeForCrossChainBridgeTier() {
        val bridgeTrade = Trade(
            id = "trade_bridge_1",
            timestamp = 1_732_900_000_000L,
            exchange = ExchangeType.MINTLAYER_DEX,
            type = TradeType.BUY,
            price = 0.053,
            amount = 5_000.0,
            totalUsd = 265.0,
            makerTakerWallet = "ml1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq5",
            txHash = "tx_bridge_1",
            dexOrBridgeVenue = DexAndBridgeVenue.EVM_BRIDGE_DEX,
            confirmedBlockHeight = 1489250L,
            originProofTier = "CROSS_CHAIN_BRIDGE"
        )

        composeTestRule.setContent {
            TradeCard(
                trade = bridgeTrade,
                isSaved = false,
                nowMs = 1_732_900_020_000L,
                onInspectWallet = {},
                onToggleSaveWallet = {}
            )
        }

        composeTestRule.onNode(
            hasText("BRIDGE") and hasAnyAncestor(hasTestTag("proof_tier_badge_trade_bridge_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNode(
            hasText("#1489250") and hasAnyAncestor(hasTestTag("confirmed_block_height_trade_bridge_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()
    }

    @Test
    fun tradeCard_displaysMarketFeedBadgeForAggregateMarketFeedTier() {
        val marketFeedTrade = Trade(
            id = "trade_market_feed_1",
            timestamp = 1_732_900_000_000L,
            exchange = ExchangeType.GATE_IO,
            type = TradeType.SELL,
            price = 0.050,
            amount = 2_000.0,
            totalUsd = 100.0,
            makerTakerWallet = "gateio-spot",
            txHash = "feed_gateio_1",
            confirmedBlockHeight = null,
            originProofTier = "AGGREGATE_MARKET_FEED"
        )

        composeTestRule.setContent {
            TradeCard(
                trade = marketFeedTrade,
                isSaved = false,
                nowMs = 1_732_900_015_000L,
                onInspectWallet = {},
                onToggleSaveWallet = {}
            )
        }

        composeTestRule.onNode(
            hasText("ON-CHAIN DEX") and hasAnyAncestor(hasTestTag("proof_tier_badge_trade_market_feed_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNodeWithTag("confirmed_block_height_trade_market_feed_1", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun compactSideBySideOrderCard_displaysCompactProofTierAndBlockHeight() {
        val trade = Trade(
            id = "compact_trade_1",
            timestamp = 1_732_900_000_000L,
            exchange = ExchangeType.MINTLAYER_DEX,
            type = TradeType.BUY,
            price = 0.054,
            amount = 3_200.0,
            totalUsd = 172.8,
            makerTakerWallet = "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq9",
            txHash = "tx_compact_1",
            confirmedBlockHeight = 1490001L,
            originProofTier = "ON_CHAIN_CONFIRMED"
        )

        composeTestRule.setContent {
            CompactSideBySideOrderCard(
                trade = trade,
                isBuyColumn = true,
                savedWalletMap = emptyMap(),
                nowMs = 1_732_900_020_000L,
                onInspectWallet = {}
            )
        }

        composeTestRule.onNode(
            hasText("CONFIRMED") and hasAnyAncestor(hasTestTag("compact_proof_tier_compact_trade_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNode(
            hasText("#1490001") and hasAnyAncestor(hasTestTag("compact_block_height_compact_trade_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()
    }

    @Test
    fun withdrawalFlowCard_andWalletCoinFlowRow_displayProofTierAndBlockHeight() {
        val flow = ExchangeFlow(
            id = "flow_1",
            txHash = "tx_flow_1",
            timestamp = 1_732_900_000_000L,
            exchange = ExchangeType.MEXC,
            flowType = FlowType.WITHDRAWAL,
            amount = 4_500.0,
            totalUsd = 238.5,
            sourceAddress = "mexc-hot",
            destinationAddress = "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq7",
            sourceWalletLabel = WalletLabelType.EXCHANGE_WALLET,
            destinationWalletLabel = WalletLabelType.RETAIL,
            confirmedBlockHeight = 1490100L,
            originProofTier = "ON_CHAIN_CONFIRMED"
        )
        val flowEvent = WalletCoinFlowEvent(
            id = "wfe_1",
            txHash = "tx_wfe_1",
            timestamp = 1_732_900_000_000L,
            isIncoming = true,
            amountMl = 1_500.0,
            totalUsd = 79.5,
            counterpartyAddress = "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq8",
            counterpartyLabel = WalletLabelType.RETAIL,
            counterpartyName = "Retail Counterparty",
            flowTitle = "Received ML",
            flowDescription = "Confirmed transfer",
            flowCategory = WalletFlowCategory.RECEIVED,
            originProofTier = "CROSS_CHAIN_BRIDGE",
            confirmedBlockHeight = 1490200L
        )

        composeTestRule.setContent {
            WithdrawalFlowCard(
                flow = flow,
                isSaved = false,
                nowMs = 1_732_900_025_000L,
                onInspectWallet = {},
                onToggleSaveWallet = {}
            )
            WalletCoinFlowEventRow(
                event = flowEvent,
                onSelectCounterparty = {}
            )
        }

        composeTestRule.onNode(
            hasText("CONFIRMED") and hasAnyAncestor(hasTestTag("flow_proof_tier_badge_flow_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNode(
            hasText("#1490100") and hasAnyAncestor(hasTestTag("flow_block_height_flow_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNode(
            hasText("BRIDGE") and hasAnyAncestor(hasTestTag("wallet_flow_proof_tier_badge_wfe_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()

        composeTestRule.onNode(
            hasText("#1490200") and hasAnyAncestor(hasTestTag("wallet_flow_block_height_wfe_1")),
            useUnmergedTree = true
        ).assertIsDisplayed()
    }
}
