package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.DiscoveredVenueEntity
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.DiscoveredVenueKind
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MintlayerNetwork
import com.example.data.model.NetworkType
import com.example.data.model.OrderBookPriceLevel
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.VenueOrderBookDepthSnapshot
import com.example.data.model.WalletLabelType
import com.example.data.remote.VenueDiscoveryEngine
import com.example.data.repository.MintlayerRepository
import com.example.ui.screens.MainScreen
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
class AlgoBotAndDexBridgeRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `factualEntityClassificationExcludesAllHeuristicBotAndAiLabels`() {
        // 1. WalletLabelType contains strictly factual Self-Custody & Staker vs CEX Liquidity Vault
        assertEquals(
            listOf(WalletLabelType.RETAIL, WalletLabelType.EXCHANGE_WALLET),
            WalletLabelType.entries
        )
        assertFalse(
            WalletLabelType.entries.any {
                it.displayName.contains("Bot", ignoreCase = true) ||
                    it.displayName.contains("AI", ignoreCase = true)
            }
        )

        // 2. CEX orderbooks and saved CEX vaults map to EXCHANGE_WALLET; on-chain addresses map to RETAIL
        assertEquals(
            WalletLabelType.EXCHANGE_WALLET,
            MintlayerRepository.classifyAddressHeuristically("Gate.io Spot Orderbook").labelType
        )
        assertEquals(
            WalletLabelType.RETAIL,
            MintlayerRepository.classifyAddressHeuristically("mtc1qselfcustodywallet00000000000000000001").labelType
        )
        assertEquals(
            WalletLabelType.RETAIL,
            MintlayerRepository.classifyAddressHeuristically("mordr1qnativedexorder00000000000000000000002").labelType
        )
    }

    @Test
    fun `mainnetParserAndDexScreenerFilterClassifyDexsBridgesFactuallyAndRejectLegacyErc20`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false
        )

        try {
            val sampleTransactionsJson = """
                [
                  {
                    "id": "tx_native_dex_order_1",
                    "timestamp": 1765000100,
                    "inputs": [{"utxo": {"destination": "mtc1qmakerdexwalletaddress000000000000001"}}],
                    "outputs": [
                      {
                        "type": "CreateOrder",
                        "conclude_destination": "mtc1qmakerdexwalletaddress000000000000001",
                        "give": {"type": "Coin", "amount": {"decimal": "25000"}},
                        "ask": {"type": "TokenV1", "token_id": "mmltk1gold", "amount": {"decimal": "1.25"}}
                      }
                    ]
                  },
                  {
                    "id": "tx_rioswap_htlc_1",
                    "timestamp": 1765000200,
                    "inputs": [{"utxo": {"destination": "mtc1qrioswapsender000000000000000000002"}}],
                    "outputs": [
                      {
                        "type": "Htlc",
                        "value": {"type": "Coin", "amount": {"decimal": "42000"}},
                        "htlc": {
                          "spend_key": "mtc1qrioswapclaim0000000000000000000003",
                          "refund_key": "mtc1qrioswapsender000000000000000000002"
                        }
                      }
                    ]
                  },
                  {
                    "id": "tx_evm_bridge_mint_1",
                    "timestamp": 1765000300,
                    "inputs": [{"utxo": {"destination": "mtc1qbridgecustodian0000000000000000004"}}],
                    "outputs": [
                      {
                        "type": "MintTokens",
                        "destination": "mtc1qbridgereceiver0000000000000000005",
                        "amount": {"decimal": "15000"}
                      }
                    ]
                  },
                  {
                    "id": "tx_zk_thunder_rollup_1",
                    "timestamp": 1765000400,
                    "inputs": [{"utxo": {"destination": "mshc1qzksequencer0000000000000000000006"}}],
                    "outputs": [
                      {
                        "type": "DataDeposit",
                        "data": "5a4b5f5448554e4445525f5354415445",
                        "value": {"type": "Coin", "amount": {"decimal": "8500"}}
                      }
                    ]
                  }
                ]
            """.trimIndent()

            val flows = repo.parseMainnetTransactionsToFlows(
                body = sampleTransactionsJson,
                existingTxHashes = emptySet(),
                spotPriceUsd = 0.042
            )
            assertEquals(4, flows.size)

            val nativeDexFlow = flows.first { it.txHash == "tx_native_dex_order_1" }
            assertEquals(DexAndBridgeVenue.NATIVE_DEX, nativeDexFlow.dexOrBridgeVenue)
            assertEquals(WalletLabelType.RETAIL, nativeDexFlow.destinationWalletLabel)

            val htlcFlow = flows.first { it.txHash == "tx_rioswap_htlc_1" }
            assertEquals(DexAndBridgeVenue.RIOSWAP_HTLC, htlcFlow.dexOrBridgeVenue)
            assertEquals(WalletLabelType.RETAIL, htlcFlow.destinationWalletLabel)

            val evmBridgeFlow = flows.first { it.txHash == "tx_evm_bridge_mint_1" }
            assertEquals(DexAndBridgeVenue.EVM_BRIDGE_DEX, evmBridgeFlow.dexOrBridgeVenue)

            val zkFlow = flows.first { it.txHash == "tx_zk_thunder_rollup_1" }
            assertEquals(DexAndBridgeVenue.ZK_THUNDER_BRIDGE, zkFlow.dexOrBridgeVenue)

            // Verify DexScreener EVM Pool parser strictly rejects legacy pre-Nov 2026 ERC-20 ML contract
            assertTrue(
                MintlayerNetwork.isLegacyDeprecatedErc20MlContract(
                    "0x059956483753947536204e89bfaD909E1a434Cc6"
                )
            )
            val dexScreenerPayload = """
                {
                  "pairs": [
                    {
                      "chainId": "ethereum",
                      "dexId": "uniswap",
                      "pairAddress": "0xlegacy_closed_pool",
                      "baseToken": {
                        "address": "0x059956483753947536204e89bfaD909E1a434Cc6",
                        "symbol": "ML",
                        "name": "Mintlayer"
                      },
                      "quoteToken": {
                        "address": "0xdac17f958d2ee523a2206206994597c13d831ec7",
                        "symbol": "USDT"
                      },
                      "priceUsd": "0.0415",
                      "liquidity": {"usd": 85000},
                      "volume": {"h24": 14000},
                      "txns": {"h24": {"buys": 22, "sells": 19}}
                    },
                    {
                      "chainId": "base",
                      "dexId": "aerodrome",
                      "pairAddress": "0xactive_bridged_ml_pool",
                      "baseToken": {
                        "address": "0x99887766554433221100ffeeddccbbaa99887766",
                        "symbol": "ML",
                        "name": "Mintlayer Bridged"
                      },
                      "quoteToken": {
                        "address": "0x833589fcd6edb6e08f4c7c32d4f71b54bda02913",
                        "symbol": "USDC"
                      },
                      "priceUsd": "0.0421",
                      "liquidity": {"usd": 64500},
                      "volume": {"h24": 28400},
                      "txns": {"h24": {"buys": 48, "sells": 35}}
                    }
                  ]
                }
            """.trimIndent()

            val (activePools, rejectedCount) = VenueDiscoveryEngine.parseDexScreenerBridgedPoolsJson(
                body = dexScreenerPayload,
                referenceSpotPriceUsd = 0.0420,
                nowMs = 1_765_000_500_000L
            )
            assertEquals("Legacy ERC-20 ML contract must be rejected", 1, rejectedCount)
            assertEquals("Active bridged EVM ML pool must be retained", 1, activePools.size)
            assertEquals("0xactive_bridged_ml_pool", activePools.single().pairAddress)
            assertEquals("ML/USDC", activePools.single().pairLabel)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

}
