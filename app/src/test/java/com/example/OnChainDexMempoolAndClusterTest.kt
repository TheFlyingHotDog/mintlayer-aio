package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.ExchangeType
import com.example.data.model.MarketOverview
import com.example.data.model.NetworkType
import com.example.data.model.ProtocolStackLayer
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.VenueDiscoveryEngine
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.ChartTimeframe
import com.example.ui.components.buildTradingViewCandles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnChainDexMempoolAndClusterTest {

    @Test
    fun `sseParserHandlesTxSeenBlockReorgAndLagPayloads`() {
        val client = MintlayerApiV2Client()
        val txSeen = client.parseSseEventPayload(
            eventName = "tx_seen",
            dataLine = """{"type":"tx_seen","content":{"tx_id":"aabbcc112233","origin":"local"}}""",
            receivedAtMs = 1_700_000_000_000L
        )
        assertTrue(txSeen is MintlayerApiV2Client.MintlayerStreamEvent.TxSeen)
        val castTx = txSeen as MintlayerApiV2Client.MintlayerStreamEvent.TxSeen
        assertEquals("aabbcc112233", castTx.txId)
        assertEquals("local", castTx.origin)

        val blockEv = client.parseSseEventPayload(
            eventName = "block",
            dataLine = """{"type":"block","content":{"block_id":"0000abcd","block_height":312450}}"""
        )
        assertTrue(blockEv is MintlayerApiV2Client.MintlayerStreamEvent.BlockIndexed)
        val castBlk = blockEv as MintlayerApiV2Client.MintlayerStreamEvent.BlockIndexed
        assertEquals("0000abcd", castBlk.blockId)
        assertEquals(312450L, castBlk.blockHeight)

        val lagEv = client.parseSseEventPayload(
            eventName = "lag",
            dataLine = """{"type":"lag","content":{"skipped":14}}"""
        )
        assertTrue(lagEv is MintlayerApiV2Client.MintlayerStreamEvent.Lag)
        assertEquals(14, (lagEv as MintlayerApiV2Client.MintlayerStreamEvent.Lag).skipped)

        val reorgEv = client.parseSseEventPayload(
            eventName = "reorg",
            dataLine = """{"type":"reorg","content":{"block_id":"0000reorg"}}"""
        )
        assertTrue(reorgEv is MintlayerApiV2Client.MintlayerStreamEvent.Reorg)
    }

    @Test
    fun `mempoolEventRegistersPendingTxAndPromotesWhenConfirmed`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val jsonType = "application/json; charset=utf-8".toMediaType()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("{}".toResponseBody(jsonType))
                    .build()
            })
            .build()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            discoveredVenueDao = db.discoveredVenueDao(),
            seenDexOrderDao = db.seenDexOrderDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = mockHttp
        )

        try {
            repo.handleMempoolStreamEvent(
                MintlayerApiV2Client.MintlayerStreamEvent.TxSeen(
                    txId = "deadbeef001122334455",
                    origin = "remote",
                    receivedAtMs = 1_796_200_000_000L
                )
            )
            assertEquals(1, repo.pendingMempoolTxs.value.size)
            assertEquals("MEMPOOL_UNCONFIRMED", repo.pendingMempoolTxs.value.first().originProofTier)
            assertEquals(1, repo.marketOverview.value.pendingMempoolTxCount)

            repo.promoteConfirmedMempoolTransactions(listOf("deadbeef001122334455"))
            assertEquals(0, repo.pendingMempoolTxs.value.size)
            assertEquals(0, repo.marketOverview.value.pendingMempoolTxCount)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun `venueDiscoveryMakesZeroCexHttpCallsAndVerifiesNativeMintlayerDex`() = runBlocking {
        val jsonType = "application/json; charset=utf-8".toMediaType()
        val requestedHosts = mutableListOf<String>()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                requestedHosts.add(chain.request().url.host)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"pairs":[]}""".toResponseBody(jsonType))
                    .build()
            })
            .build()

        val sampleOrder = AtomicSwapOrder(
            id = "api_order_mordr1test",
            orderIdBech32 = "mordr14fcz8nnflc33dv2yzm5ytymu24yynnd4gyw3vgf0v9tp2ay9ga6qztejud",
            direction = "GOLD → ML",
            mlAmount = 80_000.0,
            btcAmount = 0.0,
            impliedMlUsdPrice = 0.005,
            cexSpreadBps = 0,
            fillPercent = 0,
            htlcState = "OPEN ON-CHAIN ORDER",
            makerWallet = "mtc1qxc5qudf8t635z8dfdunh563j4qmm2jqhy8c098y",
            btcHtlcScriptAddress = "",
            timelockBlocksRemaining = 0,
            guardrailLine = "test",
            timestamp = 1_796_200_000_000L,
            giveAssetSymbol = "GOLD",
            askAssetSymbol = "ML",
            counterTokenSymbol = "GOLD",
            lockedMlAmount = 80_000.0
        )

        val scanResult = VenueDiscoveryEngine.scanAllSources(
            httpClient = mockHttp,
            liveDexOrders = listOf(sampleOrder),
            referenceSpotPriceUsd = 0.005,
            existingByVenueId = emptyMap()
        )

        assertFalse(requestedHosts.any { it.contains("coinmarketcap") || it.contains("coingecko") || it.contains("mexc") || it.contains("gateio") || it.contains("bybit") || it.contains("binance") })
        assertTrue(scanResult.verifiedVenues.any { it.venueId == "mintlayer_dex" })
    }

    @Test
    fun `marketOverviewComputesStakedSupplyRatioAccurately`() {
        val overview = MarketOverview(
            circulatingSupplyMl = 400_000_000.0,
            stakedSupplyMl = 100_000_000.0,
            dexLockedSupplyMl = 120_000.0
        )
        assertEquals(25.0, overview.stakedSupplyRatioPercent, 0.001)
        assertEquals(300_000_000.0, overview.unstakedFloatSupplyMl, 0.001)
    }

    @Test
    fun `tradeCarriesOrderIdBech32ForNativeDexMatching`() {
        val nativeDexFill = Trade(
            id = "mldex_1",
            timestamp = 1_796_200_000_000L,
            exchange = ExchangeType.MINTLAYER_DEX,
            type = TradeType.BUY,
            price = 0.005,
            amount = 1_000.0,
            totalUsd = 5.0,
            makerTakerWallet = "mtc1qxc5qudf8t635z8dfdunh563j4qmm2jqhy8c098y",
            txHash = "abcd1234",
            network = NetworkType.MAINNET,
            dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
            orderIdBech32 = "mordr14fcz8nnflc33dv2yzm5ytymu24yynnd4gyw3vgf0v9tp2ay9ga6qztejud"
        )
        assertNotNull(nativeDexFill.orderIdBech32)
        assertTrue(nativeDexFill.orderIdBech32!!.startsWith("mordr1"))
    }

    @Test
    fun `onChainChartCandlesUseSettledDexAndHtlcVolumeBarsOnly`() {
        val nowMs = 1_796_200_000_000L
        val tf = ChartTimeframe.M15
        val latestBucket = tf.bucketStartMillis(nowMs)
        val prevBucket = latestBucket - tf.stepMillis

        val settledFills = listOf(
            Trade(
                id = "dex_fill_1",
                timestamp = latestBucket + 10_000L,
                exchange = ExchangeType.MINTLAYER_DEX,
                type = TradeType.BUY,
                price = 0.0026,
                amount = 12_500.0,
                totalUsd = 32.5,
                makerTakerWallet = "mtc1qxc5qudf8t635z8dfdunh563j4qmm2jqhy8c098y",
                txHash = "mordr1fill1",
                network = NetworkType.MAINNET,
                dexOrBridgeVenue = DexAndBridgeVenue.NATIVE_DEX,
                orderIdBech32 = "mordr14fcz8nnflc33dv2yzm5ytymu24yynnd4gyw3vgf0v9tp2ay9ga6qztejud"
            ),
            Trade(
                id = "htlc_fill_1",
                timestamp = prevBucket + 5_000L,
                exchange = ExchangeType.MINTLAYER_DEX,
                type = TradeType.SELL,
                price = 0.0025,
                amount = 7_500.0,
                totalUsd = 18.75,
                makerTakerWallet = "mtc1qxc5qudf8t635z8dfdunh563j4qmm2jqhy8c098y",
                txHash = "htlcfill1",
                network = NetworkType.MAINNET,
                dexOrBridgeVenue = DexAndBridgeVenue.RIOSWAP_HTLC
            )
        )

        val candles = buildTradingViewCandles(
            basePrice = 0.0026,
            sparkline = listOf(0.0024, 0.0025, 0.0026),
            timeframe = tf,
            exchange = ExchangeType.MINTLAYER_DEX,
            volume24hUsd = 0.0,
            nowMillis = nowMs,
            onChainTrades = settledFills
        )

        val latestBar = candles.first { it.timestamp == latestBucket }
        val prevBar = candles.first { it.timestamp == prevBucket }
        val quietBar = candles.first { it.timestamp == prevBucket - tf.stepMillis }
        assertEquals(12_500.0, latestBar.volumeMl, 0.01)
        assertEquals(7_500.0, prevBar.volumeMl, 0.01)
        assertEquals("Quiet on-chain buckets must have 0.0 volume (zero synthetic CEX fill)", 0.0, quietBar.volumeMl, 0.001)
    }

    @Test
    fun `postMigrationSupplyDeltaAndKyaCopernicusProtocolHooksWork`() = runBlocking {
        val overview = MarketOverview(
            circulatingSupplyMl = 399_995_490.0,
            premintedSupplyMl = 400_000_000.0,
            burnedSupplyMl = 4_510.0,
            stakedSupplyMl = 120_000_000.0
        )
        assertEquals(-4_510.0, overview.postMigrationSupplyDeltaMl, 0.01)
        assertTrue(overview.postMigrationSupplyDeltaPercent < 0.0)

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
            val kyaTxBody = """
                [
                  {
                    "id": "kya_tx_001",
                    "timestamp": 1796200000,
                    "inputs": [{"utxo": {"destination": "mtc1qxc5qudf8t635z8dfdunh563j4qmm2jqhy8c098y"}}],
                    "outputs": [
                      {"type": "Transfer", "destination": "mtc1q8d3x9p4m2z7v5k8r6t9w3y2u4j6h8g0f2d4s6a", "value": {"type": "Coin", "amount": {"atoms": "500000000000000", "decimal": "5000"}}},
                      {"type": "DataDeposit", "data": "kya:agent_cred:copernicus-v1"}
                    ]
                  }
                ]
            """.trimIndent()
            val flows = repo.parseMainnetTransactionsToFlows(
                body = kyaTxBody,
                existingTxHashes = emptySet(),
                spotPriceUsd = 0.0026
            )
            assertEquals(1, flows.size)
            assertEquals(DexAndBridgeVenue.KYA_AGENT_SETTLEMENT, flows.first().dexOrBridgeVenue)
            assertEquals(ProtocolStackLayer.KYA_AI_AGENT_STACK, flows.first().protocolLayer)
            assertEquals("kya:agent_cred:copernicus-v1", flows.first().kyaAgentCredentialId)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }
}
