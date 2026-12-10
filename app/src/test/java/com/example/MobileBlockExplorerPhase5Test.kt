package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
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
}
