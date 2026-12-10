package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MarketOverview
import com.example.data.model.NetworkType
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletLabelType
import com.example.ui.components.MarketSentimentExpandableDialPanel
import com.example.ui.components.computeMarketSentiment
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
@Config(sdk = [34], qualifiers = "w320dp-h640dp-port-xhdpi")
class MarketSentimentAuditRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun unaffiliatedP2pTransfersInternalSweepsAndOpenDexOrdersDoNotDistortSentiment() {
        val nowMs = 1_765_000_000_000L
        val market = MarketOverview(
            price = 0.04,
            // Even when market overview holds combined spot+CEX 24h sums, Pillar 2 must NEVER double-count them
            totalExchangeOutflow24h = 250_000.0,
            totalExchangeInflow24h = 10_000.0
        )

        val trades = listOf(
            // Balanced executed spot trades ($400 Buy vs $400 Sell at exact same timestamp)
            Trade(
                id = "spot_buy_1",
                timestamp = nowMs,
                exchange = ExchangeType.MEXC,
                type = TradeType.BUY,
                price = 0.04,
                amount = 10_000.0,
                totalUsd = 400.0,
                makerTakerWallet = "mtc1qy732g6v0z0ag2e0566jj2hfuvk23w09c698c8cn",
                walletLabel = WalletLabelType.RETAIL,
                txHash = "spot_tx_1",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "spot_sell_1",
                timestamp = nowMs,
                exchange = ExchangeType.GATE_IO,
                type = TradeType.SELL,
                price = 0.04,
                amount = 10_000.0,
                totalUsd = 400.0,
                makerTakerWallet = "mtc1qsyntheticretailtrader0000000000000000001",
                walletLabel = WalletLabelType.RETAIL,
                txHash = "spot_tx_2",
                network = NetworkType.MAINNET
            ),
            // Massive resting open DEX sell quote (500,000 ML) — must be EXCLUDED from executed Spot & Whale pillars
            Trade(
                id = "dex_htlc_quote_99",
                timestamp = nowMs,
                exchange = ExchangeType.MINTLAYER_DEX,
                type = TradeType.SELL,
                price = 0.04,
                amount = 500_000.0,
                totalUsd = 20_000.0,
                makerTakerWallet = "Mintlayer DEX Orderbook",
                walletLabel = WalletLabelType.RETAIL,
                txHash = "mordr1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq99",
                network = NetworkType.MAINNET,
                dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX
            )
        )

        val flows = listOf(
            // 1. Self-transfer consolidation sweep (source == destination) — must be EXCLUDED
            ExchangeFlow(
                id = "self_sweep_utxo_1",
                timestamp = nowMs,
                flowType = FlowType.WITHDRAWAL,
                exchange = null,
                sourceAddress = "mtc1qy732g6v0z0ag2e0566jj2hfuvk23w09c698c8cn",
                sourceWalletLabel = WalletLabelType.RETAIL,
                destinationAddress = "mtc1qy732g6v0z0ag2e0566jj2hfuvk23w09c698c8cn",
                destinationWalletLabel = WalletLabelType.RETAIL,
                amount = 400_000.0,
                totalUsd = 16_000.0,
                isWhale = true,
                txHash = "tx_self_sweep_1",
                network = NetworkType.MAINNET
            ),
            // 2. Zero-amount metadata/noop flow — must be EXCLUDED
            ExchangeFlow(
                id = "zero_amount_flow_1",
                timestamp = nowMs,
                flowType = FlowType.WITHDRAWAL,
                exchange = null,
                sourceAddress = "mtc1qgatehotvault1111111111111111111111111",
                sourceWalletLabel = WalletLabelType.RETAIL,
                destinationAddress = "mtc1qgatecoldvault222222222222222222222222",
                destinationWalletLabel = WalletLabelType.RETAIL,
                amount = 0.0,
                totalUsd = 0.0,
                isWhale = false,
                txHash = "tx_zero_1",
                network = NetworkType.MAINNET
            )
        )

        val metrics = computeMarketSentiment(
            trades = trades,
            withdrawals = flows,
            market = market,
            referenceNowMs = nowMs
        )

        assertEquals(2, metrics.executedSpotTradeCount)
        assertEquals(0, metrics.verifiedCexFlowCount)
        assertTrue(metrics.hasSpotData)
        assertFalse(metrics.hasCexFlowData)
        assertFalse(metrics.hasWhaleData)
        assertEquals(0.0, metrics.outflowMl, 0.001)
        assertEquals(0.0, metrics.inflowMl, 0.001)
        assertEquals(0, metrics.whaleAccumCount)
        assertEquals(0, metrics.whaleDistCount)
        assertEquals(100, metrics.effectiveSpotWeightPct)
        assertEquals(50, metrics.compositeScore)
        assertEquals("NEUTRAL BALANCE", metrics.regimeLabel)
    }

    @Test
    fun emptyPillarsReweightCleanlyAndRenderHonestNeutralBadgesOn320dpPhone() {
        val nowMs = 1_765_000_000_000L
        val market = MarketOverview(price = 0.04)

        val trades = listOf(
            Trade(
                id = "retail_buy",
                timestamp = nowMs,
                exchange = ExchangeType.MEXC,
                type = TradeType.BUY,
                price = 0.04,
                amount = 8_000.0,
                totalUsd = 320.0,
                makerTakerWallet = "mtc1qy732g6v0z0ag2e0566jj2hfuvk23w09c698c8cn",
                walletLabel = WalletLabelType.RETAIL,
                txHash = "tx_b",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "retail_sell",
                timestamp = nowMs,
                exchange = ExchangeType.BITGET,
                type = TradeType.SELL,
                price = 0.04,
                amount = 2_000.0,
                totalUsd = 80.0,
                makerTakerWallet = "mtc1qsyntheticretailtrader0000000000000000001",
                walletLabel = WalletLabelType.RETAIL,
                txHash = "tx_s",
                network = NetworkType.MAINNET
            )
        )

        val metrics = computeMarketSentiment(
            trades = trades,
            withdrawals = emptyList(),
            market = market,
            referenceNowMs = nowMs
        )

        // Spot is 80% Buy; CEX & Whale have 0 events -> Spot reweights to 100% while empty pillars sit at 50 Neutral
        assertEquals(80, metrics.compositeScore)
        assertEquals("STRONG ACCUMULATION", metrics.regimeLabel)
        assertEquals(100, metrics.effectiveSpotWeightPct)
        assertEquals(0, metrics.effectiveFlowWeightPct)
        assertEquals(0, metrics.effectiveWhaleWeightPct)
        assertEquals(50.0, metrics.flowTrendScore, 0.001)
        assertEquals(50.0, metrics.whaleScore, 0.001)

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    MarketSentimentExpandableDialPanel(
                        metrics = metrics,
                        tradesCount = metrics.executedSpotTradeCount,
                        withdrawalsCount = metrics.verifiedCexFlowCount,
                        isFullScreen = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("radar_sentiment_dial_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("radar_sentiment_regime_scale_card").performScrollTo().assertIsDisplayed()
        assertEquals(
            "Both inactive CEX and Whale pillars must display 'NEUTRAL • NO DATA'",
            2,
            composeTestRule.onAllNodesWithText("NEUTRAL • NO DATA", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun exponentialRecencyDecayFavorsRecentMomentumAndAlignsScore75Boundary() {
        val nowMs = 1_765_000_000_000L
        val market = MarketOverview(price = 0.04)

        // Stale $400 SELL 3 hours ago (4 half-lives -> weight 0.0625) vs fresh $400 BUY right now (weight 1.0)
        val recencyTrades = listOf(
            Trade(
                id = "stale_sell_3h",
                timestamp = nowMs - 3 * 3_600_000L,
                exchange = ExchangeType.GATE_IO,
                type = TradeType.SELL,
                price = 0.04,
                amount = 10_000.0,
                totalUsd = 400.0,
                makerTakerWallet = "mtc1qsyntheticretailtrader0000000000000000001",
                walletLabel = WalletLabelType.RETAIL,
                txHash = "tx_stale_sell",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "fresh_buy_now",
                timestamp = nowMs,
                exchange = ExchangeType.MEXC,
                type = TradeType.BUY,
                price = 0.04,
                amount = 10_000.0,
                totalUsd = 400.0,
                makerTakerWallet = "mtc1qy732g6v0z0ag2e0566jj2hfuvk23w09c698c8cn",
                walletLabel = WalletLabelType.RETAIL,
                txHash = "tx_fresh_buy",
                network = NetworkType.MAINNET
            )
        )

        val recencyMetrics = computeMarketSentiment(
            trades = recencyTrades,
            withdrawals = emptyList(),
            market = market,
            referenceNowMs = nowMs
        )
        assertEquals(0.0, recencyMetrics.netBuyUsd, 0.01)
        assertTrue(
            "Fresh buy must strongly outweigh 3-hour-old sell under 45m exponential decay",
            recencyMetrics.compositeScore >= 90
        )

        // Verify exact regime boundary between 74 (BULLISH ACCUMULATION) and 75 (STRONG ACCUMULATION)
        val score74Metrics = computeMarketSentiment(
            trades = listOf(
                Trade(
                    id = "b74", timestamp = nowMs, exchange = ExchangeType.MEXC, type = TradeType.BUY,
                    price = 0.04, amount = 7_400.0, totalUsd = 296.0, makerTakerWallet = "mtc1qa",
                    walletLabel = WalletLabelType.RETAIL, txHash = "t74b", network = NetworkType.MAINNET
                ),
                Trade(
                    id = "s26", timestamp = nowMs, exchange = ExchangeType.MEXC, type = TradeType.SELL,
                    price = 0.04, amount = 2_600.0, totalUsd = 104.0, makerTakerWallet = "mtc1qb",
                    walletLabel = WalletLabelType.RETAIL, txHash = "t74s", network = NetworkType.MAINNET
                )
            ),
            withdrawals = emptyList(),
            market = market,
            referenceNowMs = nowMs
        )
        assertEquals(74, score74Metrics.compositeScore)
        assertEquals("BULLISH ACCUMULATION", score74Metrics.regimeLabel)

        val score75Metrics = computeMarketSentiment(
            trades = listOf(
                Trade(
                    id = "b75", timestamp = nowMs, exchange = ExchangeType.MEXC, type = TradeType.BUY,
                    price = 0.04, amount = 7_500.0, totalUsd = 300.0, makerTakerWallet = "mtc1qa",
                    walletLabel = WalletLabelType.RETAIL, txHash = "t75b", network = NetworkType.MAINNET
                ),
                Trade(
                    id = "s25", timestamp = nowMs, exchange = ExchangeType.MEXC, type = TradeType.SELL,
                    price = 0.04, amount = 2_500.0, totalUsd = 100.0, makerTakerWallet = "mtc1qb",
                    walletLabel = WalletLabelType.RETAIL, txHash = "t75s", network = NetworkType.MAINNET
                )
            ),
            withdrawals = emptyList(),
            market = market,
            referenceNowMs = nowMs
        )
        assertEquals(75, score75Metrics.compositeScore)
        assertEquals("STRONG ACCUMULATION", score75Metrics.regimeLabel)
    }
}
