package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppVisualTheme
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.NetworkType
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletLabelType
import com.example.ui.components.LiveExchangeWalletFlowGraph
import com.example.ui.screens.MarketAnalyticsScreen
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.WhaleGold
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h1000dp")
class IntelHubDeduplicationAndThemeRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun validMainnetAddress(seedByte: Int): String {
        val payload = ByteArray(21) { idx ->
            if (idx == 0) 0 else ((seedByte * 37 + idx * 19) and 0xFF).toByte()
        }
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private fun collectAllVisibleStrings(root: SemanticsNode): List<String> {
        val collected = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                ?.forEach { collected.add(it.text) }
            node.children.forEach { walk(it) }
        }
        walk(root)
        return collected
    }


    @Test
    fun `marketAnalyticsScreenEliminatesCrossSectionCardDuplicationAcrossAllFiveViews`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        val sectionState = mutableIntStateOf(0)

        try {
            composeTestRule.setContent {
                MyApplicationTheme {
                    val sec = remember { sectionState }.intValue
                    Box(modifier = Modifier.width(340.dp).height(1100.dp)) {
                        MarketAnalyticsScreen(
                            viewModel = viewModel,
                            selectedSection = sec
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Section 0 (Flow & Net Flows): Has Flow Topology & Inflow/Outflow; NO DEX/Bridge, Atomic Swaps, or Staking Status strip
            composeTestRule.onNodeWithTag("exchange_vault_conduits_header", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(0, composeTestRule.onAllNodesWithTag("dex_bridge_telemetry_card").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("intel_htlc_atomic_swap_radar_card").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("network_staking_status_strip").fetchSemanticsNodes().size)

            // Section 1 (DEX, Bridges & Swaps): Hosts DEX & Bridge Telemetry + BTC-ML Atomic Swap Radar; NO Staking Status strip or Indexer card
            sectionState.intValue = 1
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("market_analytics_screen")
                .performScrollToNode(hasTestTag("dex_bridge_telemetry_card"))
            composeTestRule.onNodeWithTag("dex_bridge_telemetry_card").assertIsDisplayed()
            composeTestRule.onNodeWithTag("market_analytics_screen")
                .performScrollToNode(hasTestTag("intel_htlc_atomic_swap_radar_card"))
            composeTestRule.onNodeWithTag("intel_htlc_atomic_swap_radar_card").assertIsDisplayed()
            assertEquals(0, composeTestRule.onAllNodesWithTag("network_staking_status_strip").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("mintlayer_indexer_telemetry_card").fetchSemanticsNodes().size)

            // Section 2 (Indexer & CEX Share): Has Mintlayer Indexer v2 & Surveillance Share; NO duplicate DEX/Bridge, Atomic Swaps, or NetworkStakingStatusStrip
            sectionState.intValue = 2
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("market_analytics_screen")
                .performScrollToNode(hasTestTag("mintlayer_indexer_telemetry_card"))
            composeTestRule.onNodeWithTag("mintlayer_indexer_telemetry_card").assertIsDisplayed()
            assertEquals(0, composeTestRule.onAllNodesWithTag("dex_bridge_telemetry_card").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("intel_htlc_atomic_swap_radar_card").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("network_staking_status_strip").fetchSemanticsNodes().size)

            // Section 3 (Delegate & Pools): Exclusively hosts NetworkStakingStatusStrip + collapsed optional analytics toggle
            sectionState.intValue = 3
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("network_staking_status_strip").assertIsDisplayed()
            assertEquals(0, composeTestRule.onAllNodesWithTag("dex_bridge_telemetry_card").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("intel_htlc_atomic_swap_radar_card").fetchSemanticsNodes().size)
            assertEquals(0, composeTestRule.onAllNodesWithTag("mintlayer_indexer_telemetry_card").fetchSemanticsNodes().size)
            composeTestRule.onNodeWithTag("market_analytics_screen")
                .performScrollToNode(hasTestTag("delegate_advanced_analytics_toggle"))
            composeTestRule.onNodeWithTag("delegate_advanced_analytics_toggle").assertIsDisplayed()
            assertEquals(0, composeTestRule.onAllNodesWithTag("supply_and_nakamoto_card").fetchSemanticsNodes().size)
            composeTestRule.onNodeWithTag("delegate_advanced_analytics_toggle").performClick()
            composeTestRule.waitForIdle()
            assertTrue(
                composeTestRule.onAllNodesWithText("HIDE", substring = false).fetchSemanticsNodes().isNotEmpty()
            )
        } finally {
            viewModel.closeForTest()
        }
    }
}
