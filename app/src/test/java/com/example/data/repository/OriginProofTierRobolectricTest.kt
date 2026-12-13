package com.example.data.repository

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.BridgedEvmDexPoolSnapshot
import com.example.data.model.ExchangeType
import com.example.data.model.NetworkType
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletLabelType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OriginProofTierRobolectricTest {

    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var repository: MintlayerRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        repository = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test
    fun reconcileBridgedEvmPoolFillsForRadar_assignsCrossChainBridgeTierOnSeedAndDeltaFills() = runBlocking {
        val pairAddr = "0x1234567890abcdef1234567890abcdef12345678"
        val initialPool = BridgedEvmDexPoolSnapshot(
            pairAddress = pairAddr,
            chainId = "4237",
            dexId = "zk_thunder_amm",
            displayName = "ZK Thunder ML/USDC",
            pairLabel = "ML / USDC",
            tokenAddress = "0x059956483753947536204e89bfaD909E1a434Cc6",
            priceUsd = 0.05,
            liquidityUsd = 25000.0,
            volume24hUsd = 2500.0,
            buys24h = 12,
            sells24h = 8
        )

        repository.reconcileBridgedEvmPoolFillsForRadar(
            pools = listOf(initialPool),
            nowMs = 1765000000L,
            seedInitialRadarFills = true
        )

        val seedFill = repository.radarLiveFills.value.firstOrNull {
            it.id == "evm_pool_seed_${pairAddr.lowercase()}"
        }
        assertNotNull("Expected initial seed fill in radarLiveFills", seedFill)
        assertEquals("CROSS_CHAIN_BRIDGE", seedFill?.originProofTier)

        val updatedPool = initialPool.copy(
            volume24hUsd = 4200.0,
            buys24h = 18,
            sells24h = 11
        )

        repository.reconcileBridgedEvmPoolFillsForRadar(
            pools = listOf(updatedPool),
            nowMs = 1765000600L,
            seedInitialRadarFills = false
        )

        val deltaFill = repository.radarLiveFills.value.firstOrNull {
            it.id.startsWith("evm_pool_fill_${pairAddr.lowercase()}_18_11_")
        }
        assertNotNull("Expected delta cross-chain fill in radarLiveFills", deltaFill)
        assertEquals("CROSS_CHAIN_BRIDGE", deltaFill?.originProofTier)
    }

    @Test
    fun aggregateMarketFeedTrade_preservesOriginProofTierAndLegacyEnumFallback() {
        assertEquals(ExchangeType.MINTLAYER_DEX, ExchangeType.fromString("MEXC"))
        val marketFeedTrade = Trade(
            id = "market_feed_fill_1",
            timestamp = 1765000900L,
            exchange = ExchangeType.DYNAMIC_LISTING,
            type = TradeType.BUY,
            price = 0.052,
            amount = 5000.0,
            totalUsd = 260.0,
            makerTakerWallet = "Listed Venue Book",
            walletLabel = WalletLabelType.EXCHANGE_WALLET,
            behaviorSubTag = "Market Feed Fill",
            txHash = "listed_spot_1",
            isWhale = false,
            network = NetworkType.MAINNET,
            dexOrBridgeVenue = null,
            venueId = "listed_spot",
            venueDisplayName = "Listed Venue",
            originProofTier = "AGGREGATE_MARKET_FEED"
        )

        assertEquals("AGGREGATE_MARKET_FEED", marketFeedTrade.originProofTier)
        assertTrue(marketFeedTrade.originProofTier != "ON_CHAIN_CONFIRMED")
    }

    @Test
    fun parseMainnetTransactionsJsonArrayToFlows_populatesConfirmedBlockHeightForConfirmedTx() {
        val txArray = org.json.JSONArray(
            """[
                {
                    "id": "tx_confirmed_block_1",
                    "block_height": 1489200,
                    "confirmations": 12,
                    "inputs": [
                        {
                            "utxo": {
                                "outpoint": { "tx_id": "parent_tx_1", "index": 0 },
                                "destination": "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq1",
                                "value": { "type": "Coin", "amount": { "atoms": "25000000000000" } }
                            }
                        }
                    ],
                    "outputs": [
                        {
                            "type": "Transfer",
                            "destination": "ml1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq2",
                            "value": { "type": "Coin", "amount": { "atoms": "20000000000000", "decimal": "200.0" } }
                        }
                    ]
                }
            ]"""
        )

        val flows = repository.parseMainnetTransactionsJsonArrayToFlows(
            txArray = txArray,
            existingTxHashes = emptySet(),
            spotPriceUsd = 0.05
        )

        assertTrue("Expected non-empty parsed flows for confirmed tx", flows.isNotEmpty())
        val flow = flows.first()
        assertEquals(1489200L, flow.confirmedBlockHeight)
        assertEquals("ON_CHAIN_CONFIRMED", flow.originProofTier)
    }

    @Test
    fun parseMainnetTransactionsJsonArrayToFlows_marksMempoolTxAsUnconfirmedWithNullHeight() {
        val txArray = org.json.JSONArray(
            """[
                {
                    "id": "tx_mempool_pending_1",
                    "status": "mempool",
                    "block_height": 1489200,
                    "inputs": [
                        {
                            "utxo": {
                                "outpoint": { "tx_id": "parent_tx_2", "index": 0 },
                                "destination": "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq3",
                                "value": { "type": "Coin", "amount": { "atoms": "25000000000000" } }
                            }
                        }
                    ],
                    "outputs": [
                        {
                            "type": "Transfer",
                            "destination": "ml1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq4",
                            "value": { "type": "Coin", "amount": { "atoms": "20000000000000", "decimal": "200.0" } }
                        }
                    ]
                }
            ]"""
        )

        val flows = repository.parseMainnetTransactionsJsonArrayToFlows(
            txArray = txArray,
            existingTxHashes = emptySet(),
            spotPriceUsd = 0.05
        )

        assertTrue("Expected non-empty parsed flows for mempool tx", flows.isNotEmpty())
        val flow = flows.first()
        assertEquals("MEMPOOL_UNCONFIRMED", flow.originProofTier)
        assertEquals(null, flow.confirmedBlockHeight)
    }
}
