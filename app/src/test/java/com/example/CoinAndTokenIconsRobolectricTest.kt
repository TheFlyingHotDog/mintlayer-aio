package com.example

import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.remote.MintlayerApiV2Client
import com.example.ui.components.CoinOrTokenIcon
import com.example.ui.components.TokenTickerIconStack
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
    fun `coin and MLS-01 token icons render cleanly with accessible labels and medallion fallbacks`() {
        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    CoinOrTokenIcon(
                        symbol = "ML",
                        testTag = "icon_ml_coin"
                    )
                    CoinOrTokenIcon(
                        symbol = "USDT",
                        testTag = "icon_usdt_token"
                    )
                    CoinOrTokenIcon(
                        symbol = "BTC",
                        testTag = "icon_btc_coin"
                    )
                    CoinOrTokenIcon(
                        symbol = "HASHLOCK",
                        testTag = "icon_hashlock"
                    )
                    CoinOrTokenIcon(
                        symbol = "GOLD",
                        tokenId = goldTokenId,
                        iconUrl = "https://w3s.link/ipfs/QmGoldLogoCid12345/gold_emblem.svg",
                        testTag = "icon_gold_token"
                    )
                    CoinOrTokenIcon(
                        symbol = "OHFORF",
                        tokenId = ohforfTokenId,
                        iconUrl = "",
                        testTag = "icon_ohforf_token"
                    )
                    TokenTickerIconStack(
                        tokens = listOf(
                            Triple("GOLD", goldTokenId, "https://w3s.link/ipfs/QmGoldLogoCid12345/gold_emblem.svg"),
                            Triple("OHFORF", ohforfTokenId, "")
                        ),
                        modifier = Modifier.testTag("icon_mls01_stack")
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("icon_ml_coin", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML coin icon")
        composeTestRule.onNodeWithTag("icon_usdt_token", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("USDT token icon")
        composeTestRule.onNodeWithTag("icon_btc_coin", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("BTC coin icon")
        composeTestRule.onNodeWithTag("icon_hashlock", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("HTLC hashlock icon")
        composeTestRule.onNodeWithTag("icon_gold_token", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("GOLD token icon")
        composeTestRule.onNodeWithTag("icon_ohforf_token", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("OHFORF token icon")
        composeTestRule.onNodeWithTag("icon_mls01_stack", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun `adaptive launcher icon layers and official Mintlayer coin emblem resolve cleanly`() {
        val context = RuntimeEnvironment.getApplication()

        val launcher = ContextCompat.getDrawable(context, R.mipmap.ic_launcher)
        val launcherRound = ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round)
        val fgBitmap = ContextCompat.getDrawable(context, R.drawable.ic_mintlayer_aio_fg)
        val widgetBadge = ContextCompat.getDrawable(context, R.drawable.ic_mintlayer_aio_badge)
        val officialCoinVector = ContextCompat.getDrawable(context, R.drawable.ic_mintlayer_coin_official)
        val widgetBg = ContextCompat.getDrawable(context, R.drawable.widget_mintlayer_bg)
        val monoVector = ContextCompat.getDrawable(context, R.drawable.ic_launcher_monochrome)

        assertTrue("ic_launcher should resolve as AdaptiveIconDrawable on API 36", launcher is AdaptiveIconDrawable)
        assertTrue("ic_launcher_round should resolve as AdaptiveIconDrawable on API 36", launcherRound is AdaptiveIconDrawable)
        val adaptive = launcher as AdaptiveIconDrawable
        assertNotNull("Adaptive background drawable must be non-null", adaptive.background)
        assertNotNull("Adaptive foreground drawable must be non-null", adaptive.foreground)
        assertNotNull("Adaptive monochrome drawable must be non-null", adaptive.monochrome)
        assertNotNull("ic_mintlayer_aio_fg must load", fgBitmap)
        assertTrue("ic_mintlayer_aio_fg intrinsic width must be > 0", (fgBitmap?.intrinsicWidth ?: 0) > 0)
        assertNotNull("ic_mintlayer_aio_badge must load", widgetBadge)
        assertTrue("ic_mintlayer_aio_badge intrinsic width must be > 0", (widgetBadge?.intrinsicWidth ?: 0) > 0)
        assertNotNull("ic_mintlayer_coin_official must load", officialCoinVector)
        assertNotNull("widget_mintlayer_bg must load", widgetBg)
        assertNotNull("ic_launcher_monochrome vector must load", monoVector)
        assertTrue("ic_launcher_monochrome intrinsic width must be > 0", (monoVector?.intrinsicWidth ?: 0) > 0)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column {
                    CoinOrTokenIcon(symbol = "ML", size = 16.dp, testTag = "ml_official_16")
                    CoinOrTokenIcon(symbol = "ML", size = 24.dp, testTag = "ml_official_24")
                    CoinOrTokenIcon(symbol = "MINTLAYER", size = 32.dp, testTag = "ml_official_32")
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ml_official_16", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML coin icon")
        composeTestRule.onNodeWithTag("ml_official_24", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML coin icon")
        composeTestRule.onNodeWithTag("ml_official_32", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("ML coin icon")
    }
}
