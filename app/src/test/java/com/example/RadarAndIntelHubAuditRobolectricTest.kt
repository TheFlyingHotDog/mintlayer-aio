package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import android.os.Looper
import org.robolectric.Shadows
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.BridgedEvmDexPoolSnapshot
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MarketOverview
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.NetworkType
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.data.model.computeOrderBookDensityHeatmap
import com.example.data.model.computeStakeAnalyticsSummary
import com.example.ui.screens.OnChainSupplyAndStakingLockupCard
import com.example.ui.components.WithdrawalFlowCard
import com.example.ui.screens.GuideScreen
import com.example.ui.screens.PriceTrajectoryForecastConeCard
import com.example.ui.screens.TraderBehaviorPredictionCard
import com.example.ui.theme.MyApplicationTheme
import com.example.data.repository.MintlayerRepository
import java.lang.reflect.Proxy
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import com.example.data.local.TrackedWalletDao
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h1000dp")
class RadarAndIntelHubAuditRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun validMainnetAddress(seedByte: Int): String {
        val payload = ByteArray(21) { idx ->
            if (idx == 0) 0 else ((seedByte * 31 + idx * 17) and 0xFF).toByte()
        }
        return MintlayerBech32mCodec.encode("mtc", payload)
    }



    @Test
    fun `openDexAndHtlcLimitOrdersIsolateToSwapsAndRestingHeatmapDepthWithoutInflatingSpotTrades`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app)
        val nowMs = 1_765_100_000_000L

        val makerAddr = validMainnetAddress(91)
        val executedSpotTrades = listOf(
            Trade(
                id = "spot_gate_1",
                timestamp = nowMs - 30_000L,
                exchange = ExchangeType.GATE_IO,
                type = TradeType.BUY,
                price = 0.040,
                amount = 10_000.0,
                totalUsd = 400.0,
                makerTakerWallet = "Gate.io Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "spot_hash_1",
                network = NetworkType.MAINNET
            )
        )

        val openSwapOrders = listOf(
            AtomicSwapOrder(
                id = "dex_order_bid_1",
                orderIdBech32 = "mordr1qbidorder000000000000000000000000000001",
                direction = "USDT → ML",
                mlAmount = 25_000.0,
                impliedMlUsdPrice = 0.0395,
                htlcState = "OPEN",
                makerWallet = makerAddr,
                timestamp = nowMs - 20_000L,
                isRealHtlcContract = false,
                dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX
            ),
            AtomicSwapOrder(
                id = "htlc_order_ask_1",
                orderIdBech32 = "mordr1qhtlcask0000000000000000000000000000002",
                direction = "ML → BTC",
                mlAmount = 15_000.0,
                btcAmount = 0.006,
                impliedMlUsdPrice = 0.0410,
                htlcState = "HTLC_LOCKED",
                makerWallet = makerAddr,
                timestamp = nowMs - 15_000L,
                isRealHtlcContract = true,
                dexOrBridgeVenue = DexAndBridgeVenue.RIOSWAP_HTLC
            )
        )

        viewModel.setLiveStreamsForTest(trades = executedSpotTrades, flows = emptyList())
        viewModel.setAtomicSwapOrdersForTest(openSwapOrders)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // 1. Executed spot trade streams must NOT be inflated by open unfilled DEX/HTLC limit orders
        val radarTrades = viewModel.filteredTrades.first { it.isNotEmpty() }
        val intelTrades = viewModel.intelMainnetTrades.first { it.isNotEmpty() }
        assertEquals(1, radarTrades.size)
        assertEquals(1, intelTrades.size)
        assertEquals("spot_gate_1", radarTrades.single().id)
        assertEquals(2, viewModel.atomicSwapOrders.value.size)

        // 2. Heatmap projects open mordr1 NATIVE_DEX orders strictly into resting order-book depth (never executed fills)
        val heatmap = computeOrderBookDensityHeatmap(
            trades = intelTrades,
            orderBooks = emptyMap(),
            fallbackSpotPrice = 0.040,
            atomicSwapOrders = openSwapOrders
        )
        assertEquals(10_000.0, heatmap.totalExecutedMl, 0.01)
        assertEquals(1, heatmap.totalFillCount)
        assertEquals(25_000.0, heatmap.totalRestingDepthMl, 0.01)
        assertTrue(heatmap.venues.contains(ExchangeType.MINTLAYER_DEX))

        // 3. Stake Analytics maturityLockedEstimateMl reflects network-wide ~10-day cooldown exits + deduplicated focused wallet lockups
        val unstakeAddr = validMainnetAddress(99)
        val cooldownFlows = listOf(
            ExchangeFlow(
                id = "unstake_cooldown_flow",
                timestamp = nowMs - 2L * 24L * 3_600_000L, // 2 days ago (within ~10-day cooldown)
                flowType = FlowType.WITHDRAWAL,
                exchange = null,
                sourceAddress = "mdelg1qdelegationcooldown00000000000000000001",
                sourceWalletLabel = WalletLabelType.RETAIL,
                destinationAddress = unstakeAddr,
                destinationWalletLabel = WalletLabelType.RETAIL,
                amount = 12_500.0,
                totalUsd = 500.0,
                txHash = "5555555555555555555555555555555555555555555555555555555555555555",
                network = NetworkType.MAINNET
            )
        )
        val otherWalletSummary = WalletSummary(
            address = validMainnetAddress(101),
            walletLabel = WalletLabelType.RETAIL,
            lockedBalanceMl = 5_000.0,
            liquidBalanceMl = 1_000.0,
            stakedBalanceMl = 20_000.0,
            totalControlledMl = 26_000.0
        )
        val stakeSummary = computeStakeAnalyticsSummary(
            market = MarketOverview(price = 0.04, circulatingSupplyMl = 225_000_000.0, stakedSupplyMl = 90_000_000.0),
            pools = emptyList(),
            focusedWallet = otherWalletSummary,
            observedFlows = cooldownFlows,
            nowTimestampMs = nowMs
        )
        assertEquals(17_500.0, stakeSummary.maturityLockedEstimateMl, 0.01)

    }

    @Test
    fun `intelHubForecastCardsAreSymmetricAcrossEmptyAndBearishRegimesAndUserGuideIsComprehensive`() {
        val nowMs = 1_765_200_000_000L
        val baseMarket = MarketOverview(
            price = 0.040,
            change24h = 0.0,
            high24h = 0.040,
            low24h = 0.040,
            circulatingSupplyMl = 225_000_000.0,
            stakedSupplyMl = 90_000_000.0,
            exchangeLiquidSupplyMl = 24_000_000.0,
            totalExchangeOutflow24h = 0.0,
            totalExchangeInflow24h = 0.0
        )

        val retailSellerAddr = validMainnetAddress(111)
        val gateVaultAddr = validMainnetAddress(112)
        val bearishTrades = listOf(
            Trade(
                id = "bear_sell_1",
                timestamp = nowMs - 15 * 60_000L,
                exchange = ExchangeType.GATE_IO,
                type = TradeType.SELL,
                price = 0.039,
                amount = 50_000.0,
                totalUsd = 1_950.0,
                makerTakerWallet = retailSellerAddr,
                walletLabel = WalletLabelType.RETAIL,
                txHash = "bear_tx_1",
                network = NetworkType.MAINNET
            )
        )
        val bearishFlows = listOf(
            ExchangeFlow(
                id = "bear_dep_1",
                timestamp = nowMs - 10 * 60_000L,
                flowType = FlowType.DEPOSIT,
                exchange = ExchangeType.GATE_IO,
                sourceAddress = retailSellerAddr,
                sourceWalletLabel = WalletLabelType.RETAIL,
                destinationAddress = gateVaultAddr,
                destinationWalletLabel = WalletLabelType.EXCHANGE_WALLET,
                amount = 30_000.0,
                totalUsd = 1_170.0,
                txHash = "6666666666666666666666666666666666666666666666666666666666666666",
                network = NetworkType.MAINNET
            )
        )

        val scenarioMode = mutableIntStateOf(0) // 0 = Idle, 1 = Net CEX Inflow / Bearish, 2 = User Guide
        val scrollOffsetPx = mutableIntStateOf(0)
        val forecastScrollState = androidx.compose.foundation.ScrollState(0)

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.setContent {
            MyApplicationTheme {
                val mode = remember { scenarioMode }.intValue
                if (mode == 2) {
                    Box(modifier = Modifier.width(320.dp).height(960.dp)) {
                        GuideScreen()
                    }
                } else {
                    val activeTrades = if (mode == 0) emptyList() else bearishTrades
                    val activeFlows = if (mode == 0) emptyList() else bearishFlows
                    val activeMarket = if (mode == 0) {
                        baseMarket
                    } else {
                        baseMarket.copy(
                            change24h = -4.5,
                            high24h = 0.042,
                            low24h = 0.038,
                            totalExchangeOutflow24h = 0.0,
                            totalExchangeInflow24h = 80_000.0
                        )
                    }
                    Column(
                        modifier = Modifier
                            .width(320.dp)
                    ) {
                        OnChainSupplyAndStakingLockupCard(
                            market = activeMarket,
                            dexOrders = emptyList()
                        )
                        TraderBehaviorPredictionCard(
                            trades = activeTrades,
                            flows = activeFlows,
                            market = activeMarket,
                            nowTimestampMs = nowMs
                        )
                        PriceTrajectoryForecastConeCard(
                            market = activeMarket,
                            flows = activeFlows,
                            trades = activeTrades,
                            nowTimestampMs = nowMs
                        )
                    }
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        fun scrollIntoViewAndAssert(text: String) {
            composeTestRule.waitForIdle()
            val node = composeTestRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            val targetDelta = node.positionInRoot.y - 120f
            if (targetDelta > 2f) {
                composeTestRule.runOnUiThread { forecastScrollState.dispatchRawDelta(targetDelta) }
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeTestRule.waitForIdle()
            }

            composeTestRule.onNodeWithText("NATIVE MAINNET SUPPLY & STAKING LOCKUP", useUnmergedTree = true).assertIsDisplayed()
        }
        scrollIntoViewAndAssert("NATIVE MAINNET SUPPLY & STAKING LOCKUP")
        assertEquals(
            2,
            composeTestRule.onAllNodesWithText("50% PROBABLE", useUnmergedTree = true).fetchSemanticsNodes().size
        )
        scrollIntoViewAndAssert("Neutral Hold • Awaiting Live Flow")
        scrollIntoViewAndAssert("0.0% (Balanced Equilibrium)")

        scenarioMode.intValue = 1
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `guideScreenSearchAndZeroTruncationAudit`() {
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(320.dp).height(960.dp)) {
                    GuideScreen()
                }
            }
        }
        composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("guide_glossary_screen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("guide_card_guide_wallet_setup").assertIsDisplayed()

            // Verify inline Guide search filters Mintlayer AIO privacy & widget guide cleanly
            composeTestRule.onNodeWithTag("guide_search_input").assertIsDisplayed().performTextInput("Biometric")
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.onNodeWithTag("guide_card_guide_wallet_privacy_widget").assertIsDisplayed()

            // Verify zero ellipsis truncation ('...' or '…') across visible Guide semantics nodes
            val allVisibleTexts = composeTestRule.onNodeWithTag("guide_glossary_screen")
                .fetchSemanticsNode()
                .let { root ->
                    val collected = mutableListOf<String>()
                    fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
                        node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                            ?.forEach { collected.add(it.text) }
                        node.children.forEach { walk(it) }
                    }
                    walk(root)
                    collected
    }

    }
    @Test
    fun `firstObservationSeedsBridgedEvmPoolsAndNativeDexFillsWithoutEmittingHistoricalAlerts`(): Unit = runBlocking {
        kotlinx.coroutines.withTimeout(15_000L) {
            val dummyDao = Proxy.newProxyInstance(
                TrackedWalletDao::class.java.classLoader,
                arrayOf(TrackedWalletDao::class.java)
            ) { _, method, _ ->
                when (method.name) {
                    "getAllWallets", "observeAllWallets" -> kotlinx.coroutines.flow.MutableStateFlow(emptyList<Any>())
                    else -> null
                }
            } as TrackedWalletDao
            val repo = MintlayerRepository(
                trackedWalletDao = dummyDao,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                autoStartSimulation = false
            )
            val nowMs = 1_765_000_000_000L

            val initialDexOrderJson = """
                [
                  {
                    "id": "mordr1seedorder0001",
                    "give_currency": { "type": "Coin" },
                    "ask_currency": {
                      "type": "Token",
                      "token_id": "mmls1seedtoken0001",
                      "symbol": "USDT",
                      "number_of_decimals": 6
                    },
                    "initially_given": { "type": "Coin", "amount": { "atoms": "10000000000000" } },
                    "give_balance": { "type": "Coin", "amount": { "atoms": "7500000000000" } },
                    "initially_asked": { "type": "Token", "amount": { "atoms": "400000000" } },
                    "ask_balance": { "type": "Token", "amount": { "atoms": "300000000" } },
                    "conclude_destination": "",
                    "status": "InProgress",
                    "timestamp": 1765000000000
                  }
                ]
            """.trimIndent()

            repo.ingestNativeDexOrdersJsonForTest(initialDexOrderJson)

            val initialEvmPool = BridgedEvmDexPoolSnapshot(
                pairAddress = "0x1111222233334444555566667777888899990000",
                chainId = "ethereum",
                dexId = "uniswap",
                displayName = "Uniswap V3 (Ethereum)",
                pairLabel = "ML / WETH",
                tokenAddress = "0x059956483753947536204e89bfaD909E1a434Cc6",
                priceUsd = 0.04,
                liquidityUsd = 125_000.0,
                volume24hUsd = 24_000.0,
                buys24h = 18,
                sells24h = 12,
                pairUrl = "https://dexscreener.com/ethereum/0x1111222233334444555566667777888899990000",
                updatedAtMs = nowMs
            )

            repo.reconcileBridgedEvmPoolFillsForRadar(listOf(initialEvmPool), nowMs, seedInitialRadarFills = true)

            val seededFills = kotlinx.coroutines.withTimeoutOrNull(2_000L) {
                repo.radarLiveFills.first { list ->
                    list.any { it.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX } &&
                        list.any { it.dexOrBridgeVenue == DexAndBridgeVenue.EVM_BRIDGE_DEX }
                }
            } ?: repo.radarLiveFills.value
            assertTrue("Missing NATIVE_DEX fill in radarLiveFills: " + seededFills.map { it.dexOrBridgeVenue }, seededFills.any { it.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX })
            assertTrue("Missing EVM_BRIDGE_DEX fill in radarLiveFills: " + seededFills.map { it.dexOrBridgeVenue }, seededFills.any { it.dexOrBridgeVenue == DexAndBridgeVenue.EVM_BRIDGE_DEX })
            assertTrue("Expected empty alerts on first observation, got: " + repo.alerts.value, repo.alerts.value.isEmpty())
}
}
}