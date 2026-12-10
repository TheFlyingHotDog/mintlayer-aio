package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.Mls01TokenBalance
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.data.remote.MintlayerApiV2Client
import com.example.ui.components.BtcMlAtomicSwapRadarCard
import com.example.ui.components.TradeCard
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.components.WithdrawalFlowCard
import com.example.ui.theme.MyApplicationTheme
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoinAndTokenIconsRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val goldTokenId = "mmltk1l7h5rvapzs69wtp46d7zrltdtuas76eqdv7un5jpvlt5pywpagpqellc9n"
    private val ohforfTokenId = "mmltk18e0xfgmw3sn4s8vqu0ypjsnlv2fhnm6ye4zcazwqpr9dujrrdf6qjyhh0e"
    private val fkuTokenId = "mmltk1rch870scvx0pa9ymkftj28jusqx2r8llxnfl20y06e6exalxuhkqv2arc2"
    private val hexTokenId = "mmltk1hextesttokenid000000000000000000000000000000000000000000"

    @Test
    fun `resolveTokenMetadataBlocking resolves IPFS metadata_uri logo_uri with gateway fallback and caches negative HTML or blank URIs`(): Unit = runBlocking {
        val fkuHtmlHits = AtomicInteger(0)
        val hexUrlAscii = "https://cdn.mintlayer-assets.example/tokens/mlrwa.svg"
        val hexUrlEncoded = hexUrlAscii.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val host = req.url.host
                    val pathWithQuery = req.url.encodedPath + (req.url.encodedQuery?.let { "?$it" } ?: "")

                    val (code, contentType, body) = when {
                        pathWithQuery == "/api/v2/token/$goldTokenId" -> Triple(
                            200,
                            "application/json",
                            """
                            {
                              "token_id": "$goldTokenId",
                              "token_ticker": {"string": "GOLD"},
                              "number_of_decimals": 18,
                              "is_locked": true,
                              "metadata_uri": {
                                "string": "https://ipfs.io/ipfs/QmPkDm7gMh2iw63myJi9vi9ZfgzQ3jEXuuT25sXMJx2rrs?filename=METADATA_URI.json",
                                "hex": ""
                              }
                            }
                            """.trimIndent()
                        )
                        host == "ipfs.io" && pathWithQuery.startsWith("/ipfs/QmPkDm7g") -> Triple(
                            429,
                            "text/plain",
                            "Too Many Requests"
                        )
                        (host == "w3s.link" || host == "dweb.link") && pathWithQuery.startsWith("/ipfs/QmPkDm7g") -> Triple(
                            200,
                            "application/json",
                            """
                            {
                              "name": "Mintlayer Gold",
                              "logo_uri": "ipfs://QmGoldLogoCid12345/gold_emblem.svg"
                            }
                            """.trimIndent()
                        )
                        pathWithQuery == "/api/v2/token/$ohforfTokenId" -> Triple(
                            200,
                            "application/json",
                            """
                            {
                              "token_id": "$ohforfTokenId",
                              "token_ticker": {"string": "OHFORF"},
                              "number_of_decimals": 6,
                              "metadata_uri": {"string": "", "hex": ""}
                            }
                            """.trimIndent()
                        )
                        pathWithQuery == "/api/v2/token/$fkuTokenId" -> Triple(
                            200,
                            "application/json",
                            """
                            {
                              "token_id": "$fkuTokenId",
                              "token_ticker": {"string": "FKU"},
                              "number_of_decimals": 11,
                              "metadata_uri": {"string": "https://www.example.com/caonidaye.html", "hex": ""}
                            }
                            """.trimIndent()
                        )
                        host == "www.example.com" -> {
                            fkuHtmlHits.incrementAndGet()
                            Triple(200, "text/html", "<!doctype html><html><body>placeholder</body></html>")
                        }
                        pathWithQuery == "/api/v2/token/$hexTokenId" -> Triple(
                            200,
                            "application/json",
                            """
                            {
                              "token_id": "$hexTokenId",
                              "token_ticker": {"string": "MLRWA"},
                              "number_of_decimals": 8,
                              "metadata_uri": {"string": "", "hex": "$hexUrlEncoded"}
                            }
                            """.trimIndent()
                        )
                        else -> Triple(404, "application/json", """{"error":"not found"}""")
                    }

                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code in 200..299) "OK" else "Error")
                        .header("Content-Type", contentType)
                        .body(body.toResponseBody(contentType.toMediaType()))
                        .build()
                }
            )
            .build()

        val client = MintlayerApiV2Client(httpClient = mockHttp)

        // 1. GOLD resolves IPFS JSON manifest via w3s.link and normalizes ipfs:// logo_uri
        val goldMeta = client.resolveTokenMetadata(goldTokenId)
        assertEquals("GOLD", goldMeta.symbol)
        assertEquals(18, goldMeta.numberOfDecimals)
        assertEquals("https://w3s.link/ipfs/QmGoldLogoCid12345/gold_emblem.svg", goldMeta.iconUrl)

        // 2. OHFORF has empty metadata_uri -> empty iconUrl (triggers styled ticker medallion fallback)
        val ohforfMeta = client.resolveTokenMetadata(ohforfTokenId)
        assertEquals("OHFORF", ohforfMeta.symbol)
        assertEquals("", ohforfMeta.iconUrl)

        // 3. FKU has .html metadata_uri -> rejected immediately with 0 HTML downloads and empty iconUrl
        val fkuMeta = client.resolveTokenMetadata(fkuTokenId)
        assertEquals("FKU", fkuMeta.symbol)
        assertEquals("", fkuMeta.iconUrl)
        assertEquals(0, fkuHtmlHits.get())

        // 4. Hex-only metadata_uri with direct .svg extension resolves directly
        val hexMeta = client.resolveTokenMetadata(hexTokenId)
        assertEquals("MLRWA", hexMeta.symbol)
        assertEquals(hexUrlAscii, hexMeta.iconUrl)
    }

    @Test
    fun `coin and MLS-01 token icons render cleanly across Radar DEX HTLC Trade Flow and Wallet cards`() {
        val sampleAddr = MintlayerBech32mCodec.encode(
            hrp = "mtc",
            payload = ByteArray(21) { idx -> (idx + 2).toByte() }
        )
        val destAddr = MintlayerBech32mCodec.encode(
            hrp = "mtc",
            payload = ByteArray(21) { idx -> (idx + 9).toByte() }
        )

        val dexOrder = AtomicSwapOrder(
            id = "order_gold_1",
            orderIdBech32 = "mordr1goldsampleorder1",
            direction = "GOLD \u2192 ML",
            mlAmount = 80_000.0,
            htlcState = "OPEN ON-CHAIN ORDER",
            makerWallet = sampleAddr,
            makerLabel = WalletLabelType.RETAIL,
            giveAssetSymbol = "GOLD",
            giveTokenId = goldTokenId,
            giveAmount = 40_000_000.0,
            askAssetSymbol = "ML",
            askAmount = 80_000.0,
            askedMlAmount = 80_000.0,
            counterTokenSymbol = "GOLD",
            counterTokenId = goldTokenId,
            counterTokenDecimals = 18,
            counterTokenAmount = 40_000_000.0,
            impliedMlPerToken = 0.002,
            giveIconUrl = "https://w3s.link/ipfs/QmGoldLogoCid12345/gold_emblem.svg",
            counterTokenIconUrl = "https://w3s.link/ipfs/QmGoldLogoCid12345/gold_emblem.svg"
        )

        val realHtlc = AtomicSwapOrder(
            id = "htlc_ml_1",
            orderIdBech32 = "tx_htlc_sample:0",
            direction = "HTLC ESCROW (ML)",
            mlAmount = 1_250.0,
            htlcState = "ACTIVE ON-CHAIN HTLC",
            makerWallet = sampleAddr,
            makerLabel = WalletLabelType.RETAIL,
            giveAssetSymbol = "ML",
            giveAmount = 1_250.0,
            askAssetSymbol = "HASHLOCK",
            lockedMlAmount = 1_250.0,
            isRealHtlcContract = true,
            htlcSecretHash = "aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899",
            htlcSpendDestination = destAddr,
            htlcRefundDestination = sampleAddr,
            htlcTimelockSummary = "720 blocks relative timelock"
        )

        val sampleTrade = Trade(
            id = "trd_icon_1",
            timestamp = System.currentTimeMillis(),
            exchange = ExchangeType.MEXC,
            type = TradeType.BUY,
            price = 0.0152,
            amount = 25_000.0,
            totalUsd = 380.0,
            makerTakerWallet = "MEXC Spot Orderbook",
            txHash = "mexc_fill_1"
        )

        val sampleFlow = ExchangeFlow(
            id = "flw_icon_1",
            timestamp = System.currentTimeMillis(),
            flowType = FlowType.WITHDRAWAL,
            exchange = null,
            sourceAddress = sampleAddr,
            destinationAddress = destAddr,
            amount = 14_500.0,
            totalUsd = 220.4,
            txHash = "tx_mainnet_flow_1"
        )

        val sampleWallet = WalletSummary(
            address = sampleAddr,
            liquidBalanceMl = 12_500.0,
            lockedBalanceMl = 500.0,
            stakedBalanceMl = 40_000.0,
            totalControlledMl = 53_000.0,
            utxoCrossChecked = true,
            spendableUtxoCount = 3,
            lockedUtxoCount = 1,
            mls01Tokens = listOf(
                Mls01TokenBalance(
                    tokenId = goldTokenId,
                    symbol = "GOLD",
                    spendableBalance = 1500.25,
                    lockedBalance = 0.0,
                    iconUrl = "https://w3s.link/ipfs/QmGoldLogoCid12345/gold_emblem.svg"
                ),
                Mls01TokenBalance(
                    tokenId = ohforfTokenId,
                    symbol = "OHFORF",
                    spendableBalance = 820.0,
                    lockedBalance = 0.0,
                    iconUrl = ""
                )
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TradeCard(
                        trade = sampleTrade,
                        isSaved = false,
                        onInspectWallet = {},
                        onToggleSaveWallet = {}
                    )
                    WithdrawalFlowCard(
                        flow = sampleFlow,
                        isSaved = false,
                        onInspectWallet = {},
                        onToggleSaveWallet = {}
                    )
                    BtcMlAtomicSwapRadarCard(
                        orders = listOf(dexOrder, realHtlc),
                        spotPriceUsd = 0.0152,
                        onInspectWallet = {}
                    )
                    WalletLiveFlowTrackerCard(
                        wallet = sampleWallet,
                        currentPriceUsd = 0.0152,
                        isStreaming = false,
                        onSelectCounterpartyWallet = {},
                        onToggleSaveWallet = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // TradeCard & WithdrawalFlowCard icons
        composeTestRule.onNodeWithTag("trade_pair_icon_trd_icon_1", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML and USDT pair icons")
        composeTestRule.onNodeWithTag("flow_ml_icon_flw_icon_1", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML coin icon")

        // DEX & HTLC Swap Radar KPI icons + row icons
        composeTestRule.onNodeWithTag("kpi_locked_ml_icon", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("kpi_asked_ml_icon", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("kpi_mls01_token_icons", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("dex_order_pair_icon_order_gold_1", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("GOLD and ML pair icons")
        composeTestRule.onNodeWithTag("htlc_asset_icon_htlc_ml_1", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML coin icon")

        // Wallet total controlled ML icon + MLS-01 token icons (both live iconUrl & fallback ticker emblem)
        composeTestRule.onNodeWithTag("wallet_total_ml_icon", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML coin icon")
        composeTestRule.onNodeWithTag("wallet_total_controlled_amount")
            .assertTextContains("53,000.00 ML")
        composeTestRule.onNodeWithTag("wallet_mls01_token_icon_0", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("GOLD token icon")
        composeTestRule.onNodeWithTag("wallet_mls01_token_icon_1", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertContentDescriptionEquals("OHFORF token icon")
    }
}
