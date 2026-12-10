package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.BtcMlAtomicSwapRadarCard
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.screens.GuideScreen
import com.example.ui.theme.MyApplicationTheme
import java.util.concurrent.ConcurrentHashMap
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnChainOrderBookAndHtlcAccuracyRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val goldTokenId = "mmltk1l7h5rvapzs69wtp46d7zrltdtuas76eqdv7un5jpvlt5pywpagpqellc9n"
    private val ohforfTokenId = "mmltk18e0xfgmw3sn4s8vqu0ypjsnlv2fhnm6ye4zcazwqpr9dujrrdf6qjyhh0e"
    private val fkuTokenId = "mmltk1rch870scvx0pa9ymkftj28jusqx2r8llxnfl20y06e6exalxuhkqv2arc2"

    private fun buildMockClient(routes: Map<String, Pair<Int, String>>): OkHttpClient {
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        return OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val fullPathWithQuery = req.url.encodedPath + (req.url.encodedQuery?.let { "?$it" } ?: "")
                    val hit = routes[fullPathWithQuery] ?: routes[req.url.encodedPath]
                    val (code, body) = hit ?: (404 to """{"error":"Not found"}""")
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code == 200) "OK" else "Not Found")
                        .body(body.toResponseBody(jsonMediaType))
                        .build()
                }
            )
            .build()
    }

    private fun seedTokenMetadataRoutes(routes: MutableMap<String, Pair<Int, String>>) {
        routes["/api/v2/token/$goldTokenId"] = 200 to """
            {
              "token_id": "$goldTokenId",
              "token_ticker": {"string": "GOLD"},
              "number_of_decimals": 18,
              "is_locked": true
            }
        """.trimIndent()
        routes["/api/v2/token/$ohforfTokenId"] = 200 to """
            {
              "token_id": "$ohforfTokenId",
              "token_ticker": {"string": "OHFORF"},
              "number_of_decimals": 6,
              "is_locked": false
            }
        """.trimIndent()
        routes["/api/v2/token/$fkuTokenId"] = 200 to """
            {
              "token_id": "$fkuTokenId",
              "token_ticker": {"string": "FKU"},
              "number_of_decimals": 11,
              "is_locked": false
            }
        """.trimIndent()
    }

    private fun liveFiveMainnetOrdersJson(): String {
        val makerA = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 3).toByte() })
        val makerB = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 7).toByte() })
        // Deliberately omit "decimal" on order #1's 18-decimal GOLD give_balance to prove raw 10^18 atom fallback never divides by 10^11!
        return """
            [
              {
                "order_id": "mordr14fcz8nsamplegoldorder1",
                "conclude_destination": "$makerA",
                "ask_currency": {"type": "Coin"},
                "ask_balance": {"atoms": "8000000000000000", "decimal": "80000"},
                "give_currency": {"type": "Token", "token_id": "$goldTokenId"},
                "give_balance": {"atoms": "39999999000000000000000000"},
                "initially_asked": {"atoms": "8000000000000000", "decimal": "80000"},
                "initially_given": {"atoms": "39999999000000000000000000"}
              },
              {
                "order_id": "mordr1qd5j9qsamplegoldorder2",
                "conclude_destination": "$makerA",
                "ask_currency": {"type": "Coin"},
                "ask_balance": {"atoms": "4000000000000000", "decimal": "40000"},
                "give_currency": {"type": "Token", "token_id": "$goldTokenId"},
                "give_balance": {"atoms": "20000000000000000000000000", "decimal": "20000000"},
                "initially_asked": {"atoms": "4000000000000000", "decimal": "40000"},
                "initially_given": {"atoms": "20000000000000000000000000", "decimal": "20000000"}
              },
              {
                "order_id": "mordr1kd4r2hsamplebuygold3",
                "conclude_destination": "$makerB",
                "ask_currency": {"type": "Token", "token_id": "$goldTokenId"},
                "ask_balance": {"atoms": "2500000000000000000000", "decimal": "2500"},
                "give_currency": {"type": "Coin"},
                "give_balance": {"atoms": "500000000000", "decimal": "5"},
                "initially_asked": {"atoms": "2500000000000000000000", "decimal": "2500"},
                "initially_given": {"atoms": "500000000000", "decimal": "5"}
              },
              {
                "order_id": "mordr1u8kjudsampleohforf4",
                "conclude_destination": "$makerB",
                "ask_currency": {"type": "Coin"},
                "ask_balance": {"atoms": "98250000000000", "decimal": "982.5"},
                "give_currency": {"type": "Token", "token_id": "$ohforfTokenId"},
                "give_balance": {"atoms": "9825000000", "decimal": "9825"},
                "initially_asked": {"atoms": "100000000000000", "decimal": "1000"},
                "initially_given": {"atoms": "10000000000", "decimal": "10000"}
              },
              {
                "order_id": "mordr1rkj85esamplefku5",
                "conclude_destination": "$makerA",
                "ask_currency": {"type": "Token", "token_id": "$fkuTokenId"},
                "ask_balance": {"atoms": "100000000000", "decimal": "1"},
                "give_currency": {"type": "Coin"},
                "give_balance": {"atoms": "100000000000", "decimal": "1"},
                "initially_asked": {"atoms": "100000000000", "decimal": "1"},
                "initially_given": {"atoms": "100000000000", "decimal": "1"}
              }
            ]
        """.trimIndent()
    }

    @Test
    fun `fetchLiveAtomicSwapOrders scales 18-decimal GOLD and 6-decimal OHFORF accurately with exact Locked ML vs Asked ML`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        seedTokenMetadataRoutes(routes)
        routes["/api/v2/order"] = 200 to liveFiveMainnetOrdersJson()
        routes["/api/v2/transaction"] = 200 to "[]"

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockClient(routes)
        )

        try {
            repo.fetchLiveAtomicSwapOrders()
            val orders = repo.liveAtomicSwapOrders.value
            assertEquals(5, orders.size)

            // 1. Verify 18-decimal GOLD order #1 parsed as 39,999,999.0 GOLD (never ~400 trillion BTC!)
            val goldSell1 = orders.first { it.orderIdBech32 == "mordr14fcz8nsamplegoldorder1" }
            assertEquals("GOLD", goldSell1.giveAssetSymbol)
            assertEquals("ML", goldSell1.askAssetSymbol)
            assertEquals(18, goldSell1.counterTokenDecimals)
            assertEquals(39_999_999.0, goldSell1.giveAmount, 0.001)
            assertEquals(80_000.0, goldSell1.askAmount, 0.001)
            assertEquals(0.0, goldSell1.lockedMlAmount, 0.0001)
            assertEquals(80_000.0, goldSell1.askedMlAmount, 0.001)
            assertEquals(0.0, goldSell1.btcAmount, 0.0001)
            assertFalse(goldSell1.isRealHtlcContract)

            // 2. Verify 6-decimal OHFORF partial fill (9,825 remaining out of 10,000 initially given -> 1.75% filled)
            val ohforfOrder = orders.first { it.orderIdBech32 == "mordr1u8kjudsampleohforf4" }
            assertEquals("OHFORF", ohforfOrder.giveAssetSymbol)
            assertEquals(6, ohforfOrder.counterTokenDecimals)
            assertEquals(9_825.0, ohforfOrder.giveAmount, 0.001)
            assertEquals(10_000.0, ohforfOrder.initiallyGivenAmount, 0.001)
            assertEquals(1.75, ohforfOrder.fillProgressPercent, 0.01)

            // 3. Verify aggregate Locked ML == 6.0 ML and Asked ML == 120,982.5 ML and BTC == 0.0
            val totalLockedMl = orders.sumOf { it.lockedMlAmount }
            val totalAskedMl = orders.sumOf { it.askedMlAmount }
            val totalBtc = orders.sumOf { it.btcAmount }
            assertEquals(6.0, totalLockedMl, 0.0001)
            assertEquals(120_982.5, totalAskedMl, 0.001)
            assertEquals(0.0, totalBtc, 0.0001)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
        Unit
    }

    @Test
    fun `radar UI renders Locked ML, Asked ML, exact Token tickers, Dual-Section DEX + 0 Real HTLCs, and zero false BTC HTLC text`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        seedTokenMetadataRoutes(routes)
        routes["/api/v2/order"] = 200 to liveFiveMainnetOrdersJson()
        routes["/api/v2/transaction"] = 200 to "[]"

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockClient(routes)
        )

        var parsedOrders: List<AtomicSwapOrder> = emptyList()
        try {
            repo.fetchLiveAtomicSwapOrders()
            parsedOrders = repo.liveAtomicSwapOrders.value
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    BtcMlAtomicSwapRadarCard(
                        orders = parsedOrders,
                        spotPriceUsd = 0.04,
                        onInspectWallet = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Verify Top KPI Boxes show LOCKED ML (6.00 ML), ASKED ML (120,982.5 ML), and MLS-01 TOKENS (GOLD • OHFORF • FKU)
        composeTestRule.onNodeWithTag("kpi_locked_ml_box").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("kpi_asked_ml_box").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("kpi_mls01_tokens_box").performScrollTo().assertIsDisplayed()

        assertTrue(
            composeTestRule.onAllNodesWithText("6.00 ML", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("120,982.5 ML", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("GOLD \u2022 OHFORF \u2022 FKU", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // 2. Verify zero false "LOCKED BTC HTLC" mislabeling exists anywhere
        assertTrue(
            "False LOCKED BTC HTLC label must never appear",
            composeTestRule.onAllNodesWithText("LOCKED BTC HTLC", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // 3. Verify Section A (DEX Orders) and Section B (0 Active Mainnet HTLC UTXO Contracts) both render
        composeTestRule.onNodeWithTag("dex_orders_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("real_htlc_contracts_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("real_htlc_zero_state_card").performScrollTo().assertIsDisplayed()

        // 4. Verify interactive filter chip switching works cleanly
        composeTestRule.onNodeWithTag("atomic_swap_filter_ML_TO_TOKEN").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("GIVE 5 ML \u2192 ASK 2,500 GOLD", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        composeTestRule.onNodeWithTag("atomic_swap_filter_REAL_HTLC").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("real_htlc_zero_state_card").performScrollTo().assertIsDisplayed()
        Unit
    }

    @Test
    fun `genuine Htlc UTXO output in transaction endpoint is parsed as real HTLC contract and rendered in Section B`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val spendAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 15).toByte() })
        val refundAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 25).toByte() })
        val secretHashHex = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
        val sampleTxId = "4b9c1a2e3f4d5e6a7b8c9d0e1f2a3b4c5d6e7f8a9b0c1d2e3f4a5b6c7d8e9f01"

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        routes["/api/v2/order"] = 200 to "[]"
        routes["/api/v2/transaction"] = 200 to """
            [
              {
                "id": "$sampleTxId",
                "timestamp": 1731540000,
                "inputs": [],
                "outputs": [
                  {
                    "type": "Htlc",
                    "value": {
                      "type": "Coin",
                      "amount": {"atoms": "25000000000000", "decimal": "250"}
                    },
                    "htlc": {
                      "secret_hash": {"hex": "$secretHashHex"},
                      "spend_key": "$spendAddr",
                      "refund_key": "$refundAddr",
                      "refund_timelock": {
                        "type": "ForBlockCount",
                        "content": {"count": 144}
                      }
                    }
                  }
                ]
              }
            ]
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockClient(routes)
        )

        var orders: List<AtomicSwapOrder> = emptyList()
        try {
            repo.fetchLiveAtomicSwapOrders()
            orders = repo.liveAtomicSwapOrders.value
            assertEquals(1, orders.size)
            val htlc = orders.first()
            assertTrue(htlc.isRealHtlcContract)
            assertEquals(250.0, htlc.lockedMlAmount, 0.001)
            assertEquals(secretHashHex, htlc.htlcSecretHash)
            assertEquals(spendAddr, htlc.htlcSpendDestination)
            assertEquals(refundAddr, htlc.htlcRefundDestination)
            assertEquals(144, htlc.timelockBlocksRemaining)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    BtcMlAtomicSwapRadarCard(
                        orders = orders,
                        spotPriceUsd = 0.04,
                        onInspectWallet = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("real_htlc_contracts_section").performScrollTo().assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("ESCROWED: 250 ML", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("144 blocks relative timelock", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        Unit
    }

    @Test
    fun `startupBaselinePersistsToRoomPreventsDuplicateDexReplayOnRestartAndEmitsRealFillDeltaWithNestedBlockTimestamps`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val usdtTokenId = "mmltk1usdt0000000000000000000000000000000000"
        val makerAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 9).toByte() })
        val spendAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 17).toByte() })
        val refundAddr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 27).toByte() })
        val restingOrderId = "mordr1qqp9x7w8v6z5y4t3r2e1w0q9p8m7n6b5v4c3x2"
        val nestedEpochSec = 1731540000L
        val expectedNestedMs = nestedEpochSec * 1000L

        val restingOrderJson = """
            [
              {
                "order_id": "$restingOrderId",
                "conclude_destination": "$makerAddr",
                "give_currency": {"type": "Coin"},
                "give_balance": {"atoms": "3000000000000000", "decimal": "30000"},
                "initially_given": {"type": "Coin", "amount": {"atoms": "3000000000000000", "decimal": "30000"}},
                "ask_currency": {"type": "Token", "token_id": "$usdtTokenId"},
                "ask_balance": {"atoms": "1260000000", "decimal": "1260"},
                "initially_asked": {"type": "Token", "token_id": "$usdtTokenId", "amount": {"atoms": "1260000000", "decimal": "1260"}},
                "nonce": 1
              }
            ]
        """.trimIndent()

        val partialFillOrderJson = """
            [
              {
                "order_id": "$restingOrderId",
                "conclude_destination": "$makerAddr",
                "give_currency": {"type": "Coin"},
                "give_balance": {"atoms": "1800000000000000", "decimal": "18000"},
                "initially_given": {"type": "Coin", "amount": {"atoms": "3000000000000000", "decimal": "30000"}},
                "ask_currency": {"type": "Token", "token_id": "$usdtTokenId"},
                "ask_balance": {"atoms": "756000000", "decimal": "756"},
                "initially_asked": {"type": "Token", "token_id": "$usdtTokenId", "amount": {"atoms": "1260000000", "decimal": "1260"}},
                "nonce": 2
              }
            ]
        """.trimIndent()

        val nestedTimestampTransactionsJson = """
            [
              {
                "id": "aa11bb22cc33dd44ee55ff667788990011223344556677889900aabbccddeeff",
                "timestamp": {"timestamp": $nestedEpochSec},
                "inputs": [],
                "outputs": [
                  {
                    "type": "Htlc",
                    "value": {
                      "type": "Coin",
                      "amount": {"atoms": "12500000000000", "decimal": "125"}
                    },
                    "htlc": {
                      "secret_hash": {"hex": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"},
                      "spend_key": "$spendAddr",
                      "refund_key": "$refundAddr",
                      "refund_timelock": {"type": "ForBlockCount", "content": {"count": 72}}
                    }
                  }
                ]
              }
            ]
        """.trimIndent()

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        routes["/api/v2/token/$usdtTokenId"] = 200 to """
            {
              "token_id": "$usdtTokenId",
              "token_ticker": {"string": "USDT"},
              "number_of_decimals": 6,
              "is_locked": true
            }
        """.trimIndent()
        routes["/api/v2/order?offset=0&items=50"] = 200 to restingOrderJson
        routes["/api/v2/order"] = 200 to restingOrderJson
        routes["/api/v2/transaction?offset=0&items=20"] = 200 to nestedTimestampTransactionsJson
        routes["/api/v2/transaction"] = 200 to nestedTimestampTransactionsJson

        val mockClient = buildMockClient(routes)

        try {
            // --- LAUNCH 1: Cold install seeds resting DEX baseline in Room without fake Radar trades ---
            val repo1 = MintlayerRepository(
                trackedWalletDao = db.trackedWalletDao(),
                discoveredVenueDao = db.discoveredVenueDao(),
                seenDexOrderDao = db.seenDexOrderDao(),
                scope = scope,
                autoStartSimulation = false,
                httpClientOverride = mockClient
            )
            var launch1OrderTimestampMs = 0L
            try {
                repo1.fetchLiveAtomicSwapOrders()
                repo1.scanForNewVenueListings(forceScan = true)

                val resting = repo1.liveAtomicSwapOrders.value.first { !it.isRealHtlcContract }
                val htlc = repo1.liveAtomicSwapOrders.value.first { it.isRealHtlcContract }
                launch1OrderTimestampMs = resting.timestamp

                // Nested API v2 {"timestamp": {"timestamp": 1731540000}} must resolve to exact historical epoch ms
                assertEquals(expectedNestedMs, htlc.timestamp)

                // Resting order is tracked in swaps & Room, NOT emitted as a fake "Just now" MINTLAYER_DEX Radar trade
                assertTrue(
                    "Cold startup must emit 0 fake MINTLAYER_DEX trades for static resting orders",
                    repo1.allTrades.value.none { it.exchange == com.example.data.model.ExchangeType.MINTLAYER_DEX }
                )
                val persistedAfterLaunch1 = db.seenDexOrderDao().getAllSnapshot()
                assertTrue(persistedAfterLaunch1.any { it.orderKey == "api_order_$restingOrderId" && it.giveAmount == 30_000.0 })
            } finally {
                repo1.close()
            }

            // Advance wall clock slightly before Launch 2 to prove resting order timestamp is preserved from Room
            Thread.sleep(25L)

            // --- LAUNCH 2: Simulated app restart against SAME Room DB with unchanged /order payload ---
            val repo2 = MintlayerRepository(
                trackedWalletDao = db.trackedWalletDao(),
                discoveredVenueDao = db.discoveredVenueDao(),
                seenDexOrderDao = db.seenDexOrderDao(),
                scope = scope,
                autoStartSimulation = false,
                httpClientOverride = mockClient
            )
            try {
                repo2.fetchLiveAtomicSwapOrders()
                repo2.scanForNewVenueListings(forceScan = true)

                val restingOnRestart = repo2.liveAtomicSwapOrders.value.first { !it.isRealHtlcContract }
                assertEquals(
                    "Unchanged resting DEX order must preserve persisted Room timestamp across restarts",
                    launch1OrderTimestampMs,
                    restingOnRestart.timestamp
                )
                assertTrue(
                    "Restart with unchanged DEX orders must emit 0 MINTLAYER_DEX trades",
                    repo2.allTrades.value.none { it.exchange == com.example.data.model.ExchangeType.MINTLAYER_DEX }
                )

                // --- LIVE PARTIAL FILL: give_balance drops 30,000 -> 18,000 ML (12,000 ML filled @ $0.042 = $504) ---
                routes["/api/v2/order?offset=0&items=50"] = 200 to partialFillOrderJson
                routes["/api/v2/order"] = 200 to partialFillOrderJson

                repo2.fetchLiveAtomicSwapOrders()

                val dexTrades = repo2.allTrades.value.filter { it.exchange == com.example.data.model.ExchangeType.MINTLAYER_DEX }
                assertEquals("Real partial fill delta must emit 1 MINTLAYER_DEX trade", 1, dexTrades.size)
                val fillTrade = dexTrades.first()
                assertEquals(com.example.data.model.TradeType.SELL, fillTrade.type)
                assertEquals(12_000.0, fillTrade.amount, 0.001)
                assertEquals(0.042, fillTrade.price, 0.0001)
                assertEquals(504.0, fillTrade.totalUsd, 0.01)

                val persistedAfterFill = db.seenDexOrderDao().getAllSnapshot()
                assertTrue(persistedAfterFill.any { it.orderKey == "api_order_$restingOrderId" && it.giveAmount == 18_000.0 })
            } finally {
                repo2.close()
            }

            // --- LAUNCH 3: Simulated app restart AFTER the partial fill must NOT replay the 12,000 ML fill ---
            val repo3 = MintlayerRepository(
                trackedWalletDao = db.trackedWalletDao(),
                discoveredVenueDao = db.discoveredVenueDao(),
                seenDexOrderDao = db.seenDexOrderDao(),
                scope = scope,
                autoStartSimulation = false,
                httpClientOverride = mockClient
            )
            try {
                repo3.fetchLiveAtomicSwapOrders()
                repo3.scanForNewVenueListings(forceScan = true)
                assertTrue(
                    "Restart after partial fill must NOT replay already-seen 18,000 ML balance as another fill",
                    repo3.allTrades.value.none { it.exchange == com.example.data.model.ExchangeType.MINTLAYER_DEX }
                )
            } finally {
                repo3.close()
            }
        } finally {
            scope.cancel()
            db.close()
        }
        Unit
    }

    @Test
    fun `userGuideDocumentsRealDexFillTrackingRestartPersistenceCompact32dpBarAndRefreshesStaleLabelsOn320dpPhone`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                DropdownOverlayHost {
                    Box(modifier = Modifier.width(320.dp).height(980.dp)) {
                        GuideScreen()
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. User Guide is written in plain language for end users with zero dp/sp/fps, database table, or stale CEX jargon
        composeTestRule.onNodeWithTag("guide_glossary_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("guide_card_guide_wallet_setup").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Theme Studio", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("32dp", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("seen_dex_orders", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // 2. Search "mordr1" inline -> verifies native on-chain limit order guide card
        composeTestRule.onNodeWithTag("guide_search_input").assertIsDisplayed().performTextReplacement("mordr1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("guide_card_guide_trade_orders").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("On-Chain Limit Orders (mordr1)", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // 3. Search "Cross-Chain" -> verifies BTC ↔ ML swaps card with zero stale "LOCKED BTC HTLC" copy
        composeTestRule.onNodeWithTag("guide_search_input").performTextReplacement("Cross-Chain")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("guide_card_guide_trade_swaps").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("LOCKED BTC HTLC", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("Settings Gear", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }
}
