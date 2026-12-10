package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.DiscoveredVenueKind
import com.example.data.model.ExchangeCandleBar
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeHistoricalCandleSnapshot
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MarketOverview
import com.example.data.model.NetworkType
import com.example.data.model.OrderBookPriceLevel
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.VenueOrderBookDepthSnapshot
import com.example.data.model.WalletLabelType
import com.example.data.remote.VenueDiscoveryEngine
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.ExchangeNetFlowTimelineChart
import com.example.ui.screens.OnChainSupplyAndStakingLockupCard
import com.example.ui.components.LiveExchangeWalletFlowGraph
import com.example.ui.components.computeExchangeHourlyVelocityMap
import com.example.ui.screens.MarketAnalyticsScreen
import com.example.ui.screens.TraderBehaviorPredictionCard
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
@Config(sdk = [36])
class IntelHubNetflowAccuracyRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()



    @Test
    fun `hourlyVelocitySparklinesBucketFiveMinuteInflowsAndOutflowsAcrossAnalyticsAndReserveCards`() {
        val nowMs = 1_760_100_000_000L
        val trades = listOf(
            Trade(
                id = "vel_gate_recent_buy",
                timestamp = nowMs - 2 * 60_000L,
                exchange = ExchangeType.GATE_IO,
                type = TradeType.BUY,
                price = 0.041,
                amount = 12_000.0,
                totalUsd = 492.0,
                makerTakerWallet = "Gate.io Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "vel_gate_tx_1",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "vel_gate_mid_buy",
                timestamp = nowMs - 32 * 60_000L,
                exchange = ExchangeType.GATE_IO,
                type = TradeType.BUY,
                price = 0.041,
                amount = 6_000.0,
                totalUsd = 246.0,
                makerTakerWallet = "Gate.io Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "vel_gate_tx_2",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "vel_gate_sell",
                timestamp = nowMs - 18 * 60_000L,
                exchange = ExchangeType.GATE_IO,
                type = TradeType.SELL,
                price = 0.041,
                amount = 3_000.0,
                totalUsd = 123.0,
                makerTakerWallet = "Gate.io Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "vel_gate_tx_3",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "vel_mexc_sell",
                timestamp = nowMs - 4 * 60_000L,
                exchange = ExchangeType.MEXC,
                type = TradeType.SELL,
                price = 0.041,
                amount = 9_000.0,
                totalUsd = 369.0,
                makerTakerWallet = "MEXC Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "vel_mexc_tx_1",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "vel_bingx_old",
                timestamp = nowMs - 95 * 60_000L,
                exchange = ExchangeType.BINGX,
                type = TradeType.BUY,
                price = 0.041,
                amount = 15_000.0,
                totalUsd = 615.0,
                makerTakerWallet = "BingX Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "vel_bingx_tx_old",
                network = NetworkType.MAINNET
            )
        )

        val flows = listOf(
            ExchangeFlow(
                id = "vel_bitget_wd",
                timestamp = nowMs - 3 * 60_000L,
                flowType = FlowType.WITHDRAWAL,
                exchange = ExchangeType.BITGET,
                sourceAddress = "mtc1qsyntheticbitgetvault0000000000000000001",
                sourceWalletLabel = WalletLabelType.EXCHANGE_WALLET,
                destinationAddress = "mtc1qsyntheticselfcustody0000000000000000002",
                destinationWalletLabel = WalletLabelType.RETAIL,
                amount = 6_000.0,
                totalUsd = 246.0,
                txHash = "aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899",
                network = NetworkType.MAINNET
            )
        )

        val velocityMap = computeExchangeHourlyVelocityMap(
            trades = trades,
            flows = flows,
            nowTimestampMs = nowMs
        )
        val gateSnap = velocityMap.getValue(ExchangeType.GATE_IO)
        assertEquals(12, gateSnap.outflowBucketsMl.size)
        assertEquals(12_000.0, gateSnap.outflowBucketsMl[11], 0.01)
        assertEquals(6_000.0, gateSnap.outflowBucketsMl[5], 0.01)
        assertEquals(300.0, gateSnap.avgOutflowMlPerMin, 0.01)
        assertEquals(50.0, gateSnap.avgInflowMlPerMin, 0.01)
        assertEquals(2_400.0, gateSnap.latest5mOutflowMlPerMin, 0.01)

        val bingxSnap = velocityMap.getValue(ExchangeType.BINGX)
        assertEquals(0.0, bingxSnap.totalOutflow1hMl, 0.001)
        assertEquals(0.0, bingxSnap.avgOutflowMlPerMin, 0.001)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(
                    modifier = Modifier
                        .width(320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    ExchangeNetFlowTimelineChart(
                        flows = flows,
                        trades = trades,
                        nowTimestampMs = nowMs
                    )
                    OnChainSupplyAndStakingLockupCard(
                        market = MarketOverview(
                            price = 0.041,
                            circulatingSupplyMl = 225_000_000.0,
                            stakedSupplyMl = 90_000_000.0,
                            dexLockedSupplyMl = 120_000.0
                        ),
                        dexOrders = emptyList()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("onchain_supply_staking_lockup_card")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `onChainSupplyLockupCardDisplaysStakedRatioAndDexLockedSupply`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                Column(
                    modifier = Modifier
                        .width(340.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    OnChainSupplyAndStakingLockupCard(
                        market = MarketOverview(
                            price = 0.041,
                            circulatingSupplyMl = 225_000_000.0,
                            stakedSupplyMl = 90_000_000.0,
                            dexLockedSupplyMl = 300_000.0
                        ),
                        dexOrders = emptyList()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("40.0% STAKED", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("NATIVE MAINNET SUPPLY & STAKING LOCKUP", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }


    @Test
    fun `venueDiscoveryEnforcesMintlayerDexOnlyAndHttpsDexScreenerQuery`() {
        assertEquals(ExchangeType.MINTLAYER_DEX, VenueDiscoveryEngine.mapIdentifierToExchangeType("mintlayer_dex", "Mintlayer Native DEX"))
        org.junit.Assert.assertNull(VenueDiscoveryEngine.mapIdentifierToExchangeType("gate", "Gate.io"))
        org.junit.Assert.assertNull(VenueDiscoveryEngine.mapIdentifierToExchangeType("kucoin", "KuCoin"))
        org.junit.Assert.assertNull(VenueDiscoveryEngine.mapIdentifierToExchangeType("mexc", "MEXC"))

        val built = VenueDiscoveryEngine.buildDexScreenerSearchUrl("ML / USDT")
        assertTrue(built.isHttps)
        assertEquals("api.dexscreener.com", built.host)
        assertEquals("ML / USDT", built.queryParameter("q"))
    }



    @Test
    fun `posStakingDelegationParsesDelegateAndUnstakeTransactionsAndShowsQuietWindowNetworkStakedNote`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = testScope,
            autoStartSimulation = false
        )

        try {
            val nowMs = 1_763_490_000_000L
            val threeDaysAgoSec = (nowMs - 3L * 86_400_000L) / 1000L
            val fiveDaysAgoSec = (nowMs - 5L * 86_400_000L) / 1000L
            val fourDaysAgoSec = (nowMs - 4L * 86_400_000L) / 1000L

            // 1) DelegateStaking with Transfer change output at index 0 (92,912 ML staked to mdelg1)
            // 2) DelegationBalance input -> LockThenTransfer unstaking output (200,004 ML unstaked from mdelg1)
            // 3) CreateDelegationId 0 ML registration with full UTXO self-change (must be ignored)
            val mainnetTxBatchJson = """
                [
                  {
                    "id": "6985f5c300112233445566778899aabbccddeeff00112233445566778899aabb",
                    "timestamp": { "timestamp": $threeDaysAgoSec },
                    "fee": { "atoms": "20000000000", "decimal": "0.2" },
                    "inputs": [
                      {
                        "input": { "input_type": "Utxo" },
                        "utxo": {
                          "type": "Transfer",
                          "destination": "mtc1qsenderwallet00000000000000000000000001",
                          "value": { "type": "Coin", "amount": { "atoms": "10000000000000000", "decimal": "100000" } }
                        }
                      }
                    ],
                    "outputs": [
                      {
                        "type": "Transfer",
                        "destination": "mtc1qnewlyderivedchange00000000000000000002",
                        "value": { "type": "Coin", "amount": { "atoms": "708780000000000", "decimal": "7087.8" } }
                      },
                      {
                        "type": "DelegateStaking",
                        "delegation_id": "mdelg1qtargetdelegation0000000000000000000003",
                        "amount": { "atoms": "9291200000000000", "decimal": "92912" }
                      }
                    ]
                  },
                  {
                    "id": "92cd8eda00112233445566778899aabbccddeeff00112233445566778899ccdd",
                    "timestamp": { "timestamp": $fiveDaysAgoSec },
                    "fee": { "atoms": "20000000000", "decimal": "0.2" },
                    "inputs": [
                      {
                        "input": {
                          "input_type": "Account",
                          "account_type": "DelegationBalance",
                          "delegation_id": "mdelg1qunstakingdelegation000000000000000004",
                          "amount": { "atoms": "20000400000000000", "decimal": "200004" }
                        },
                        "utxo": null
                      }
                    ],
                    "outputs": [
                      {
                        "type": "LockThenTransfer",
                        "destination": "mtc1qownerreceivingunstake00000000000000005",
                        "lock": { "type": "ForBlockCount", "content": 7200 },
                        "value": { "type": "Coin", "amount": { "atoms": "20000380000000000", "decimal": "200003.8" } }
                      }
                    ]
                  },
                  {
                    "id": "aa11bb2200112233445566778899aabbccddeeff00112233445566778899eeff",
                    "timestamp": { "timestamp": $fourDaysAgoSec },
                    "fee": { "atoms": "20000000000", "decimal": "0.2" },
                    "inputs": [
                      {
                        "input": { "input_type": "Utxo" },
                        "utxo": {
                          "type": "Transfer",
                          "destination": "mtc1qsenderwallet00000000000000000000000001",
                          "value": { "type": "Coin", "amount": { "atoms": "9291240000000000", "decimal": "92912.4" } }
                        }
                      }
                    ],
                    "outputs": [
                      {
                        "type": "CreateDelegationId",
                        "pool_id": "mpool1qactivepool0000000000000000000000000006",
                        "destination": "mtc1qsenderwallet00000000000000000000000001"
                      },
                      {
                        "type": "Transfer",
                        "destination": "mtc1qchangeaftercreateid0000000000000000007",
                        "value": { "type": "Coin", "amount": { "atoms": "9291220000000000", "decimal": "92912.2" } }
                      }
                    ]
                  }
                ]
            """.trimIndent()

            val parsedFlows = repo.parseMainnetTransactionsToFlows(
                body = mainnetTxBatchJson,
                existingTxHashes = emptySet(),
                spotPriceUsd = 0.041
            )

            // Only the real DelegateStaking (92,912 ML) and DelegationBalance unstaking (200,004 ML) are emitted;
            // the 0 ML CreateDelegationId self-change registration is excluded!
            assertEquals(2, parsedFlows.size)

            val stakeFlow = parsedFlows.first { it.txHash.startsWith("6985f5c3") }
            assertEquals("mdelg1qtargetdelegation0000000000000000000003", stakeFlow.destinationAddress)
            assertEquals(92_912.0, stakeFlow.amount, 0.01)

            val unstakeFlow = parsedFlows.first { it.txHash.startsWith("92cd8eda") }
            assertEquals("mdelg1qunstakingdelegation000000000000000004", unstakeFlow.sourceAddress)
            assertEquals("mtc1qownerreceivingunstake00000000000000005", unstakeFlow.destinationAddress)
            assertEquals(200_003.8, unstakeFlow.amount, 0.01)

            composeTestRule.setContent {
                MyApplicationTheme {
                    Column(
                        modifier = Modifier
                            .width(340.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        LiveExchangeWalletFlowGraph(
                            flows = parsedFlows,
                            isStreaming = true,
                            trades = emptyList(),
                            networkStakedSupplyMl = 142_500_000.0,
                            nowTimestampMs = nowMs
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Default 1D window has 0 new staking tx (events occurred 3d and 5d ago) -> shows 0 ML + live network staked note
            composeTestRule.onNode(
                hasText("0 new in 1D • 142.50M ML Network Staked") and
                    hasAnyAncestor(hasTestTag("cohort_routing_row_pos_staking")),
                useUnmergedTree = true
            ).performScrollTo().assertIsDisplayed()

            // Switch to 1W window -> captures both 92.9K staked and 200.0K unstaked (292.9K ML total)
            composeTestRule.onNodeWithTag("topology_period_1W").performScrollTo().performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNode(
                hasText("Staked +92.9K • Unstaked -200.0K") and
                    hasAnyAncestor(hasTestTag("cohort_routing_row_pos_staking")),
                useUnmergedTree = true
            ).performScrollTo().assertIsDisplayed()
            composeTestRule.onNode(
                hasText("292.9K ML") and
                    hasAnyAncestor(hasTestTag("cohort_routing_row_pos_staking")),
                useUnmergedTree = true
            ).performScrollTo().assertIsDisplayed()
        } finally {
            repo.close()
            testScope.cancel()
            db.close()
        }
    }
}

