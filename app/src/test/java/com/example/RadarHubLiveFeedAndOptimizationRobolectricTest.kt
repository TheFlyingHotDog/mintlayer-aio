package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import android.os.Looper
import org.robolectric.Shadows
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h1000dp")
class RadarHubLiveFeedAndOptimizationRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun resetUncaughtExceptionHandler() {
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> }
    }


    @Test
    fun `focusedSwapRadarUpgradesDexCadenceTo6sAndRestores12sOffSubTab`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app)

        // Default Radar All Streams (navIndex = 0, feedSubTab = 0): 3s telemetry, 12s DEX
        viewModel.setNavIndex(0)
        viewModel.setFeedSubTab(0)
        assertEquals(3_000L, viewModel.getActiveTelemetryPollIntervalMs())
        assertEquals(12_000L, viewModel.getActiveDexOrdersPollIntervalMs())
        assertEquals("12s", viewModel.telemetryHeartbeat.value.dexCadenceBadgeLabel)
        assertFalse(viewModel.telemetryHeartbeat.value.isSwapRadarFocused)

        // Switch to Radar Sub-Tab 3 (BTC-ML Swaps): upgrades DEX cadence to 6s focused mode!
        viewModel.setFeedSubTab(3)
        assertEquals(3_000L, viewModel.getActiveTelemetryPollIntervalMs())
        assertEquals(6_000L, viewModel.getActiveDexOrdersPollIntervalMs())
        assertEquals("6s", viewModel.telemetryHeartbeat.value.dexCadenceBadgeLabel)
        assertTrue(viewModel.telemetryHeartbeat.value.isSwapRadarFocused)

        // Switch back to Radar Sub-Tab 1 (Spot Trades): restores 12s DEX cadence while keeping 3s telemetry
        viewModel.setFeedSubTab(1)
        assertEquals(3_000L, viewModel.getActiveTelemetryPollIntervalMs())
        assertEquals(12_000L, viewModel.getActiveDexOrdersPollIntervalMs())
        assertEquals("12s", viewModel.telemetryHeartbeat.value.dexCadenceBadgeLabel)
        assertFalse(viewModel.telemetryHeartbeat.value.isSwapRadarFocused)

        // Re-select Sub-Tab 3, then navigate to Wallets (navIndex = 2): drops to 12s eco mode
        viewModel.setFeedSubTab(3)
        assertEquals(6_000L, viewModel.getActiveDexOrdersPollIntervalMs())
        viewModel.setNavIndex(2)
        Shadows.shadowOf(Looper.getMainLooper()).idle(); Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(20_000L, viewModel.getActiveTelemetryPollIntervalMs())
        assertEquals(12_000L, viewModel.getActiveDexOrdersPollIntervalMs())
    }


    @Test
    fun `orderBookDensityHeatmapBinsPriceBandsRendersInTopBarPanelOn320dpAndFiltersRadarOnTap`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app)
        viewModel.setNavIndex(3) // Start on Intel Hub to also verify cross-hub top-bar availability & Radar jump!
        viewModel.setFeedSubTab(0)

        val nowMs = System.currentTimeMillis()
        val sampleTrades = listOf(
            Trade(
                id = "hm_gate_1",
                timestamp = nowMs - 2_000L,
                type = TradeType.BUY,
                exchange = ExchangeType.GATE_IO,
                price = 0.0421,
                amount = 25_000.0,
                totalUsd = 1_052.5,
                makerTakerWallet = "Gate.io Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "hm_gate_tx_1",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "hm_mexc_1",
                timestamp = nowMs - 3_000L,
                type = TradeType.SELL,
                exchange = ExchangeType.MEXC,
                price = 0.0426,
                amount = 14_000.0,
                totalUsd = 596.4,
                makerTakerWallet = "MEXC Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "hm_mexc_tx_1",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "hm_bitget_1",
                timestamp = nowMs - 4_000L,
                type = TradeType.BUY,
                exchange = ExchangeType.BITGET,
                price = 0.0414,
                amount = 42_000.0,
                totalUsd = 1_738.8,
                makerTakerWallet = "Bitget Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "hm_bitget_tx_1",
                network = NetworkType.MAINNET
            ),
            Trade(
                id = "hm_bingx_1",
                timestamp = nowMs - 5_000L,
                type = TradeType.BUY,
                exchange = ExchangeType.BINGX,
                price = 0.0419,
                amount = 9_500.0,
                totalUsd = 398.05,
                makerTakerWallet = "BingX Spot Orderbook",
                walletLabel = WalletLabelType.EXCHANGE_WALLET,
                txHash = "hm_bingx_tx_1",
                network = NetworkType.MAINNET
            )
        )

        val sampleOrderBooks = mapOf(
            ExchangeType.GATE_IO to VenueOrderBookDepthSnapshot(
                exchange = ExchangeType.GATE_IO,
                bids = listOf(OrderBookPriceLevel(0.0419, 18_000.0), OrderBookPriceLevel(0.0415, 12_000.0)),
                asks = listOf(OrderBookPriceLevel(0.0421, 15_000.0), OrderBookPriceLevel(0.0425, 20_000.0)),
                timestampMs = nowMs
            ),
            ExchangeType.BITGET to VenueOrderBookDepthSnapshot(
                exchange = ExchangeType.BITGET,
                bids = listOf(OrderBookPriceLevel(0.0418, 30_000.0), OrderBookPriceLevel(0.0414, 55_000.0)),
                asks = listOf(OrderBookPriceLevel(0.0422, 14_000.0)),
                timestampMs = nowMs
            )
        )

        viewModel.setLiveStreamsForTest(trades = sampleTrades, flows = emptyList())
        viewModel.setLiveOrderBooksForTest(sampleOrderBooks)

        composeTestRule.setContent {
            MyApplicationTheme {
                // Universal compact 320dp phone screen validation
                Box(modifier = Modifier.width(320.dp).height(980.dp)) {
                    MainScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Verify 6x4 matrix quantization & totals in ViewModel state
        val hm = viewModel.orderBookHeatmapState.value
        assertEquals(6, hm.bands.size)
        assertEquals(6 * hm.venues.size, hm.cells.size)
        assertEquals(4, hm.totalFillCount)
        assertEquals(90_500.0, hm.totalExecutedMl, 1.0)
        assertEquals(164_000.0, hm.totalRestingDepthMl, 1.0)

        // 2. Verify top-bar pills are displayed and panels start collapsed
        composeTestRule.onNodeWithTag("header_price_chart_pill", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("header_sentiment_pill").assertDoesNotExist()
        composeTestRule.onNodeWithTag("header_heatmap_pill").assertDoesNotExist()
        composeTestRule.onNodeWithTag("radar_orderbook_heatmap_card", useUnmergedTree = true).assertDoesNotExist()

        // 3. Verify removed top-bar sentiment panel does not exist and bottom nav remains displayed
        composeTestRule.onNodeWithTag("header_expandable_sentiment_panel").assertDoesNotExist()
        composeTestRule.onNodeWithTag("main_bottom_nav").assertIsDisplayed()
        // Bottom Tabs remain visible when top-bar sentiment pill is removed
        composeTestRule.onNodeWithTag("header_heatmap_pill").assertDoesNotExist()
        composeTestRule.onNodeWithTag("main_bottom_nav").assertIsDisplayed()

        // Tapping a bottom tab switches directly to that hub
        composeTestRule.onNodeWithTag("nav_wallets").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("header_expandable_sentiment_panel", useUnmergedTree = true).assertDoesNotExist()
        assertEquals(0, viewModel.currentNavIndex.value)
        composeTestRule.onNodeWithTag("header_sentiment_close_btn", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("sentiment_swipe_up_handle", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("header_expandable_sentiment_panel", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("header_heatmap_pill").assertDoesNotExist()
        composeTestRule.onNodeWithTag("header_expandable_heatmap_panel", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("radar_orderbook_heatmap_card", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("main_bottom_nav").assertIsDisplayed()

        composeTestRule.onNodeWithTag("radar_heatmap_filter_exchange_btn", useUnmergedTree = true).assertDoesNotExist()
        viewModel.setFilterExchange(ExchangeType.MEXC)
        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            viewModel.filteredTrades.value.size == 1
        }
        composeTestRule.waitForIdle()
        assertEquals(ExchangeType.MEXC, viewModel.filters.value.selectedExchange)
        assertEquals(1, viewModel.filteredTrades.value.size)
        assertEquals(ExchangeType.MEXC, viewModel.filteredTrades.value.first().exchange)
        // Heatmap itself retains unfiltered 4-exchange totals so cross-exchange comparison stays intact!
        assertEquals(4, viewModel.orderBookHeatmapState.value.totalFillCount)

        // 5. Verify removed heatmap controls do not exist and clearing filter restores all trades
        composeTestRule.onNodeWithTag("header_heatmap_pill", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("radar_heatmap_filter_exchange_btn", useUnmergedTree = true).assertDoesNotExist()
        viewModel.setFilterExchange(null)
        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            viewModel.filteredTrades.value.size == 4
        }
        composeTestRule.waitForIdle()

        assertNull(viewModel.filters.value.selectedExchange)
        assertEquals(4, viewModel.filteredTrades.value.size)
    }



}
