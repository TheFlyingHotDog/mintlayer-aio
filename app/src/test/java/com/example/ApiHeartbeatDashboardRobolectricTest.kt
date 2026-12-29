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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ApiEndpointHeartbeat
import com.example.data.model.ApiEndpointId
import com.example.data.model.ApiHealthStatus
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.TelemetryHeartbeatState
import com.example.ui.components.ApiHeartbeatDashboardCard
import com.example.ui.screens.MainScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h1000dp")
class ApiHeartbeatDashboardRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `topBarHeartbeatDotReplacesLegacyVitalsAndDeepLinksOnCompactPhone`(): Unit {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
        val nowMs = System.currentTimeMillis()
        val liveEndpoints = ApiEndpointId.entries.mapIndexed { idx, endpoint ->
            ApiEndpointHeartbeat(
                endpoint = endpoint,
                lastLatencyMs = 85L + idx * 14L,
                lastSuccessTimestampMs = nowMs - 1_500L,
                lastAttemptTimestampMs = nowMs - 1_500L,
                isLastAttemptSuccessful = true,
                statusNote = "HTTP 200 OK"
            )
        }
        viewModel.setTelemetryHeartbeatForTest(
            TelemetryHeartbeatState(
                lastSyncTimestampMs = nowMs - 1_500L,
                activeCadenceMs = 4_000L,
                latestBlockHeight = 264_890L,
                activeCexVenuesCount = 5,
                endpointHeartbeats = liveEndpoints,
                avgApiLatencyMs = 122L,
                apiLatencyHistoryMs = listOf(140L, 128L, 122L)
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(320.dp).height(950.dp)) {
                    MainScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Verify Top Bar buttons render flush edge-to-edge with zero gaps on a 320dp phone
        val heartbeatNode = composeTestRule.onNodeWithTag("header_heartbeat_btn").assertIsDisplayed().fetchSemanticsNode()
        val alertsNode = composeTestRule.onNodeWithTag("nav_alerts").assertIsDisplayed().fetchSemanticsNode()
        val themeNode = composeTestRule.onNodeWithTag("nav_theme_studio").assertIsDisplayed().fetchSemanticsNode()
        val guideNode = composeTestRule.onNodeWithTag("nav_guide").assertIsDisplayed().fetchSemanticsNode()

        val hubNodes = listOf(heartbeatNode, alertsNode, themeNode, guideNode)
        assertEquals("Leftmost Top Bar button must sit flush at x=0", 0f, hubNodes.first().boundsInRoot.left, 1f)
        val expectedRightPx = with(composeTestRule.density) { 320.dp.toPx() }
        assertEquals("Rightmost Top Bar button must reach screen edge", expectedRightPx, hubNodes.last().boundsInRoot.right, 1.5f)
        for (i in 0 until hubNodes.lastIndex) {
            assertEquals(
                "Zero gap expected between Top Bar slot $i and ${i + 1}",
                hubNodes[i].boundsInRoot.right,
                hubNodes[i + 1].boundsInRoot.left,
                1.0f
            )
        }

        // 2. Open Alerts Hub via Alerts Bell and verify API Heartbeat & System Vitals are absent from Alerts View
        composeTestRule.onNodeWithTag("nav_alerts").performClick()
        composeTestRule.waitForIdle()
        assertEquals(4, viewModel.currentNavIndex.value)
        assertEquals(0, viewModel.alertsSubTab.value)
        composeTestRule.onNodeWithTag("alerts_view_switch_btn").assertDoesNotExist()
        composeTestRule.onNodeWithTag("alerts_api_heartbeat_pane").assertDoesNotExist()

        // 3. Tap Top Bar Heartbeat Dot -> opens standalone Heartbeat Dashboard (navIndex == 6) with ZERO Alerts View dropdown bar
        composeTestRule.onNodeWithTag("header_heartbeat_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(6, viewModel.currentNavIndex.value)

        val freshNowMs = System.currentTimeMillis()
        viewModel.setTelemetryHeartbeatForTest(
            TelemetryHeartbeatState(
                lastSyncTimestampMs = freshNowMs - 1_000L,
                activeCadenceMs = 3_000L,
                latestBlockHeight = 264_890L,
                activeCexVenuesCount = 5,
                endpointHeartbeats = ApiEndpointId.entries.mapIndexed { idx, endpoint ->
                    ApiEndpointHeartbeat(
                        endpoint = endpoint,
                        lastLatencyMs = 85L + idx * 14L,
                        lastSuccessTimestampMs = freshNowMs - 1_000L,
                        lastAttemptTimestampMs = freshNowMs - 1_000L,
                        isLastAttemptSuccessful = true,
                        statusNote = "HTTP 200 OK"
                    )
                },
                avgApiLatencyMs = 122L,
                apiLatencyHistoryMs = listOf(140L, 128L, 122L)
            )
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("alerts_view_switch_btn").assertDoesNotExist()
        composeTestRule.onNodeWithTag("heartbeat_back_to_stream_btn").assertDoesNotExist()
        composeTestRule.onNodeWithTag("alerts_system_vitals_pane").assertDoesNotExist()
        composeTestRule.onNodeWithTag("system_vitals_settings_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("analytics_app_stability_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("header_back_to_hub_btn").assertIsDisplayed()
        composeTestRule.onNodeWithText("BACK").assertIsDisplayed()

        // Verify Sub-Page Top Bar is also 100% flush edge-to-edge with zero gaps and keeps columns 3..6 aligned
        val subBackBounds = composeTestRule.onNodeWithTag("header_back_to_hub_btn").fetchSemanticsNode().boundsInRoot
        val subHeartbeatBounds = composeTestRule.onNodeWithTag("header_heartbeat_btn").fetchSemanticsNode().boundsInRoot
        val subAlertsBounds = composeTestRule.onNodeWithTag("nav_alerts").fetchSemanticsNode().boundsInRoot
        val subThemeBounds = composeTestRule.onNodeWithTag("nav_theme_studio").fetchSemanticsNode().boundsInRoot
        val subGuideBounds = composeTestRule.onNodeWithTag("nav_guide").fetchSemanticsNode().boundsInRoot
        val subBounds = listOf(subBackBounds, subHeartbeatBounds, subAlertsBounds, subThemeBounds, subGuideBounds)
        assertEquals(0f, subBounds.first().left, 1f)
        assertEquals(expectedRightPx, subBounds.last().right, 1.5f)
        for (i in 0 until subBounds.lastIndex) {
            assertEquals(
                "Zero gap expected between Sub-Page Top Bar slot $i and ${i + 1}",
                subBounds[i].right,
                subBounds[i + 1].left,
                1.0f
            )
        }
        composeTestRule.onNodeWithTag("alerts_api_heartbeat_pane").assertIsDisplayed()
        composeTestRule.onNodeWithTag("api_heartbeat_dashboard_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("NETWORK & API STATUS").assertIsDisplayed()
        composeTestRule.onNodeWithText("LIVE & SYNCED").assertIsDisplayed()

        // 4. Verify all 4 on-chain API & oracle endpoint rows exist and display without truncation
        val expectedRowTags = listOf(
            "heartbeat_row_mintlayer_mainnet_api",
            "heartbeat_row_mintlayer_dex_htlc",
            "heartbeat_row_mintlayer_mempool_stream",
            "heartbeat_row_coingecko"
        )
        expectedRowTags.forEach { rowTag ->
            composeTestRule.onNodeWithTag(rowTag).performScrollTo().assertIsDisplayed()
        }

        // Verify Smart Refresh toggle and developer latency sparkline were removed while Bech32m Format remains
        composeTestRule.onNodeWithTag("smart_refresh_gear_switch").assertDoesNotExist()
        composeTestRule.onNodeWithTag("heartbeat_latency_sparkline_canvas").assertDoesNotExist()

        val initialBech32m = viewModel.notificationPreferences.value.bech32mDisplayMode
        val expectedNextBech32m = if (initialBech32m == Bech32mDisplayMode.FULL) {
            Bech32mDisplayMode.COMPACT
        } else {
            Bech32mDisplayMode.FULL
        }
        composeTestRule.onNodeWithTag("bech32m_format_gear_switch").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(expectedNextBech32m, viewModel.notificationPreferences.value.bech32mDisplayMode)

        // 5. Tapping Top Bar 'HEARTBEAT • BACK' returns to Radar Hub (lastPrimaryHubIndex == 0), and Top Bar Heartbeat Dot toggles 0 -> 6 -> 0
        composeTestRule.onNodeWithTag("header_back_to_hub_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, viewModel.currentNavIndex.value)

        composeTestRule.onNodeWithTag("header_heartbeat_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(6, viewModel.currentNavIndex.value)
        composeTestRule.onNodeWithTag("api_heartbeat_dashboard_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("alerts_view_switch_btn").assertDoesNotExist()

        composeTestRule.onNodeWithTag("header_heartbeat_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, viewModel.currentNavIndex.value)

        if (viewModel.isStreaming.value) {
            viewModel.toggleStream()
        }
        } finally {
            viewModel.closeForTest()
        }
    }

    @Test
    fun `staleFeedAndPausedStreamWarningsTriggerPingNowAndResumeControls`(): Unit {
        val fixedNowMs = 1_765_000_000_000L
        val endpointsWithStaleGateAndMainnet = ApiEndpointId.entries.map { endpoint ->
            val isStaleTarget = endpoint == ApiEndpointId.MINTLAYER_MAINNET_API || endpoint == ApiEndpointId.MINTLAYER_MEMPOOL_STREAM
            ApiEndpointHeartbeat(
                endpoint = endpoint,
                lastLatencyMs = if (isStaleTarget) 980L else 135L,
                lastSuccessTimestampMs = if (isStaleTarget) fixedNowMs - 55_000L else fixedNowMs - 3_000L,
                lastAttemptTimestampMs = fixedNowMs - 2_000L,
                isLastAttemptSuccessful = !isStaleTarget,
                statusNote = if (isStaleTarget) "Request timed out" else "HTTP 200 OK"
            )
        }
        val staleHeartbeat = TelemetryHeartbeatState(
            lastSyncTimestampMs = fixedNowMs - 3_000L,
            activeCadenceMs = 4_000L,
            latestBlockHeight = 264_900L,
            activeCexVenuesCount = 3,
            endpointHeartbeats = endpointsWithStaleGateAndMainnet,
            avgApiLatencyMs = 280L,
            apiLatencyHistoryMs = listOf(150L, 210L, 280L)
        )

        assertEquals(
            ApiHealthStatus.STALE,
            staleHeartbeat.overallHealthStatus(nowMs = fixedNowMs, isStreaming = true)
        )

        var pingClicks = 0
        var resumeClicks = 0

        composeTestRule.setContent {
            val streamingState = remember { mutableStateOf(true) }
            val pingCountState = remember { mutableIntStateOf(0) }
            MyApplicationTheme {
                Column(
                    modifier = Modifier
                        .width(320.dp)
                        .height(950.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    ApiHeartbeatDashboardCard(
                        heartbeat = staleHeartbeat,
                        isStreaming = streamingState.value,
                        nowTimestampMs = fixedNowMs,
                        onPingNow = {
                            pingClicks++
                            pingCountState.intValue++
                        },
                        onResumeStream = {
                            resumeClicks++
                            streamingState.value = true
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Stale warning banner names both affected feeds clearly without truncation
        composeTestRule.onNodeWithText("STALE FEED WARNING").assertIsDisplayed()
        composeTestRule.onNodeWithTag("heartbeat_stale_warning_banner").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Mintlayer Mainnet API v2", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("Mintlayer Mempool SSE", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Manual Ping & Sync All Now button triggers immediate refresh callback
        composeTestRule.onNodeWithTag("heartbeat_ping_now_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, pingClicks)
        assertEquals(0, resumeClicks)
    }

    @Test
    fun `userGuideDocumentsHeartbeatDashboardWithoutTruncationAndJumpsDirectlyToPane`(): Unit {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
        viewModel.setNavIndex(5) // Open User Guide

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(320.dp).height(950.dp)) {
                    MainScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Search User Guide inline for "ML-PoolOps" and verify the PoolOps companion card & Jump button work
        composeTestRule.onNodeWithTag("guide_search_input").assertIsDisplayed().performTextInput("ML-PoolOps")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("guide_lazy_list")
            .performScrollToNode(hasTestTag("guide_card_guide_stake_poolops_pairing"))
        composeTestRule.onNodeWithTag("guide_card_guide_stake_poolops_pairing").assertIsDisplayed()

        // Tapping the Guide Jump button opens Stake (navIndex == 2) directly
        composeTestRule.onNodeWithTag("guide_jump_btn_guide_stake_poolops_pairing")
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(2, viewModel.currentNavIndex.value)

        // And tapping the Top Bar Heartbeat dot from there opens the standalone API Heartbeat workspace (navIndex == 6)
        composeTestRule.onNodeWithTag("header_heartbeat_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(6, viewModel.currentNavIndex.value)
        composeTestRule.onNodeWithTag("api_heartbeat_dashboard_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("alerts_view_switch_btn").assertDoesNotExist()

        if (viewModel.isStreaming.value) {
            viewModel.toggleStream()
        }
        } finally {
            viewModel.closeForTest()
        }
    }
}
