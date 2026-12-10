package com.example

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletScopeMode
import com.example.data.model.projectForScope
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.DropdownOverlayHost
import com.example.ui.components.WalletLiveFlowTrackerCard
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
@Config(sdk = [34], qualifiers = "w320dp-h780dp-xhdpi")
class WalletExchangeTelemetryRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildMockApiClient(routes: Map<String, Pair<Int, String>>): OkHttpClient {
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        return OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    val hit = routes[path]
                    val (code, bodyStr) = when {
                        hit != null -> hit
                        path.endsWith("/chain/tip") -> 200 to """{"block_height": 325000}"""
                        path.endsWith("/delegations") -> 200 to "[]"
                        path.endsWith("/spendable-utxos") -> 404 to "[]"
                        path.endsWith("/all-utxos") -> 404 to "[]"
                        path.contains("/address/") -> 404 to """{"error": "Address not found"}"""
                        else -> 404 to """{"error": "Not found"}"""
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code in 200..299) "OK" else "Not Found")
                        .body(bodyStr.toResponseBody(jsonMediaType))
                        .build()
                }
            )
            .build()
    }

    @Test
    fun `omnibusVaultsMultiInputCexDexHtlcAndBrandAgnosticWatchlistLabelsPopulateExchangeTelemetryAndRenderOn320dp`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        fun validBech32m(hrp: String, seed: Int): String {
            val byteLen = if (hrp == "mtc") 21 else 32
            val payload = ByteArray(byteLen) { idx ->
                if (idx == 0 && hrp == "mtc") 0x00.toByte()
                else ((seed * 41 + idx * 19 + 3) and 0xFF).toByte()
            }
            return MintlayerBech32mCodec.encode(hrp, payload)
        }

        val seedAddr = validBech32m("mtc", 1)
        val unlabeledInput0 = validBech32m("mtc", 2)
        val omnibusVaultInput1 = validBech32m("mtc", 3)
        val batchPeerA = validBech32m("mtc", 11)
        val batchPeerB = validBech32m("mtc", 12)
        val batchPeerC = validBech32m("mtc", 13)
        val htlcCounterparty = validBech32m("mtc", 21)
        val nativeDexOrderId = validBech32m("mordr", 1)
        val createdDexOrderId = validBech32m("mordr", 2)
        val genericWatchlistDepositVault = validBech32m("mtc", 31)
        val tokenId = validBech32m("mmltk", 1)

        val routes = ConcurrentHashMap<String, Pair<Int, String>>()
        routes["/api/v2/address/$seedAddr"] = 200 to """
            {
              "coin_balance": {"atoms": "369980000000000", "decimal": "3699.8"},
              "locked_coin_balance": {"atoms": "0", "decimal": "0"},
              "transaction_history": [
                "tx_omnibus_batch_in",
                "tx_htlc_claim_in",
                "tx_dex_fill_in",
                "tx_dex_create_out",
                "tx_generic_deposit_out"
              ]
            }
        """.trimIndent()
        routes["/api/v2/address/$seedAddr/spendable-utxos"] = 200 to """
            [
              {"utxo": {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "369980000000000", "decimal": "3699.8"}}}}
            ]
        """.trimIndent()
        routes["/api/v2/address/$seedAddr/all-utxos"] = routes["/api/v2/address/$seedAddr/spendable-utxos"]!!

        // Tx 1: Multi-input omnibus batch withdrawal (4 distinct recipients -> auto-detected Omnibus CEX Vault; vault is input #1)
        routes["/api/v2/transaction/tx_omnibus_batch_in"] = 200 to """
            {
              "id": "tx_omnibus_batch_in",
              "confirmations": 42,
              "fee": {"atoms": "10000000000", "decimal": "0.1"},
              "inputs": [
                {"utxo": {"type": "Transfer", "destination": "$unlabeledInput0", "value": {"type": "Coin", "amount": {"atoms": "50000000000000", "decimal": "500"}}}},
                {"utxo": {"type": "Transfer", "destination": "$omnibusVaultInput1", "value": {"type": "Coin", "amount": {"atoms": "500000000000000", "decimal": "5000"}}}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$batchPeerA", "value": {"type": "Coin", "amount": {"atoms": "100000000000000", "decimal": "1000"}}},
                {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "250000000000000", "decimal": "2500"}}},
                {"type": "Transfer", "destination": "$batchPeerB", "value": {"type": "Coin", "amount": {"atoms": "80000000000000", "decimal": "800"}}},
                {"type": "Transfer", "destination": "$batchPeerC", "value": {"type": "Coin", "amount": {"atoms": "119990000000000", "decimal": "1199.9"}}}
              ]
            }
        """.trimIndent()

        // Tx 2: RioSwap HTLC claim settling +1,200 ML into seedAddr
        routes["/api/v2/transaction/tx_htlc_claim_in"] = 200 to """
            {
              "id": "tx_htlc_claim_in",
              "confirmations": 35,
              "fee": {"atoms": "10000000000", "decimal": "0.1"},
              "inputs": [
                {
                  "utxo": {
                    "type": "Htlc",
                    "htlc": {
                      "spend_key": "$seedAddr",
                      "refund_key": "$htlcCounterparty"
                    },
                    "value": {"type": "Coin", "amount": {"atoms": "120010000000000", "decimal": "1200.1"}}
                  }
                }
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "120000000000000", "decimal": "1200"}}}
              ]
            }
        """.trimIndent()

        // Tx 3: Native DEX FillOrder spending MLS-01 TokenV1 UTXO from seedAddr to buy +800 ML Coin
        routes["/api/v2/transaction/tx_dex_fill_in"] = 200 to """
            {
              "id": "tx_dex_fill_in",
              "confirmations": 28,
              "fee": {"atoms": "10000000000", "decimal": "0.1"},
              "inputs": [
                {"utxo": {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "TokenV1", "token_id": "$tokenId", "amount": {"atoms": "32000000", "decimal": "32.0"}}}},
                {"input": {"input_type": "AccountCommand", "command": "FillOrder", "order_id": "$nativeDexOrderId"}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "80000000000000", "decimal": "800"}}}
              ]
            }
        """.trimIndent()

        // Tx 4: Native DEX CreateOrder locking -500 ML Coin from seedAddr with 999.9 ML UTXO change back to seedAddr
        routes["/api/v2/transaction/tx_dex_create_out"] = 200 to """
            {
              "id": "tx_dex_create_out",
              "confirmations": 19,
              "fee": {"atoms": "10000000000", "decimal": "0.1"},
              "inputs": [
                {"utxo": {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "150000000000000", "decimal": "1500"}}}}
              ],
              "outputs": [
                {
                  "type": "CreateOrder",
                  "order_id": "$createdDexOrderId",
                  "give": {"type": "Coin", "amount": {"atoms": "50000000000000", "decimal": "500"}},
                  "ask": {"type": "TokenV1", "token_id": "$tokenId", "amount": {"atoms": "25000000", "decimal": "25.0"}}
                },
                {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "99990000000000", "decimal": "999.9"}}}
              ]
            }
        """.trimIndent()

        // Tx 5: Outgoing -300 ML transfer to genericWatchlistDepositVault (initially unlabeled peer, then labeled EXCHANGE_WALLET with generic name)
        routes["/api/v2/transaction/tx_generic_deposit_out"] = 200 to """
            {
              "id": "tx_generic_deposit_out",
              "confirmations": 11,
              "fee": {"atoms": "10000000000", "decimal": "0.1"},
              "inputs": [
                {"utxo": {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "100000000000000", "decimal": "1000"}}}}
              ],
              "outputs": [
                {"type": "Transfer", "destination": "$genericWatchlistDepositVault", "value": {"type": "Coin", "amount": {"atoms": "30000000000000", "decimal": "300"}}},
                {"type": "Transfer", "destination": "$seedAddr", "value": {"type": "Coin", "amount": {"atoms": "69990000000000", "decimal": "699.9"}}}
              ]
            }
        """.trimIndent()

        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            discoveredVenueDao = db.discoveredVenueDao(),
            scope = scope,
            autoStartSimulation = false,
            httpClientOverride = buildMockApiClient(routes)
        )

        try {
            // 1. Initial live scan: Omnibus batch (+2,500) + RioSwap HTLC (+1,200) + Native DEX FillOrder (+800) = +4,500 ML inflows
            //    Native DEX CreateOrder (-500) = -500 ML outflows (genericWatchlistDepositVault is not labeled yet)
            val initialSummary = repo.getWalletSummary(seedAddr)
            assertEquals(4_500.0, initialSummary.totalReceivedMl, 0.01)
            assertEquals(800.0, initialSummary.totalSentMl, 0.01)
            assertEquals(4_500.0, initialSummary.totalWithdrawnFromExchanges, 0.01)
            assertEquals(500.0, initialSummary.totalDepositedToExchanges, 0.01)
            assertTrue(initialSummary.associatedVenueLabels.contains("Omnibus CEX Vault"))
            assertTrue(initialSummary.associatedVenueLabels.contains(DexAndBridgeVenue.RIOSWAP_HTLC.shortName))
            assertTrue(initialSummary.associatedVenueLabels.contains(DexAndBridgeVenue.NATIVE_DEX.shortName))

            // 2. Brand-agnostic Watchlist EXCHANGE_WALLET label ("Custody Deposit Vault" — no Gate/MEXC/Bitget/BingX keyword)
            //    Must immediately re-attribute cached wallet flows without needing a fresh network call!
            val prevVersion = repo.exchangeAttributionVersion.value
            repo.saveTrackedWallet(
                address = genericWatchlistDepositVault,
                nickname = "Custody Deposit Vault",
                category = WalletLabelType.EXCHANGE_WALLET.name,
                notes = "Primary off-ramp deposit address"
            )
            assertTrue(repo.exchangeAttributionVersion.value > prevVersion)

            val reattributedSummary = repo.getWalletSummary(seedAddr)
            assertEquals(4_500.0, reattributedSummary.totalWithdrawnFromExchanges, 0.01)
            assertEquals(800.0, reattributedSummary.totalDepositedToExchanges, 0.01)
            assertTrue(reattributedSummary.associatedVenueLabels.contains("Custody Deposit Vault"))

            // 3. Single-Address scope projection preserves all verified venue inflows/outflows
            val singleScope = reattributedSummary.projectForScope(WalletScopeMode.SINGLE_ADDRESS)
            assertEquals(4_500.0, singleScope.totalWithdrawnFromExchanges, 0.01)
            assertEquals(800.0, singleScope.totalDepositedToExchanges, 0.01)
            assertTrue(singleScope.associatedVenueLabels.contains("Custody Deposit Vault"))

            // 4. Render on compact 320dp screen and verify non-zero telemetry tiles, venue pills, and zero ellipsis truncation
            composeTestRule.setContent {
                MyApplicationTheme {
                    DropdownOverlayHost {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            WalletLiveFlowTrackerCard(
                                wallet = reattributedSummary,
                                currentPriceUsd = 0.04,
                                isStreaming = false,
                                onSelectCounterpartyWallet = {},
                                onToggleSaveWallet = {}
                            )
                        }
                    }
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNode(
                hasAnyAncestor(hasTestTag("wallet_intel_cex_withdrawals_box")) and hasText("+4,500.00 ML"),
                useUnmergedTree = true
            ).assertExists()
            composeTestRule.onNode(
                hasAnyAncestor(hasTestTag("wallet_intel_cex_deposits_box")) and hasText("-800.00 ML"),
                useUnmergedTree = true
            ).assertExists()
            composeTestRule.onNode(
                hasAnyAncestor(hasTestTag("wallet_intel_net_exchange_flow_box")) and hasText("+3,700.00 ML"),
                useUnmergedTree = true
            ).assertExists()
            composeTestRule.onNodeWithTag("wallet_intel_associated_venues_box", useUnmergedTree = true).assertExists()
            assertTrue(
                composeTestRule.onAllNodesWithText("Custody Deposit Vault", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            )
            assertTrue(
                composeTestRule.onAllNodesWithText("Omnibus CEX Vault", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            )

            // Verify zero truncated ellipsis text nodes anywhere in the rendered Wallet Hub card on 320dp
            fun collectAllStrings(node: androidx.compose.ui.semantics.SemanticsNode): List<String> {
                val own = buildList {
                    if (node.config.contains(SemanticsProperties.Text)) {
                        node.config[SemanticsProperties.Text].forEach { add(it.text) }
                    }
                }
                return own + node.children.flatMap { collectAllStrings(it) }
            }
            val renderedTexts = collectAllStrings(composeTestRule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
            renderedTexts.forEach { txt ->
                val isPrefixHint = txt.contains("Enter a full Mintlayer Mainnet Bech32m identifier")
                if (!isPrefixHint) {
                    assertFalse("Unexpected ellipsis truncation in text: '$txt'", txt.contains("…") || txt.contains("..."))
                }
            }
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
