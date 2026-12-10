package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.WalletSummary
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerApiV2Config
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.UtxoReconciliationStatus
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.theme.MyApplicationTheme
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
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
class MintlayerApiV2ClientReconciliationRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun buildStatefulMockClient(
        handler: (path: String) -> Pair<Int, String>
    ): OkHttpClient {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        return OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val (code, body) = handler(req.url.encodedPath)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code in 200..299) "OK" else "Error")
                        .body(body.toResponseBody(jsonMedia))
                        .build()
                }
            )
            .build()
    }

    @Test
    fun `three-way outpoint reconciliation classifies LockThenTransfer Htlc and ProduceBlockFromStake with zero atom drift`(): Unit = runBlocking {
        val addr = MintlayerBech32mCodec.encode(
            hrp = "mtc",
            payload = ByteArray(21) { idx -> (idx + 1).toByte() }
        )
        // Liquid UTXOs:
        //   tx_liq_1:0 = 120.50000000001 ML = 12050000000001 atoms
        //   blk_rwd_1:0 = 49.49999999999 ML = 4949999999999 atoms
        //   Total Liquid = 170.00000000000 ML = 17000000000000 atoms
        // Locked UTXOs (present in /all-utxos, absent from /spendable-utxos):
        //   tx_lock_1:1 (LockThenTransfer / ForBlockCount 7200) = 500.0 ML = 50000000000000 atoms
        //   tx_htlc_1:0 (Htlc atomic swap) = 250.25 ML = 25025000000000 atoms
        //   blk_stake_1:0 (ProduceBlockFromStake) = 40000.0 ML = 4000000000000000 atoms
        //   Total Locked = 40,750.25 ML = 4075025000000000 atoms
        val routes = mapOf(
            "/api/v2/chain/tip" to (200 to """{"block_height": 318450, "block_id": "0000abc"}"""),
            "/api/v2/address/$addr" to (200 to """
                {
                  "coin_balance": {"atoms": "17000000000000", "decimal": "170"},
                  "locked_coin_balance": {"atoms": "4075025000000000", "decimal": "40750.25"},
                  "transaction_history": ["tx_liq_1", "tx_lock_1", "tx_htlc_1"]
                }
            """.trimIndent()),
            "/api/v2/address/$addr/spendable-utxos" to (200 to """
                [
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_liq_1"}}, "index": 0},
                    "utxo": {
                      "type": "Transfer",
                      "destination": "$addr",
                      "value": {"type": "Coin", "amount": {"atoms": "12050000000001", "decimal": "120.50000000001"}}
                    }
                  },
                  {
                    "outpoint": {"source_id": {"type": "BlockReward", "content": {"block_id": "blk_rwd_1"}}, "index": 0},
                    "utxo": {
                      "type": "Transfer",
                      "destination": "$addr",
                      "value": {"type": "Coin", "amount": {"atoms": "4949999999999", "decimal": "49.49999999999"}}
                    }
                  }
                ]
            """.trimIndent()),
            "/api/v2/address/$addr/all-utxos" to (200 to """
                [
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_liq_1"}}, "index": 0},
                    "utxo": {
                      "type": "Transfer",
                      "destination": "$addr",
                      "value": {"type": "Coin", "amount": {"atoms": "12050000000001", "decimal": "120.50000000001"}}
                    }
                  },
                  {
                    "outpoint": {"source_id": {"type": "BlockReward", "content": {"block_id": "blk_rwd_1"}}, "index": 0},
                    "utxo": {
                      "type": "Transfer",
                      "destination": "$addr",
                      "value": {"type": "Coin", "amount": {"atoms": "4949999999999", "decimal": "49.49999999999"}}
                    }
                  },
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_lock_1"}}, "index": 1},
                    "utxo": {
                      "type": "LockThenTransfer",
                      "destination": "$addr",
                      "lock": {"type": "ForBlockCount", "content": {"count": 7200}},
                      "value": {"type": "Coin", "amount": {"atoms": "50000000000000", "decimal": "500"}}
                    }
                  },
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_htlc_1"}}, "index": 0},
                    "utxo": {
                      "type": "Htlc",
                      "destination": "$addr",
                      "value": {"type": "Coin", "amount": {"atoms": "25025000000000", "decimal": "250.25"}}
                    }
                  },
                  {
                    "outpoint": {"source_id": {"type": "BlockReward", "content": {"block_id": "blk_stake_1"}}, "index": 0},
                    "utxo": {
                      "type": "ProduceBlockFromStake",
                      "destination": "$addr",
                      "value": {"type": "Coin", "amount": {"atoms": "4000000000000000", "decimal": "40000"}}
                    }
                  }
                ]
            """.trimIndent())
        )

        val apiClient = MintlayerApiV2Client(
            config = MintlayerApiV2Config(
                baseUrl = MintlayerNetwork.API_SERVER_V2_BASE,
                enforceStrictBech32mChecksum = true
            ),
            httpClient = buildStatefulMockClient { path -> routes[path] ?: (404 to "{}") }
        )

        val report = apiClient.reconcileAddressAccounting(address = addr, includeChainTip = true)

        assertEquals(UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH, report.status)
        assertTrue(report.isZeroDriftMatch)
        assertTrue(report.utxoCrossChecked)
        assertFalse(report.tipSkewRetried)
        assertEquals(318450L, report.chainTipHeight)

        assertEquals(BigInteger("17000000000000"), report.liquidAtoms)
        assertEquals(BigInteger("4075025000000000"), report.lockedAtoms)
        assertEquals(BigInteger.ZERO, report.liquidDriftAtoms)
        assertEquals(BigInteger.ZERO, report.lockedDriftAtoms)
        assertEquals(170.0, report.liquidBalanceMl, 1e-11)
        assertEquals(40750.25, report.lockedBalanceMl, 1e-9)

        assertEquals(2, report.spendableCoinUtxoCount)
        assertEquals(3, report.lockedCoinUtxoCount)
        assertEquals(1, report.timelockUtxoCount)
        assertEquals(1, report.htlcUtxoCount)
        assertEquals(1, report.stakerLockUtxoCount)

        val lockTypes = report.lockedOutpoints.map { it.lockType }.toSet()
        assertTrue(MintlayerLockType.FOR_BLOCK_COUNT in lockTypes)
        assertTrue(MintlayerLockType.HTLC_CONTRACT in lockTypes)
        assertTrue(MintlayerLockType.POOL_STAKER_LOCK in lockTypes)
        assertEquals(
            7200L,
            report.lockedOutpoints.first { it.lockType == MintlayerLockType.FOR_BLOCK_COUNT }.lockValue
        )
    }

    @Test
    fun `detects mid-block tip skew between spendable-utxos and all-utxos and auto-reconciles atomically`(): Unit = runBlocking {
        val addr = MintlayerBech32mCodec.encode(
            hrp = "mtc",
            payload = ByteArray(21) { idx -> (idx + 11).toByte() }
        )
        val summaryCalls = AtomicInteger(0)
        val spendableCalls = AtomicInteger(0)
        val allCalls = AtomicInteger(0)

        val httpClient = buildStatefulMockClient { path ->
            when (path) {
                "/api/v2/address/$addr" -> {
                    val call = summaryCalls.incrementAndGet()
                    if (call == 1) {
                        // Pre-block summary: 1,000 ML
                        200 to """{"coin_balance": {"atoms": "100000000000000"}, "locked_coin_balance": {"atoms": "0"}, "transaction_history": ["tx_old"]}"""
                    } else {
                        // Post-block atomic re-read: 1,350 ML
                        200 to """{"coin_balance": {"atoms": "135000000000000"}, "locked_coin_balance": {"atoms": "5000000000000"}, "transaction_history": ["tx_new_block", "tx_old"]}"""
                    }
                }
                "/api/v2/address/$addr/spendable-utxos" -> {
                    spendableCalls.incrementAndGet()
                    // Both reads see the newly landed block output tx_new_block:0 (1,350 ML)
                    200 to """
                        [
                          {
                            "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_new_block"}}, "index": 0},
                            "utxo": {"type": "Transfer", "destination": "$addr", "value": {"type": "Coin", "amount": {"atoms": "135000000000000"}}}
                          }
                        ]
                    """.trimIndent()
                }
                "/api/v2/address/$addr/all-utxos" -> {
                    val call = allCalls.incrementAndGet()
                    if (call == 1) {
                        // Stale pre-block snapshot missing tx_new_block:0 -> triggers tip-skew detection!
                        200 to """
                            [
                              {
                                "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_old"}}, "index": 0},
                                "utxo": {"type": "Transfer", "destination": "$addr", "value": {"type": "Coin", "amount": {"atoms": "100000000000000"}}}
                              }
                            ]
                        """.trimIndent()
                    } else {
                        // Consistent post-block snapshot on atomic retry: tx_new_block:0 (1,350 ML) + tx_maturity:1 (50 ML locked)
                        200 to """
                            [
                              {
                                "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_new_block"}}, "index": 0},
                                "utxo": {"type": "Transfer", "destination": "$addr", "value": {"type": "Coin", "amount": {"atoms": "135000000000000"}}}
                              },
                              {
                                "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_maturity"}}, "index": 1},
                                "utxo": {"type": "LockThenTransfer", "destination": "$addr", "lock": {"type": "UntilHeight", "content": {"height": 350000}}, "value": {"type": "Coin", "amount": {"atoms": "5000000000000"}}}
                              }
                            ]
                        """.trimIndent()
                    }
                }
                else -> 404 to "{}"
            }
        }

        val apiClient = MintlayerApiV2Client(
            config = MintlayerApiV2Config(enforceStrictBech32mChecksum = true),
            httpClient = httpClient
        )

        val report = apiClient.reconcileAddressAccounting(addr)

        assertTrue("Must detect tip skew and perform atomic re-read", report.tipSkewRetried)
        assertEquals(UtxoReconciliationStatus.TIP_SKEW_AUTO_RECONCILED, report.status)
        assertEquals(2, summaryCalls.get())
        assertEquals(2, spendableCalls.get())
        assertEquals(2, allCalls.get())
        assertEquals(BigInteger("135000000000000"), report.liquidAtoms)
        assertEquals(BigInteger("5000000000000"), report.lockedAtoms)
        assertTrue(report.isZeroDriftMatch)
    }

    @Test
    fun `resolves lagging summary drift in favor of authoritative UTXO outpoints and scales MLS-01 TokenV1 atoms by number_of_decimals`(): Unit = runBlocking {
        val addr = MintlayerBech32mCodec.encode(
            hrp = "mtc",
            payload = ByteArray(21) { idx -> (idx + 31).toByte() }
        )
        val tokenId = MintlayerBech32mCodec.encode(
            hrp = "mmltk",
            payload = ByteArray(32) { idx -> (idx + 51).toByte() }
        )

        // /address/{addr} summary lags behind UTXO set by 25 ML liquid and 10 ML locked.
        // MLS-01 TokenV1 omits "decimal" and only supplies raw "atoms" with number_of_decimals = 6:
        //   spendable token atoms = 1_500_250_000 -> 1,500.250000
        //   locked token atoms    =   499_750_000 ->   499.750000
        //   total token balance   = 2,000.000000
        val routes = mapOf(
            "/api/v2/address/$addr" to (200 to """
                {
                  "coin_balance": {"atoms": "30000000000000"},
                  "locked_coin_balance": {"atoms": "10000000000000"},
                  "transaction_history": ["tx_1"]
                }
            """.trimIndent()),
            "/api/v2/address/$addr/spendable-utxos" to (200 to """
                [
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_coin_sp"}}, "index": 0},
                    "utxo": {"type": "Transfer", "destination": "$addr", "value": {"type": "Coin", "amount": {"atoms": "32500000000000"}}}
                  },
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_tok_sp"}}, "index": 0},
                    "utxo": {"type": "Transfer", "destination": "$addr", "value": {"type": "TokenV1", "token_id": "$tokenId", "amount": {"atoms": "1500250000"}}}
                  }
                ]
            """.trimIndent()),
            "/api/v2/address/$addr/all-utxos" to (200 to """
                [
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_coin_sp"}}, "index": 0},
                    "utxo": {"type": "Transfer", "destination": "$addr", "value": {"type": "Coin", "amount": {"atoms": "32500000000000"}}}
                  },
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_coin_lk"}}, "index": 1},
                    "utxo": {"type": "LockThenTransfer", "destination": "$addr", "lock": {"type": "UntilTime", "content": {"timestamp": 1800000000}}, "value": {"type": "Coin", "amount": {"atoms": "20000000000000"}}}
                  },
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_tok_sp"}}, "index": 0},
                    "utxo": {"type": "Transfer", "destination": "$addr", "value": {"type": "TokenV1", "token_id": "$tokenId", "amount": {"atoms": "1500250000"}}}
                  },
                  {
                    "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_tok_lk"}}, "index": 1},
                    "utxo": {"type": "LockThenTransfer", "destination": "$addr", "value": {"type": "TokenV1", "token_id": "$tokenId", "amount": {"atoms": "499750000"}}}
                  }
                ]
            """.trimIndent()),
            "/api/v2/token/$tokenId" to (200 to """{"token_ticker": {"string": "MLUSD"}, "number_of_decimals": 6, "is_locked": true}""")
        )

        val apiClient = MintlayerApiV2Client(
            config = MintlayerApiV2Config(enforceStrictBech32mChecksum = true),
            httpClient = buildStatefulMockClient { path -> routes[path] ?: (404 to "{}") }
        )

        val report = apiClient.reconcileAddressAccountingBlocking(addr)

        assertEquals(UtxoReconciliationStatus.UTXO_AUTHORITATIVE_RESOLVED, report.status)
        assertFalse(report.isZeroDriftMatch)
        assertEquals(BigInteger("32500000000000"), report.liquidAtoms)
        assertEquals(BigInteger("20000000000000"), report.lockedAtoms)
        assertEquals(BigInteger("2500000000000"), report.liquidDriftAtoms)
        assertEquals(BigInteger("10000000000000"), report.lockedDriftAtoms)

        assertEquals(1, report.mls01Tokens.size)
        val token = report.mls01Tokens.single()
        assertEquals("MLUSD", token.symbol)
        assertEquals(1500.25, token.spendableBalance, 1e-6)
        assertEquals(499.75, token.lockedBalance, 1e-6)
        assertEquals(2000.0, token.totalBalance, 1e-6)
    }

    @Test
    fun `enforces Mainnet-only Bech32m guard retries transient HTTP 429-503 aggregates HD cluster atoms and renders reconciliation banner`(): Unit = runBlocking {
        val addrA = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { (it + 71).toByte() })
        val addrB = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { (it + 91).toByte() })
        val testnetAddr = MintlayerBech32mCodec.encode("tmt", ByteArray(21) { (it + 15).toByte() })
        val badChecksumAddr = addrA.dropLast(1) + if (addrA.last() == 'q') 'p' else 'q'

        val attemptsPerPath = ConcurrentHashMap<String, AtomicInteger>()
        val httpClient = buildStatefulMockClient { path ->
            val count = attemptsPerPath.computeIfAbsent(path) { AtomicInteger(0) }.incrementAndGet()
            // Inject transient HTTP 429 on first call to addrA summary and HTTP 503 on first call to addrB all-utxos
            if (path == "/api/v2/address/$addrA" && count == 1) {
                return@buildStatefulMockClient 429 to """{"error": "rate limited"}"""
            }
            if (path == "/api/v2/address/$addrB/all-utxos" && count == 1) {
                return@buildStatefulMockClient 503 to """{"error": "temporary overload"}"""
            }
            when (path) {
                "/api/v2/address/$addrA" -> 200 to """{"coin_balance": {"atoms": "40000000000000"}, "locked_coin_balance": {"atoms": "0"}, "transaction_history": []}"""
                "/api/v2/address/$addrA/spendable-utxos" -> 200 to """[{"outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_a"}}, "index": 0}, "utxo": {"type": "Transfer", "destination": "$addrA", "value": {"type": "Coin", "amount": {"atoms": "40000000000000"}}}}]"""
                "/api/v2/address/$addrA/all-utxos" -> 200 to """[{"outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_a"}}, "index": 0}, "utxo": {"type": "Transfer", "destination": "$addrA", "value": {"type": "Coin", "amount": {"atoms": "40000000000000"}}}}]"""

                "/api/v2/address/$addrB" -> 200 to """{"coin_balance": {"atoms": "60000000000000"}, "locked_coin_balance": {"atoms": "15000000000000"}, "transaction_history": []}"""
                "/api/v2/address/$addrB/spendable-utxos" -> 200 to """[{"outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_b1"}}, "index": 0}, "utxo": {"type": "Transfer", "destination": "$addrB", "value": {"type": "Coin", "amount": {"atoms": "60000000000000"}}}}]"""
                "/api/v2/address/$addrB/all-utxos" -> 200 to """[
                    {"outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_b1"}}, "index": 0}, "utxo": {"type": "Transfer", "destination": "$addrB", "value": {"type": "Coin", "amount": {"atoms": "60000000000000"}}}},
                    {"outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "tx_b2"}}, "index": 1}, "utxo": {"type": "Htlc", "destination": "$addrB", "value": {"type": "Coin", "amount": {"atoms": "15000000000000"}}}}
                ]"""
                else -> 404 to "{}"
            }
        }

        val apiClient = MintlayerApiV2Client(
            config = MintlayerApiV2Config(
                maxRetries = 2,
                baseRetryDelayMs = 5L,
                enforceStrictBech32mChecksum = true
            ),
            httpClient = httpClient
        )

        // 1. Testnet & bad BIP-350 checksum rejected upfront with zero network calls
        val testnetRep = apiClient.reconcileAddressAccounting(testnetAddr)
        assertEquals(UtxoReconciliationStatus.REJECTED_NON_MAINNET_OR_MALFORMED, testnetRep.status)
        assertFalse(attemptsPerPath.containsKey("/api/v2/address/$testnetAddr"))

        val badChecksumRep = apiClient.reconcileAddressAccounting(badChecksumAddr)
        assertEquals(UtxoReconciliationStatus.REJECTED_NON_MAINNET_OR_MALFORMED, badChecksumRep.status)
        assertFalse(attemptsPerPath.containsKey("/api/v2/address/$badChecksumAddr"))

        // 2. Parallel cluster reconciliation recovers from 429/503 and sums exact atoms across addresses
        val cluster = apiClient.reconcileClusterAccounting(listOf(addrA, addrB))
        assertTrue(cluster.allUtxoEndpointsVerified)
        assertTrue(cluster.isZeroDriftCluster)
        assertEquals(BigInteger("100000000000000"), cluster.totalLiquidAtoms) // 1,000 ML
        assertEquals(BigInteger("15000000000000"), cluster.totalLockedAtoms) // 150 ML
        assertEquals(2, cluster.spendableCoinUtxoCount)
        assertEquals(1, cluster.lockedCoinUtxoCount)
        assertEquals(1, cluster.htlcUtxoCount)

        // 3. Verify WalletLiveFlowTrackerCard displays wallet_utxo_reconciliation_banner cleanly
        val walletSummary = WalletSummary(
            address = addrA,
            nickname = "Verified UTXO Accounting Wallet",
            liquidBalanceMl = cluster.totalLiquidMl,
            stakedBalanceMl = 0.0,
            lockedBalanceMl = cluster.totalLockedMl,
            totalControlledMl = cluster.totalLiquidMl + cluster.totalLockedMl,
            spendableUtxoCount = cluster.spendableCoinUtxoCount,
            lockedUtxoCount = cluster.lockedCoinUtxoCount,
            timelockUtxoCount = cluster.timelockUtxoCount,
            htlcUtxoCount = cluster.htlcUtxoCount,
            utxoCrossChecked = cluster.allUtxoEndpointsVerified,
            utxoZeroAtomDrift = cluster.isZeroDriftCluster,
            utxoReconciliationBadge = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH.badgeLabel,
            isAuthoritativeLiveScan = true
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    WalletLiveFlowTrackerCard(
                        wallet = walletSummary,
                        currentPriceUsd = 0.01,
                        isStreaming = false,
                        onSelectCounterpartyWallet = {},
                        onToggleSaveWallet = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wallet_utxo_reconciliation_banner")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("EXACT UTXO MATCH • 0 ATOM DRIFT", substring = true)
            .assertTextContains("2 Spendable • 1 Locked • 1 HTLC", substring = true)
        Unit
    }

    @Test
    fun `embeds spendable coin and token UTXOs in reconciliation report and honors Retry-After on HTTP 429`(): Unit = runBlocking {
        val addr = MintlayerBech32mCodec.encode("mtc", ByteArray(21) { (it + 33).toByte() })
        val tokenId = "mmltk1qtestembeddedtoken0000000000000000000001"
        val attempts = AtomicInteger(0)
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        val httpClient = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    if (path == "/api/v2/address/$addr" && attempts.incrementAndGet() == 1) {
                        return@Interceptor Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(429)
                            .message("Too Many Requests")
                            .header("Retry-After", "1")
                            .body("""{"error": "rate limited"}""".toResponseBody(jsonMedia))
                            .build()
                    }
                    val (code, body) = when (path) {
                        "/api/v2/address/$addr" -> 200 to """{"coin_balance":{"atoms":"5000000000000"},"locked_coin_balance":{"atoms":"0"},"transaction_history":["tx_e1"]}"""
                        "/api/v2/address/$addr/spendable-utxos",
                        "/api/v2/address/$addr/all-utxos" -> 200 to """
                            [
                              {
                                "outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"tx_e1"}},"index":0},
                                "utxo":{"type":"Transfer","destination":"$addr","value":{"type":"Coin","amount":{"atoms":"5000000000000"}}}
                              },
                              {
                                "outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"tx_e1"}},"index":1},
                                "utxo":{"type":"Transfer","destination":"$addr","value":{"type":"TokenV1","token_id":"$tokenId","amount":{"atoms":"2500","decimal":"25"}}}
                              }
                            ]
                        """.trimIndent()
                        "/api/v2/token/$tokenId" -> 200 to """{"token_ticker":{"string":"TKN"},"number_of_decimals":2}"""
                        else -> 404 to "{}"
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(if (code in 200..299) "OK" else "Error")
                        .body(body.toResponseBody(jsonMedia))
                        .build()
                }
            )
            .build()

        val apiClient = MintlayerApiV2Client(
            config = MintlayerApiV2Config(maxRetries = 2, baseRetryDelayMs = 5L),
            httpClient = httpClient
        )

        val startMs = System.currentTimeMillis()
        val report = apiClient.reconcileAddressAccounting(addr)
        val elapsedMs = System.currentTimeMillis() - startMs

        assertTrue("HTTP 429 with Retry-After: 1 must honor backoff delay (elapsed=${elapsedMs}ms)", elapsedMs >= 800L)
        assertEquals(2, attempts.get())
        assertTrue(report.hasEmbeddedSpendableUtxos)
        assertEquals(1, report.spendableOutpoints.size)
        assertEquals(2, report.spendableAllOutpoints.size)
        assertTrue(report.spendableAllOutpoints.any { it.isTokenV1 && it.tokenId == tokenId })
        assertTrue(report.spendableAllOutpoints.any { !it.isTokenV1 && it.coinAtoms == BigInteger("5000000000000") })
    }
}
