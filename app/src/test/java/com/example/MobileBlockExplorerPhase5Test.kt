package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.LocalGlobalModalsMounted
import com.example.ui.components.StakingAndTxGlobalDialogsHost
import com.example.ui.screens.MainScreen
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.remote.MintlayerApiV2Client
import com.example.ui.components.MobileBlockExplorerPanel
import com.example.ui.components.ProtocolStatusPill
import com.example.ui.components.ProtocolStatusPillKind
import com.example.ui.dialogs.ExplorerEntityDetailSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.wallet.ExplorerBlockSummary
import com.example.wallet.ExplorerChainPulse
import com.example.wallet.ExplorerEntityResult
import com.example.wallet.ExplorerQueryKind
import com.example.wallet.MobileBlockExplorerEngine
import java.math.BigInteger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MobileBlockExplorerPhase5Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun deterministicBech32m(hrp: String, byteLen: Int = 32, seed: Int = 7): String {
        val payload = ByteArray(byteLen)
        payload[0] = 0x01
        for (i in 1 until byteLen) {
            payload[i] = ((seed * 31 + i * 17) and 0xFF).toByte()
        }
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    @Test
    fun universalSearchClassifiesAllMintlayerEntitiesAndRejectsInvalidChecksums() {
        val addr = deterministicBech32m("mtc", byteLen = 21, seed = 11)
        val pool = deterministicBech32m("mpool", byteLen = 32, seed = 12)
        val delg = deterministicBech32m("mdelg", byteLen = 32, seed = 13)
        val token = deterministicBech32m("mmltk", byteLen = 32, seed = 14)
        val order = deterministicBech32m("mordr", byteLen = 32, seed = 15)
        val txHash = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"

        val cHeight = MobileBlockExplorerEngine.classifyQuery("#742453")
        assertTrue(cHeight.isValid)
        assertEquals(ExplorerQueryKind.BLOCK_HEIGHT, cHeight.kind)
        assertEquals("742453", cHeight.normalizedQuery)

        val cHash = MobileBlockExplorerEngine.classifyQuery(txHash)
        assertTrue(cHash.isValid)
        assertEquals(ExplorerQueryKind.HEX_HASH, cHash.kind)

        val cAddr = MobileBlockExplorerEngine.classifyQuery("mintlayer:$addr")
        assertTrue(cAddr.isValid)
        assertEquals(ExplorerQueryKind.ADDRESS, cAddr.kind)
        assertEquals(addr, cAddr.normalizedQuery)

        val cPool = MobileBlockExplorerEngine.classifyQuery(pool)
        assertTrue(cPool.isValid)
        assertEquals(ExplorerQueryKind.STAKING_POOL, cPool.kind)

        val cDelg = MobileBlockExplorerEngine.classifyQuery(delg)
        assertTrue(cDelg.isValid)
        assertEquals(ExplorerQueryKind.DELEGATION, cDelg.kind)

        val cToken = MobileBlockExplorerEngine.classifyQuery(token)
        assertTrue(cToken.isValid)
        assertEquals(ExplorerQueryKind.TOKEN, cToken.kind)

        val cOrder = MobileBlockExplorerEngine.classifyQuery(order)
        assertTrue(cOrder.isValid)
        assertEquals(ExplorerQueryKind.DEX_ORDER, cOrder.kind)

        // Corrupt the last checksum character -> must fail BIP-350 validation
        val badChecksum = addr.dropLast(1) + if (addr.last() == 'q') 'p' else 'q'
        val cBad = MobileBlockExplorerEngine.classifyQuery(badChecksum)
        assertFalse(cBad.isValid)
        assertEquals(ExplorerQueryKind.ADDRESS, cBad.kind)

        // Testnet / gibberish must be rejected
        val cTestnet = MobileBlockExplorerEngine.classifyQuery("tmt1q9abcdef1234567890")
        assertFalse(cTestnet.isValid)
    }

    @Test
    fun parseBlockJsonExtractsHeaderMinerPoolAndTransactions() {
        val poolId = deterministicBech32m("mpool", byteLen = 32, seed = 42)
        val rewardAddr = deterministicBech32m("mtc", byteLen = 21, seed = 43)
        val txId = "11223344556677889900aabbccddeeff11223344556677889900aabbccddeeff"
        val blockId = "ffeeddccbbaa00998877665544332211ffeeddccbbaa00998877665544332211"

        val sampleJson = JSONObject(
            """
            {
              "height": 742453,
              "header": {
                "timestamp": { "timestamp": 1775000000 },
                "previous_block_id": "0000111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
                "merkle_root": "aaaa111122223333444455556666777788889999aaaabbbbccccddddeeeeffff"
              },
              "body": {
                "reward": [
                  {
                    "type": "ProduceBlockFromStake",
                    "pool_id": "$poolId",
                    "destination": "$rewardAddr"
                  }
                ],
                "transactions": [
                  {
                    "id": "$txId",
                    "fee": { "atoms": "15000000000" },
                    "inputs": [],
                    "outputs": []
                  }
                ]
              }
            }
            """.trimIndent()
        )

        val engine = MobileBlockExplorerEngine(MintlayerApiV2Client())
        val summary = engine.parseBlockJson(blockId, sampleJson)
        assertEquals(742453L, summary.height)
        assertEquals(blockId, summary.blockId)
        assertEquals(1775000000L * 1000L, summary.timestampMs)
        assertEquals(poolId, summary.minerPoolId)
        assertEquals(rewardAddr, summary.rewardDestination)
        assertEquals(1, summary.txCount)
        assertEquals(BigInteger("15000000000"), summary.totalFeeAtoms)
        assertEquals(listOf(txId), summary.transactionIds)

        val pulse = ExplorerChainPulse(
            tipHeight = 742453L,
            circulatingSupplyMl = 517_267_859.0,
            stakedSupplyMl = 170_797_754.95
        )
        assertTrue(pulse.stakedPercentOfCirculating in 32.5..33.5)
    }

    @Test
    fun protocolStatusPillsRenderAllSixStandardizedStates() {
        composeTestRule.setContent {
            MyApplicationTheme {
                Column {
                    ProtocolStatusPillKind.entries.forEach { kind ->
                        ProtocolStatusPill(kind = kind)
                    }
                }
            }
        }

        ProtocolStatusPillKind.entries.forEach { kind ->
            composeTestRule.onNodeWithTag("status_pill_${kind.name}").assertIsDisplayed()
            assertTrue(composeTestRule.onAllNodesWithText(kind.label, substring = true).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun mobileBlockExplorerPanelSupportsSearchBlocksAndMempoolFeed() {
        val poolId = deterministicBech32m("mpool", byteLen = 32, seed = 91)
        val block = ExplorerBlockSummary(
            height = 742453L,
            blockId = "aaaa111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            previousBlockId = "bbbb111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            merkleRoot = "cccc111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            timestampMs = System.currentTimeMillis() - 45_000L,
            minerPoolId = poolId,
            rewardDestination = deterministicBech32m("mtc", byteLen = 21, seed = 92),
            txCount = 3,
            totalFeeAtoms = BigInteger("25000000000"),
            transactionIds = listOf("11223344556677889900aabbccddeeff11223344556677889900aabbccddeeff")
        )
        val mempoolTxId = "99887766554433221100ffeeddccbbaa99887766554433221100ffeeddccbbaa"
        val mempoolFlow = ExchangeFlow(
            id = "mp_1",
            exchange = ExchangeType.MINTLAYER_DEX,
            flowType = FlowType.WITHDRAWAL,
            amount = 1250.0,
            totalUsd = 100.0,
            timestamp = System.currentTimeMillis() - 5_000L,
            txHash = mempoolTxId,
            sourceAddress = deterministicBech32m("mtc", byteLen = 21, seed = 93),
            destinationAddress = deterministicBech32m("mtc", byteLen = 21, seed = 94),
            destinationTag = "MEMPOOL TRANSFER"
        )
        val pulse = ExplorerChainPulse(
            tipHeight = 742453L,
            tipBlockId = block.blockId,
            latestBlockTimestampMs = block.timestampMs,
            circulatingSupplyMl = 517_267_859.0,
            stakedSupplyMl = 170_797_754.95,
            mempoolPendingCount = 1
        )

        var lastLookup = ""
        var selectedBlockHeight = 0L
        var selectedMempoolTx = ""

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    MobileBlockExplorerPanel(
                        pulse = pulse,
                        recentBlocks = listOf(block),
                        mempoolTxs = listOf(mempoolFlow),
                        isLoadingPulse = false,
                        isSearchingEntity = false,
                        searchError = null,
                        onRefreshExplorer = {},
                        onSubmitLookup = { lastLookup = it },
                        onSelectBlock = { selectedBlockHeight = it.height },
                        onSelectMempoolTxId = { selectedMempoolTx = it }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("mobile_block_explorer_panel").assertIsDisplayed()
        composeTestRule.onNodeWithTag("explorer_chain_pulse_card").assertIsDisplayed()

        // Enter block height -> validation chip appears & INSPECT triggers lookup
        composeTestRule.onNodeWithTag("explorer_universal_search_input").performTextInput("742453")
        composeTestRule.onNodeWithTag("explorer_query_kind_chip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("explorer_lookup_btn").assertIsEnabled().performClick()
        assertEquals("742453", lastLookup)

        // Tap recent block row
        composeTestRule.onNodeWithTag("explorer_block_row_742453").performScrollTo().performClick()
        assertEquals(742453L, selectedBlockHeight)

        // Toggle to Live Mempool feed and tap pending tx
        composeTestRule.onNodeWithTag("explorer_mode_mempool").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("explorer_mempool_row_$mempoolTxId").performScrollTo().performClick()
        assertEquals(mempoolTxId, selectedMempoolTx)
    }

    @Test
    fun explorerEntityDetailSheetExpandsMetadataDrawerAndSupportsCopyShare() {
        val poolId = deterministicBech32m("mpool", byteLen = 32, seed = 51)
        val block = ExplorerBlockSummary(
            height = 742453L,
            blockId = "aaaa111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            previousBlockId = "bbbb111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            merkleRoot = "cccc111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            timestampMs = 1775000000_000L,
            minerPoolId = poolId,
            rewardDestination = deterministicBech32m("mtc", byteLen = 21, seed = 52),
            txCount = 1,
            totalFeeAtoms = BigInteger("10000000000"),
            transactionIds = listOf("11223344556677889900aabbccddeeff11223344556677889900aabbccddeeff")
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                ExplorerEntityDetailSheet(
                    entity = ExplorerEntityResult.Block(block),
                    onDismiss = {},
                    onInspectTx = {},
                    onLookupQuery = {},
                    onOpenWalletTracker = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("explorer_entity_copy_btn").assertExists()
        composeTestRule.onNodeWithTag("explorer_entity_share_btn").assertExists()
        composeTestRule.onNodeWithTag("explorer_metadata_drawer_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("PREVIOUS BLOCK", substring = true, ignoreCase = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun explorerSearchCardStaysCompactAndKeepsInspectButtonFullWidthOnNarrowPhone() {
        val poolId = deterministicBech32m("mpool", byteLen = 32, seed = 91)
        val block = ExplorerBlockSummary(
            height = 761167L,
            blockId = "11646784213327c26bc184dc74689530f3f7814e0948dea4b236aba234ac4bc2",
            previousBlockId = "bbbb111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            merkleRoot = "cccc111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
            timestampMs = System.currentTimeMillis() - 60_000L,
            minerPoolId = poolId,
            rewardDestination = deterministicBech32m("mtc", byteLen = 21, seed = 92),
            txCount = 0,
            totalFeeAtoms = BigInteger.ZERO
        )
        val pulse = ExplorerChainPulse(
            tipHeight = 761167L,
            tipBlockId = block.blockId,
            latestBlockTimestampMs = block.timestampMs,
            circulatingSupplyMl = 519_380_000.0,
            stakedSupplyMl = 174_960_000.0,
            burnedSupplyMl = 4935.0,
            mempoolPendingCount = 0
        )

        var measuredDensity = 1f
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            measuredDensity = baseDensity.density
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.15f)
            ) {
                MyApplicationTheme {
                    Column(
                        modifier = Modifier
                            .width(240.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        MobileBlockExplorerPanel(
                            pulse = pulse,
                            recentBlocks = listOf(block),
                            mempoolTxs = emptyList(),
                            isLoadingPulse = false,
                            isSearchingEntity = false,
                            searchError = null,
                            onRefreshExplorer = {},
                            onSubmitLookup = {},
                            onSelectBlock = {},
                            onSelectMempoolTxId = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val searchCardBounds = composeTestRule.onNodeWithTag("explorer_search_card", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val inspectBtnBounds = composeTestRule.onNodeWithTag("explorer_lookup_btn", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        val searchCardHeightDp = searchCardBounds.height / measuredDensity
        val inspectBtnWidthDp = inspectBtnBounds.width / measuredDensity
        val inspectBtnHeightDp = inspectBtnBounds.height / measuredDensity

        assertTrue(
            "INSPECT button must stay un-crushed (>= 48dp) even on ultra-narrow screens; got ${inspectBtnWidthDp}dp",
            inspectBtnWidthDp >= 48f
        )
        assertTrue(
            "INSPECT button must stay inside the search card bounds",
            inspectBtnBounds.right <= searchCardBounds.right + 1f
        )
        assertTrue(
            "INSPECT button must stay single-line compact (<= 48dp) without vertical letter wrapping; got ${inspectBtnHeightDp}dp",
            inspectBtnHeightDp <= 48f
        )
        assertTrue(
            "BLOCK EXPLORER search card must remain compact (<= 215dp) with zero bottom empty void; got ${searchCardHeightDp}dp",
            searchCardHeightDp <= 215f
        )

        // Non-empty search query displays query kind chip without crushing INSPECT or bloating card height
        composeTestRule.onNodeWithTag("explorer_universal_search_input").performTextInput("761167")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("explorer_query_kind_chip").assertIsDisplayed()
        val chipInspectBounds = composeTestRule.onNodeWithTag("explorer_lookup_btn", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "INSPECT button must stay un-crushed with query chip visible; got ${chipInspectBounds.width / measuredDensity}dp",
            chipInspectBounds.width / measuredDensity >= 48f
        )
        assertTrue(
            "INSPECT button must stay single-line with query chip visible; got ${chipInspectBounds.height / measuredDensity}dp",
            chipInspectBounds.height / measuredDensity <= 48f
        )
    }

    @Test
    fun mainBottomNavAcceptsRealisticFingerMoveJitterDuringTap() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            vm.setNavIndex(0)
            composeTestRule.setContent {
                MyApplicationTheme {
                    MainScreen(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()

            // Simulate a real touchscreen tap with slight digitizer MOVE jitter between DOWN and UP
            composeTestRule.onNodeWithTag("nav_feed").performTouchInput {
                down(center)
                moveBy(Offset(2f, 2f))
                up()
            }
            composeTestRule.waitForIdle()
            assertEquals("Explorer tab tap with MOVE jitter must switch to navIndex 3", 3, vm.currentNavIndex.value)

            composeTestRule.onNodeWithTag("nav_staking").performTouchInput {
                down(center)
                moveBy(Offset(-2f, 3f))
                up()
            }
            composeTestRule.waitForIdle()
            assertEquals("Stake tab tap with MOVE jitter must switch to navIndex 2", 2, vm.currentNavIndex.value)
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun explorerTabSwitchClearsStaleEntityAndGuardsAgainstAccidentalImmediateBlockTap() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            var fakeNowMs = 10_000L
            vm.explorerUptimeClockMs = { fakeNowMs }
            val block = ExplorerBlockSummary(
                height = 761167L,
                blockId = "11646784213327c26bc184dc74689530f3f7814e0948dea4b236aba234ac4bc2",
                previousBlockId = "bbbb111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
                merkleRoot = "cccc111122223333444455556666777788889999aaaabbbbccccddddeeeeffff",
                timestampMs = 1_766_980_925_000L,
                minerPoolId = deterministicBech32m("mpool", byteLen = 32, seed = 91),
                rewardDestination = deterministicBech32m("mtc", byteLen = 21, seed = 92),
                txCount = 0,
                totalFeeAtoms = BigInteger.ZERO
            )

            // 1. Switching from Wallet (0) -> Explorer (3) arms the 350ms accidental-tap guard
            vm.setNavIndex(0)
            fakeNowMs = 20_000L
            vm.setNavIndex(3)
            assertEquals(null, vm.inspectedExplorerEntity.value)

            // Immediate accidental tap on a recent block or mempool row within 350ms must be ignored
            fakeNowMs = 20_120L
            vm.inspectExplorerBlock(block)
            assertEquals(
                "Accidental recent-block tap within 350ms of entering Explorer must be ignored",
                null,
                vm.inspectedExplorerEntity.value
            )
            vm.inspectExplorerMempoolTx("11223344556677889900aabbccddeeff11223344556677889900aabbccddeeff")
            assertFalse(
                "Accidental mempool-row tap within 350ms of entering Explorer must not launch a lookup",
                vm.isSearchingExplorerEntity.value
            )

            // Intentional tap after 350ms opens the block sheet cleanly
            fakeNowMs = 20_400L
            vm.inspectExplorerBlock(block)
            assertEquals(ExplorerEntityResult.Block(block), vm.inspectedExplorerEntity.value)

            // 2. Switching away to Stake (2) clears the active Explorer sheet so it cannot replay on return
            fakeNowMs = 21_000L
            vm.setNavIndex(2)
            assertEquals(
                "Leaving Explorer must clear inspectedExplorerEntity so stale popups never replay",
                null,
                vm.inspectedExplorerEntity.value
            )
            assertEquals(null, vm.explorerSearchError.value)

            // 3. Returning to Explorer (3) stays clear with zero phantom popup
            fakeNowMs = 22_000L
            vm.setNavIndex(3)
            assertEquals(null, vm.inspectedExplorerEntity.value)

            // 4. Switching between BLOCK EXPLORER and CORE RELEASES clears active entity and re-arms guard
            fakeNowMs = 22_500L
            vm.inspectExplorerBlock(block)
            assertEquals(ExplorerEntityResult.Block(block), vm.inspectedExplorerEntity.value)
            vm.setIntelHubSubTab(2)
            assertEquals(null, vm.inspectedExplorerEntity.value)
            fakeNowMs = 23_000L
            vm.setIntelHubSubTab(0)
            fakeNowMs = 23_100L
            vm.inspectExplorerBlock(block)
            assertEquals(null, vm.inspectedExplorerEntity.value)
            fakeNowMs = 23_500L
            vm.inspectExplorerBlock(block)
            assertEquals(ExplorerEntityResult.Block(block), vm.inspectedExplorerEntity.value)

            // 5. PoolOps pairing deep link & Stake sub-tab switches clear active Explorer overlay
            vm.receivePoolOpsPairingDeepLink("mintlayeraio://pair-poolops?host=127.0.0.1&port=3000&token=abc")
            assertEquals(null, vm.inspectedExplorerEntity.value)
            assertEquals(2, vm.currentNavIndex.value)
            vm.clearPendingPoolOpsPairUri()

            fakeNowMs = 24_000L
            vm.inspectExplorerBlock(block)
            assertEquals(ExplorerEntityResult.Block(block), vm.inspectedExplorerEntity.value)
            vm.setStakeHubSubTab(0)
            assertEquals(null, vm.inspectedExplorerEntity.value)

            // 6. Global host mounts ExplorerEntityDetailSheet once when LocalGlobalModalsMounted = true
            composeTestRule.setContent {
                MyApplicationTheme {
                    CompositionLocalProvider(LocalGlobalModalsMounted provides true) {
                        StakingAndTxGlobalDialogsHost(viewModel = vm)
                    }
                }
            }
            fakeNowMs = 25_000L
            vm.inspectExplorerBlock(block)
            composeTestRule.waitForIdle()
            assertEquals(
                1,
                composeTestRule.onAllNodesWithTag("explorer_entity_detail_sheet").fetchSemanticsNodes().size
            )
            vm.dismissExplorerEntity()
            composeTestRule.waitForIdle()
            assertEquals(
                0,
                composeTestRule.onAllNodesWithTag("explorer_entity_detail_sheet").fetchSemanticsNodes().size
            )
        } finally {
            vm.closeForTest()
        }
    }
}
