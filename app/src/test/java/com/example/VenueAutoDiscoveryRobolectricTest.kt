package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.DiscoveredVenueEntity
import com.example.data.model.AlertTransactionType
import com.example.data.model.DiscoveredVenueKind
import com.example.data.model.ExchangeType
import com.example.data.model.NetworkType
import com.example.data.model.NotificationPreferences
import com.example.data.model.OrderBookPriceLevel
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.VenueOrderBookDepthSnapshot
import com.example.data.model.WalletLabelType
import com.example.data.repository.MintlayerRepository
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.screens.MainScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import android.os.Looper
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1000dp")
class VenueAutoDiscoveryRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `autoScanVerifiesGlobalCexMintlayerDexAndCrossChainDexBlocksSpoofsPersistsToRoomAndEmitsOneTimeAlerts`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val nowMs = System.currentTimeMillis()

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val bodyJson = when {
                    // 1. CoinGecko global tickers: Core Gate.io + Verified Bybit + Spoofed anomalous outlier
                    url.contains("api.coingecko.com/api/v3/coins/mintlayer/tickers") -> """
                        {
                          "name": "Mintlayer",
                          "tickers": [
                            {
                              "base": "ML",
                              "target": "USDT",
                              "market": { "name": "Gate.io", "identifier": "gate" },
                              "last": 0.0420,
                              "converted_last": { "usd": 0.0420 },
                              "converted_volume": { "usd": 380000.0 },
                              "bid_ask_spread_percentage": 0.14,
                              "trust_score": "green",
                              "is_anomaly": false,
                              "is_stale": false,
                              "trade_url": "https://www.gate.io/trade/ML_USDT"
                            },
                            {
                              "base": "ML",
                              "target": "USDT",
                              "market": { "name": "Bybit", "identifier": "bybit_spot" },
                              "last": 0.0422,
                              "converted_last": { "usd": 0.0422 },
                              "converted_volume": { "usd": 64500.0 },
                              "bid_ask_spread_percentage": 0.16,
                              "trust_score": "green",
                              "is_anomaly": false,
                              "is_stale": false,
                              "trade_url": "https://www.bybit.com/en/trade/spot/ML/USDT"
                            },
                            {
                              "base": "ML",
                              "target": "USDT",
                              "market": { "name": "FakeOutlierEx", "identifier": "fake_outlier" },
                              "last": 8.9500,
                              "converted_last": { "usd": 8.9500 },
                              "converted_volume": { "usd": 99000.0 },
                              "trust_score": "red",
                              "is_anomaly": true,
                              "is_stale": false
                            }
                          ]
                        }
                    """.trimIndent()

                    // 2. DexScreener cross-chain pools: Verified Uniswap pool + Imposter ML token + Dust pool
                    url.contains("api.dexscreener.com/latest/dex/search") -> """
                        {
                          "pairs": [
                            {
                              "chainId": "ethereum",
                              "dexId": "uniswap",
                              "url": "https://dexscreener.com/ethereum/0xmlpool",
                              "baseToken": { "symbol": "ML", "name": "Mintlayer" },
                              "quoteToken": { "symbol": "USDT", "name": "Tether USD" },
                              "priceUsd": "0.0424",
                              "liquidity": { "usd": 42000.0 },
                              "volume": { "h24": 6800.0 }
                            },
                            {
                              "chainId": "bsc",
                              "dexId": "pancakeswap",
                              "baseToken": { "symbol": "ML", "name": "MetaLoop Imposter Token" },
                              "quoteToken": { "symbol": "USDT", "name": "Tether USD" },
                              "priceUsd": "0.0421",
                              "liquidity": { "usd": 75000.0 },
                              "volume": { "h24": 12000.0 }
                            },
                            {
                              "chainId": "ethereum",
                              "dexId": "sushiswap",
                              "baseToken": { "symbol": "ML", "name": "Mintlayer" },
                              "quoteToken": { "symbol": "USDT", "name": "Tether USD" },
                              "priceUsd": "0.0420",
                              "liquidity": { "usd": 19.5 },
                              "volume": { "h24": 3.0 }
                            }
                          ]
                        }
                    """.trimIndent()

                    // 3. Mintlayer Mainnet API v2 /order (30,000 ML native order on mordr1...)
                    url.contains("api-server.mintlayer.org/api/v2/order") -> """
                        [
                          {
                            "order_id": "mordr1qqp9x7w8v6z5y4t3r2e1w0q9p8m7n6b5v4c3x2",
                            "conclude_destination": "mtc1qx8w7v6u5t4r3e2w1q0p9m8n7b6v5c4x3z2a1s0",
                            "give_currency": { "type": "Coin" },
                            "give_balance": { "atoms": "3000000000000000", "decimal": "30000" },
                            "initially_given": { "type": "Coin", "amount": { "atoms": "3000000000000000", "decimal": "30000" } },
                            "ask_currency": { "type": "Token", "token_id": "mmltk1usdt0000000000000000000000000000000000" },
                            "ask_balance": { "atoms": "1260000000", "decimal": "1260" },
                            "initially_asked": { "type": "Token", "token_id": "mmltk1usdt0000000000000000000000000000000000", "amount": { "atoms": "1260000000", "decimal": "1260" } },
                            "nonce": 1
                          }
                        ]
                    """.trimIndent()

                    url.contains("api-server.mintlayer.org/api/v2/token/") -> """
                        {
                          "token_ticker": { "string": "USDT" },
                          "number_of_decimals": 6
                        }
                    """.trimIndent()

                    // 4. Pre-wired Bybit V5 live orderbook & recent spot trades
                    url.contains("api.bybit.com/v5/market/orderbook") -> """
                        {
                          "retCode": 0,
                          "result": {
                            "b": [["0.0421", "18500"], ["0.0419", "24000"]],
                            "a": [["0.0423", "15000"], ["0.0425", "21000"]]
                          }
                        }
                    """.trimIndent()

                    url.contains("api.bybit.com/v5/market/recent-trade") -> """
                        {
                          "retCode": 0,
                          "result": {
                            "list": [
                              {
                                "execId": "bybit-fill-1",
                                "price": "0.0422",
                                "size": "12500",
                                "side": "Buy",
                                "time": "$nowMs"
                              }
                            ]
                          }
                        }
                    """.trimIndent()

                    else -> "[]"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyJson.toResponseBody(jsonMediaType))
                    .build()
            })
            .build()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            discoveredVenueDao = db.discoveredVenueDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = mockHttp
        )

        try {
            repo.scanForNewVenueListings(forceScan = true)

            val scanDeadlineMs = System.currentTimeMillis() + 10_000L
            while (repo.venueDiscoveryState.value.discoveredVenues.size < 2 && System.currentTimeMillis() < scanDeadlineMs) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val discoveryState = repo.venueDiscoveryState.value
            // Strictly on-chain / DEX discovery: Mintlayer DEX (Native DEX) + Uniswap (Cross-Chain DEX); CEX venues excluded
            assertEquals(2, discoveryState.discoveredVenues.size)
            assertTrue(discoveryState.rejectedSpoofOrLowLiqCount >= 2)

            val discoveredIds = discoveryState.discoveredVenues.map { it.venueId }.toSet()
            assertFalse("CEX venues like bybit must be excluded: $discoveredIds", "bybit" in discoveredIds)
            assertTrue("Expected mintlayer_dex in $discoveredIds", "mintlayer_dex" in discoveredIds)
            assertTrue(
                "Expected ethereum uniswap pool in $discoveredIds",
                discoveredIds.any { it.contains("uniswap") }
            )

            // Verify Room persistence in discovered_venues table with listingAlertSent = true
            val roomSnapshot = db.discoveredVenueDao().getAllSnapshot()
            assertEquals(2, roomSnapshot.size)
            assertTrue(roomSnapshot.all { it.listingAlertSent })

            // Verify 2 NEW_EXCHANGE_LISTING alerts emitted and pass notification filter even when trackedWalletsOnly = true
            val listingAlerts = repo.alerts.value.filter {
                it.transactionType == AlertTransactionType.NEW_EXCHANGE_LISTING
            }
            assertEquals(2, listingAlerts.size)
            val strictTrackedPrefs = NotificationPreferences(
                phoneNotificationsEnabled = true,
                trackedWalletsOnly = true,
                minAmountMlThreshold = 500_000.0,
                volumeThresholdEnabled = false
            )
            assertTrue(
                MintlayerNotificationHelper.shouldSendPhoneNotification(
                    alert = listingAlerts.first(),
                    prefs = strictTrackedPrefs
                )
            )

            // Re-scanning the same venues must NOT emit duplicate listing alerts
            val countBeforeSecondScan = repo.alerts.value.count {
                it.transactionType == AlertTransactionType.NEW_EXCHANGE_LISTING
            }
            repo.scanForNewVenueListings(forceScan = true)
            val countAfterSecondScan = repo.alerts.value.count {
                it.transactionType == AlertTransactionType.NEW_EXCHANGE_LISTING
            }
            assertEquals(countBeforeSecondScan, countAfterSecondScan)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }
}
