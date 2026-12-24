package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.Bech32mDisplayMode
import com.example.data.model.Bech32mValidationStatus
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.Mls01TokenBalance
import com.example.data.model.formatBech32mIdentifier
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerApiV2Config
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerOutpoint
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.ParsedApiListingResult
import com.example.data.remote.PreviousAddressSyncHint
import com.example.data.remote.UtxoReconciliationStatus
import com.example.data.repository.MintlayerRepository
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsCoreUpgradeReadiness
import com.example.wallet.BridgeDirection
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.DexAssetDescriptor
import com.example.wallet.ExplorerEntityResult
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerBridgeOrchestrator
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerDexTransactionBuilder
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.MobileBlockExplorerEngine
import com.example.wallet.NativeMintlayerCryptoEngine
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.OrderActionInputSpec
import com.example.wallet.OrderAdditionalInfoSpec
import com.example.wallet.SendAssetRequest
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableLockEncodingKind
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletDelegationPosition
import com.example.wallet.WalletDexLockedOrder
import com.example.wallet.WalletHdIndexerPort
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletHtlcPosition
import com.example.wallet.WalletIndexerTransientException
import com.example.wallet.WalletTransactionHistoryEngine
import com.example.wallet.WalletTxConfirmationStatus
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Comprehensive Mintlayer Core v1.5.0 compatibility audit & regression test suite covering:
 *  1. API v2 `capped_listing_response` (`{ "items": [...], "truncated": true }` vs `[...]`) across
 *     `/spendable-utxos`, `/all-utxos`, `/address/{addr}/delegations`, `/pool/{pool_id}/delegations`,
 *     `/address/{addr}` (`truncated: true`), and `/order-book/{ask}/{give}`.
 *  2. HTTP `503 CatchupInProgress` & `429 Too Many Requests` safety (never treated as empty/unused
 *     zero-balance address; preserves HD gap scanning and cached balances).
 *  3. HTTP `503 Feerate estimation is unavailable` fast fallback on `/feerate`.
 *  4. Generic `"Transaction submission failed"` on `POST /api/v2/transaction` triggering
 *     `GET /api/v2/transaction/{expectedTxId}` mempool/chain probe.
 *  5. `confirmations` string `"0"`, numeric, and `null` parsing across history & surveillance flows.
 *  6. Mainnet block `806,500` consensus tightening (`ZeroTokenTransferForbidden`), PSBT strict
 *     per-input vector validation, RFC 3339 zero-padded `UntilTime` formatting, offset cap
 *     `<= 1,000,000`, zero `Origin` header, and forward-compatible PoolOps v1.5.0 health fields.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoreV150CompatibilityAuditTest {

    private val testMnemonic =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    private fun testBech32m(hrp: String, byteLen: Int, seed: Int): String {
        val payload = ByteArray(byteLen) { idx ->
            if (idx == 0 && (hrp == "mtc" || hrp == "mmtc")) 0x00.toByte()
            else ((seed * 37 + idx * 19 + 7) and 0xFF).toByte()
        }
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun buildMockHttpClient(
        onRequest: (Request) -> Pair<Int, String>
    ): OkHttpClient {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        return OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val (code, body) = onRequest(req)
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

    private fun buildTestApiClient(
        maxRetries: Int = 1,
        onRequest: (Request) -> Pair<Int, String>
    ): MintlayerApiV2Client = MintlayerApiV2Client(
        config = MintlayerApiV2Config(
            maxRetries = maxRetries,
            baseRetryDelayMs = 1L,
            rateLimitRetryDelayMs = 1L
        ),
        httpClient = buildMockHttpClient(onRequest)
    )

    private fun fakeCryptoEngine(): MintlayerCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = digest.copyOf(),
                accountPubKeyBlob = digest.copyOf(),
                primaryReceiveAddress = testBech32m("mtc", 21, 1)
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            testBech32m("mtc", 21, 10 + index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            testBech32m("mtc", 21, 500 + index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 280L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "ab".repeat(32),
            signedTxHex = "01020304",
            estimatedSizeBytes = 280L
        )
    }

    // =========================================================================
    // 1. API v2 CAPPED LISTING RESPONSES ({ "items": [...], "truncated": true })
    // =========================================================================

    @Test
    fun parsePossiblyTruncatedJsonArray_handlesBareArrayAndV150TruncatedObjectWithoutCrashing() {
        val bare = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray("""[{"id":1},{"id":2}]""")
        assertNotNull(bare)
        assertEquals(2, bare!!.items.length())
        assertFalse(bare.isTruncated)

        val capped = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(
            """{"items":[{"id":10},{"id":11}],"truncated":true}"""
        )
        assertNotNull(capped)
        assertEquals(2, capped!!.items.length())
        assertTrue(capped.isTruncated)

        val uncappedObj = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(
            """{"items":[{"id":99}],"truncated":false}"""
        )
        assertNotNull(uncappedObj)
        assertEquals(1, uncappedObj!!.items.length())
        assertFalse(uncappedObj.isTruncated)

        // Defensive sole-JSONArray fallback when a capped object carries `"truncated"` with an unexpected array key
        val altKeyCapped = MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(
            """{"rows":[{"id":77}],"truncated":true}"""
        )
        assertNotNull(altKeyCapped)
        assertEquals(1, altKeyCapped!!.items.length())
        assertTrue(altKeyCapped.isTruncated)

        assertNull(MintlayerApiV2Client.parsePossiblyTruncatedJsonArray("not-json-at-all"))
        assertNull(MintlayerApiV2Client.parsePossiblyTruncatedJsonArray(""))
        assertNull(MintlayerApiV2Client.parsePossiblyTruncatedJsonArray("""{"error":"unexpected"}"""))
    }

    @Test
    fun reconcileAddressAccounting_handlesTruncatedSpendableAndAllUtxosPreservingSummaryTotals() = runTest {
        val addr = testBech32m("mtc", 21, 1)
        val tokenId = testBech32m("mmltk", 32, 2)
        val utxoCalls = AtomicInteger(0)
        val client = buildTestApiClient { req ->
            // Verify Core v1.5.0 cross-origin guard: no Origin header is ever attached
            assertNull("API v2 requests must never send Origin header", req.header("Origin"))
            when (req.url.encodedPath) {
                "/api/v2/address/$addr" -> 200 to """
                    {
                      "coin_balance": {"atoms": "50000000000000", "decimal": "500.0"},
                      "locked_coin_balance": {"atoms": "20000000000000", "decimal": "200.0"},
                      "transaction_history": ["${"11".repeat(32)}", "${"22".repeat(32)}"],
                      "truncated": true,
                      "tokens": [
                        {"token_id": "$tokenId", "symbol": "TKN", "amount": {"decimal": "75.5"}}
                      ]
                    }
                """.trimIndent()
                "/api/v2/address/$addr/spendable-utxos" -> {
                    utxoCalls.incrementAndGet()
                    200 to """
                        {
                          "items": [
                            {
                              "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "${"aa".repeat(32)}"}}, "index": 0},
                              "utxo": {
                                "type": "Transfer",
                                "destination": "$addr",
                                "value": {"type": "Coin", "amount": {"atoms": "10000000000000", "decimal": "100.0"}}
                              }
                            }
                          ],
                          "truncated": true
                        }
                    """.trimIndent()
                }
                "/api/v2/address/$addr/all-utxos" -> {
                    utxoCalls.incrementAndGet()
                    200 to """
                        {
                          "items": [
                            {
                              "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "${"aa".repeat(32)}"}}, "index": 0},
                              "utxo": {
                                "type": "Transfer",
                                "destination": "$addr",
                                "value": {"type": "Coin", "amount": {"atoms": "10000000000000", "decimal": "100.0"}}
                              }
                            },
                            {
                              "outpoint": {"source_id": {"type": "Transaction", "content": {"tx_id": "${"bb".repeat(32)}"}}, "index": 1},
                              "utxo": {
                                "type": "LockThenTransfer",
                                "destination": "$addr",
                                "lock": {"type": "ForBlockCount", "content": 7200},
                                "value": {"type": "Coin", "amount": {"atoms": "5000000000000", "decimal": "50.0"}}
                              }
                            }
                          ],
                          "truncated": true
                        }
                    """.trimIndent()
                }
                "/api/v2/token/$tokenId" -> 200 to """
                    {"token_ticker":{"string":"TKN"},"number_of_decimals":6}
                """.trimIndent()
                else -> 404 to """{"error":"not found"}"""
            }
        }

        val report = client.reconcileAddressAccounting(addr)
        assertTrue("Truncated response must succeed without JSONException", report.succeeded)
        assertTrue(report.isTransactionHistoryTruncated)
        assertTrue(report.isSpendableUtxosTruncated)
        assertTrue(report.isAllUtxosTruncated)
        assertTrue(report.hasTruncatedApiListing)
        // Must preserve full authoritative summary totals (500 ML liquid, 200 ML locked), NOT drop to partial 100/50 ML!
        assertEquals(BigInteger("50000000000000"), report.liquidAtoms)
        assertEquals(BigInteger("20000000000000"), report.lockedAtoms)
        // Must still expose the returned spendable UTXOs for spending
        assertEquals(1, report.spendableOutpoints.size)
        // Must preserve summary tokens not present in the truncated first-1,000 UTXO page
        assertTrue(report.mls01Tokens.any { it.tokenId == tokenId && it.totalBalance >= 75.5 })
        // Must not misreport truncated listing as EXACT_UTXO_AND_SUMMARY_MATCH or trigger fake tip-skew retry
        assertEquals(UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED, report.status)
        assertFalse(report.tipSkewRetried)
        assertEquals("Should not run redundant tip-skew retry on truncated response", 2, utxoCalls.get())

        // Incremental delta fast-path MUST NOT skip UTXO queries when transaction_history is truncated
        val beforeHintCalls = utxoCalls.get()
        val hint = PreviousAddressSyncHint(
            address = addr,
            liquidAtoms = BigInteger("50000000000000"),
            lockedAtoms = BigInteger("20000000000000"),
            txHistoryIds = report.transactionHistoryIds,
            spendableAllOutpoints = report.spendableAllOutpoints,
            hasLocksOrTokens = false,
            utxoCrossChecked = true
        )
        val recheck = client.reconcileAddressAccountingWithHint(addr, hint)
        assertTrue(recheck.isTransactionHistoryTruncated)
        assertTrue("Delta fast-path must not skip when address summary has truncated=true", utxoCalls.get() > beforeHintCalls)
    }

    @Test
    fun addressAndPoolDelegations_andOrderBook_handleCappedV150ObjectResponses() = runTest {
        val addr = testBech32m("mtc", 21, 5)
        val poolId = testBech32m("mpool", 32, 6)
        val dlg1 = testBech32m("mdelg", 32, 7)
        val dlg2 = testBech32m("mdelg", 32, 8)
        val client = buildTestApiClient { req ->
            when (req.url.encodedPath) {
                "/api/v2/address/$addr/delegations" -> 200 to """
                    {
                      "items": [
                        {
                          "delegation_id": "$dlg1",
                          "pool_id": "$poolId",
                          "spend_destination": "$addr",
                          "balance": {"atoms": "150000000000000", "decimal": "1500.0"},
                          "next_nonce": 3
                        }
                      ],
                      "truncated": true
                    }
                """.trimIndent()
                "/api/v2/pool/$poolId/delegations" -> 200 to """
                    {
                      "items": [
                        {
                          "delegation_id": "$dlg1",
                          "spend_destination": "$addr",
                          "balance": {"atoms": "150000000000000", "decimal": "1500.0"}
                        },
                        {
                          "delegation_id": "$dlg2",
                          "spend_destination": "$addr",
                          "balance": {"atoms": "250000000000000", "decimal": "2500.0"}
                        }
                      ],
                      "truncated": true
                    }
                """.trimIndent()
                "/api/v2/order-book/Coin/mmltk1test" -> 200 to """
                    {
                      "orders": [{"order_id": "${testBech32m("mordr", 32, 9)}"}],
                      "truncated": true
                    }
                """.trimIndent()
                else -> 404 to "{}"
            }
        }

        val addrDlgListing = client.fetchAddressDelegationsListing(addr)
        assertNotNull(addrDlgListing)
        assertTrue(addrDlgListing!!.isTruncated)
        assertEquals(1, addrDlgListing.items.length())
        assertEquals(dlg1, addrDlgListing.items.getJSONObject(0).getString("delegation_id"))

        val poolDlgListing = client.fetchPoolDelegationsListing(poolId)
        assertNotNull(poolDlgListing)
        assertTrue(poolDlgListing!!.isTruncated)
        assertEquals(2, poolDlgListing.items.length())

        val orderBookJson = client.fetchOrderBookJson("Coin", "mmltk1test")
        assertNotNull(orderBookJson)
        assertTrue(orderBookJson!!.optBoolean("truncated", false))

        // Verify MintlayerRepository.parsePoolDelegationsPayload handles BOTH bare [...] and v1.5.0 { items, truncated: true }
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = MintlayerRepository(
                trackedWalletDao = db.trackedWalletDao(),
                scope = scope,
                autoStartSimulation = false
            )
            val truncatedBody = """
                {
                  "items": [
                    {"delegation_id": "$dlg1", "spend_destination": "$addr", "balance": {"decimal": "1500.0"}},
                    {"delegation_id": "$dlg2", "spend_destination": "$addr", "balance": {"decimal": "2500.0"}}
                  ],
                  "truncated": true
                }
            """.trimIndent()
            val parsedTrunc = repo.parsePoolDelegationsPayload(truncatedBody, totalStakedMl = 10_000.0, isDecommissioned = false)
            assertNotNull("Repository must parse Core v1.5.0 truncated pool delegations", parsedTrunc)
            assertTrue(parsedTrunc!!.second)
            assertEquals(2, parsedTrunc.first.size)
            assertEquals(dlg2, parsedTrunc.first[0].delegationId)
            assertEquals(25.0, parsedTrunc.first[0].poolSharePercent, 0.001)

            val bareBody = """[{"delegation_id": "$dlg1", "spend_destination": "$addr", "balance": {"decimal": "1000.0"}}]"""
            val parsedBare = repo.parsePoolDelegationsPayload(bareBody, totalStakedMl = 10_000.0, isDecommissioned = false)
            assertNotNull(parsedBare)
            assertFalse(parsedBare!!.second)
            assertEquals(1, parsedBare.first.size)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun walletHdSyncEngine_preservesPriorDelegationsAndMarksTruncatedWhenV150DelegationsTruncated() = runTest {
        val crypto = fakeCryptoEngine()
        val xpub = ByteArray(32) { 1 }
        val recv0 = crypto.deriveReceivingAddress(xpub, 0)
        val poolId = testBech32m("mpool", 32, 30)
        val dlgReturned = testBech32m("mdelg", 32, 31)
        val dlgBeyondCap = testBech32m("mdelg", 32, 32)

        val previousSnapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = recv0,
            nextUnusedReceiveAddress = crypto.deriveReceivingAddress(xpub, 1),
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = crypto.deriveChangeAddress(xpub, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 800_000L,
            spendableMlAtoms = BigInteger("1000000000000"),
            stakedMlAtoms = BigInteger("70000000000000"),
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(
                    address = recv0,
                    chainType = HdChainType.EXTERNAL,
                    index = 0,
                    liquidAtoms = BigInteger("1000000000000"),
                    txHistoryIds = listOf("11".repeat(32))
                )
            ),
            spendableUtxos = emptyList(),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = dlgReturned,
                    poolId = poolId,
                    spendDestination = recv0,
                    balanceAtoms = BigInteger("20000000000000"),
                    discoveredAtAddress = recv0
                ),
                WalletDelegationPosition(
                    delegationId = dlgBeyondCap,
                    poolId = poolId,
                    spendDestination = recv0,
                    balanceAtoms = BigInteger("50000000000000"),
                    discoveredAtAddress = recv0
                )
            ),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf("11".repeat(32)),
            isCompleteGapVerified = true
        )

        val fakeIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 806_501L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address.equals(recv0, ignoreCase = true)) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger("1000000000000"),
                        summaryLiquidAtoms = BigInteger("1000000000000"),
                        transactionHistoryIds = listOf("11".repeat(32)),
                        hasEmbeddedSpendableUtxos = true
                    )
                } else {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                        httpStatus = 404
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray? = fetchDelegationsListing(address)?.items
            override suspend fun fetchDelegationsListing(address: String): ParsedApiListingResult? {
                if (!address.equals(recv0, ignoreCase = true)) {
                    return ParsedApiListingResult(JSONArray(), isTruncated = false)
                }
                val arr = JSONArray().put(
                    JSONObject()
                        .put("delegation_id", dlgReturned)
                        .put("pool_id", poolId)
                        .put("spend_destination", recv0)
                        .put("balance", JSONObject().put("atoms", "25000000000000"))
                        .put("next_nonce", 2)
                )
                return ParsedApiListingResult(items = arr, isTruncated = true)
            }

            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> =
                Triple("TKN", 6, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = crypto, indexer = fakeIndexer, gapLimit = 3, batchSize = 2)
        val synced = engine.syncAccount(xpub, previousSnapshot = previousSnapshot)

        assertTrue("Truncated /delegations must mark snapshot.hasTruncatedApiListing", synced.hasTruncatedApiListing)
        val dlgById = synced.delegations.associateBy { it.delegationId }
        assertTrue("Returned delegation must be updated", dlgById.containsKey(dlgReturned))
        assertEquals(BigInteger("25000000000000"), dlgById[dlgReturned]!!.balanceAtoms)
        assertTrue("Previously known delegation past 1,000-row cap must NOT be dropped!", dlgById.containsKey(dlgBeyondCap))
        assertEquals(BigInteger("50000000000000"), dlgById[dlgBeyondCap]!!.balanceAtoms)
    }

    // =========================================================================
    // 2. HTTP 503 CatchupInProgress, HTTP 429, /feerate 503 FALLBACK, OFFSET CAP
    // =========================================================================

    @Test
    fun http503CatchupInProgress_and429_onAddressAreTransientNeverZeroBalance() = runTest {
        val addr503 = testBech32m("mtc", 21, 41)
        val addr429 = testBech32m("mtc", 21, 42)
        val client = buildTestApiClient(maxRetries = 1) { req ->
            when (req.url.encodedPath) {
                "/api/v2/address/$addr503" -> 503 to """{"error":"CatchupInProgress"}"""
                "/api/v2/address/$addr429" -> 429 to """{"error":"Too Many Requests"}"""
                else -> 404 to "{}"
            }
        }

        val rep503 = client.reconcileAddressAccounting(addr503)
        assertEquals(UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR, rep503.status)
        assertEquals(503, rep503.httpStatus)
        assertFalse("HTTP 503 must NEVER be treated as succeeded/empty address", rep503.succeeded)
        assertTrue(rep503.diagnosticDetail.orEmpty().contains("CatchupInProgress", ignoreCase = true))

        val rep429 = client.reconcileAddressAccounting(addr429)
        assertEquals(UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR, rep429.status)
        assertEquals(429, rep429.httpStatus)
        assertFalse("HTTP 429 must NEVER be treated as succeeded/empty address", rep429.succeeded)

        // Block Explorer must NOT misreport HTTP 503 as "Address not found or has zero on-chain history"
        val explorer = MobileBlockExplorerEngine(client)
        val explorerRes = explorer.lookupUniversalEntity(addr503)
        assertTrue(explorerRes.isFailure)
        val msg = explorerRes.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected catching-up / 503 diagnostic, got: $msg", msg.contains("503") || msg.contains("catching up", ignoreCase = true))
        assertFalse(msg.contains("zero on-chain history", ignoreCase = true))
    }

    @Test
    fun walletHdSyncEngine_http503DoesNotTerminateGapScanOrWipeCachedBalance() = runTest {
        val crypto = fakeCryptoEngine()
        val xpub = ByteArray(32) { 2 }
        val recv0 = crypto.deriveReceivingAddress(xpub, 0)
        val recv1 = crypto.deriveReceivingAddress(xpub, 1) // Will return 503 CatchupInProgress!
        val recv2 = crypto.deriveReceivingAddress(xpub, 2) // Unused
        val recv3 = crypto.deriveReceivingAddress(xpub, 3) // Funded beyond gap=2 if 503 had falsely counted as unused!

        val prevSnapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = recv0,
            nextUnusedReceiveAddress = crypto.deriveReceivingAddress(xpub, 4),
            nextUnusedReceiveIndex = 4,
            nextUnusedChangeAddress = crypto.deriveChangeAddress(xpub, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 806_000L,
            spendableMlAtoms = BigInteger("9000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(recv0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("3000000000000"), txHistoryIds = listOf("01".repeat(32))),
                DerivedHdAddressState(recv1, HdChainType.EXTERNAL, 1, liquidAtoms = BigInteger("6000000000000"), txHistoryIds = listOf("02".repeat(32)))
            ),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf("01".repeat(32), "02".repeat(32)),
            isCompleteGapVerified = true
        )

        val partial503Indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 806_500L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport = when {
                address.equals(recv0, ignoreCase = true) -> AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                    httpStatus = 200,
                    liquidAtoms = BigInteger("3000000000000"),
                    summaryLiquidAtoms = BigInteger("3000000000000"),
                    transactionHistoryIds = listOf("01".repeat(32)),
                    hasEmbeddedSpendableUtxos = true
                )
                address.equals(recv1, ignoreCase = true) -> AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
                    httpStatus = 503,
                    diagnosticDetail = "CatchupInProgress"
                )
                address.equals(recv3, ignoreCase = true) -> AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                    httpStatus = 200,
                    liquidAtoms = BigInteger("4000000000000"),
                    summaryLiquidAtoms = BigInteger("4000000000000"),
                    transactionHistoryIds = listOf("03".repeat(32)),
                    hasEmbeddedSpendableUtxos = true
                )
                else -> AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                    httpStatus = 404
                )
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> = Triple("ML", 11, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        // With gapLimit = 2, recv1(503) + recv2(404) MUST NOT stop gap scanning before reaching recv3!
        val engine = WalletHdSyncEngine(cryptoEngine = crypto, indexer = partial503Indexer, gapLimit = 2, batchSize = 1)
        val synced = engine.syncAccount(xpub, previousSnapshot = prevSnapshot)

        assertFalse("Transient 503 must mark isCompleteGapVerified = false", synced.isCompleteGapVerified)
        assertTrue("Transient error count must reflect 503", synced.transientErrorCount > 0)
        // Cached recv1 balance (60 ML) MUST be preserved, AND recv3 (40 ML) MUST be discovered past recv1(503) + recv2(404)!
        assertEquals(
            "Expected recv0 (30 ML) + preserved cached recv1 (60 ML) + discovered recv3 (40 ML) = 130 ML",
            BigInteger("13000000000000"),
            synced.spendableMlAtoms
        )

        // When ALL addresses return 503 during a cold sync (previousSnapshot == null), syncAccount MUST throw transient exception!
        val all503Indexer = object : WalletHdIndexerPort by partial503Indexer {
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
                AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
                    httpStatus = 503,
                    diagnosticDetail = "CatchupInProgress"
                )

            override suspend fun reconcileAddressWithHint(
                address: String,
                previousHint: PreviousAddressSyncHint?
            ): AddressUtxoReconciliationReport = reconcileAddress(address)
        }
        val coldEngine = WalletHdSyncEngine(cryptoEngine = crypto, indexer = all503Indexer, gapLimit = 2, batchSize = 2)
        try {
            coldEngine.syncAccount(xpub, previousSnapshot = null)
            fail("Expected WalletIndexerTransientException on all-503 CatchupInProgress cold sync")
        } catch (ex: WalletIndexerTransientException) {
            assertEquals(503, ex.httpStatus)
            assertTrue(ex.message.orEmpty().contains("503"))
        }
    }

    @Test
    fun feerate503Unavailable_fastFallsBackToSafeDefaultAndOffsetCapPrevents400() = runTest {
        val feerateCalls = AtomicInteger(0)
        val orderCalls = AtomicInteger(0)
        val client = buildTestApiClient(maxRetries = 3) { req ->
            when (req.url.encodedPath) {
                "/api/v2/feerate" -> {
                    feerateCalls.incrementAndGet()
                    503 to """{"error":"Feerate estimation is unavailable"}"""
                }
                "/api/v2/order" -> {
                    orderCalls.incrementAndGet()
                    200 to "[]"
                }
                else -> 404 to "{}"
            }
        }

        val feeRate = client.fetchFeeRateAtomsPerKb(inTopXMb = 1)
        assertEquals(MintlayerApiV2Client.DEFAULT_FALLBACK_FEERATE_ATOMS_PER_KB, feeRate)
        assertEquals("503 Feerate estimation is unavailable should fast-fallback in 1 attempt", 1, feerateCalls.get())

        // Core v1.5.0 offset cap: offset > 1_000_000 must short-circuit locally with 0 HTTP calls
        val cappedOrders = client.fetchOpenOrdersJson(offset = MintlayerApiV2Client.MAX_LEGACY_PAGINATION_OFFSET + 1, items = 50)
        assertNotNull(cappedOrders)
        assertEquals(0, cappedOrders!!.length())
        assertEquals(0, orderCalls.get())
    }

    // =========================================================================
    // 3. POST /api/v2/transaction GENERIC ERROR ("Transaction submission failed")
    // =========================================================================

    @Test
    fun submitSignedTransaction_genericV150ErrorProbesExpectedTxIdToDistinguishMempoolVsRejection() = runTest {
        val expectedTxId = "cc".repeat(32)
        val probeCalls = AtomicInteger(0)

        // Case A: Node returns v1.5.0 generic 400 "Transaction submission failed" because tx is ALREADY in mempool
        val acceptedClient = buildTestApiClient { req ->
            when {
                req.method == "POST" && req.url.encodedPath == "/api/v2/transaction" ->
                    400 to """{"error":"Transaction submission failed"}"""
                req.method == "GET" && req.url.encodedPath == "/api/v2/transaction/$expectedTxId" -> {
                    probeCalls.incrementAndGet()
                    200 to """{"id":"$expectedTxId","confirmations":"0","block_height":null}"""
                }
                else -> 404 to "{}"
            }
        }

        val acceptedRes = acceptedClient.submitSignedTransaction(
            signedTxHex = "01020304",
            expectedTxId = expectedTxId
        )
        assertTrue("Generic v1.5.0 rejection must succeed when expectedTxId is confirmed in mempool", acceptedRes.isSuccess)
        assertEquals(expectedTxId, acceptedRes.getOrNull())
        assertEquals(1, probeCalls.get())

        // Case B: Node returns v1.5.0 generic 400 "Transaction submission failed" and tx is genuinely NOT accepted (404)
        val rejectedProbeCalls = AtomicInteger(0)
        val rejectedClient = buildTestApiClient { req ->
            when {
                req.method == "POST" && req.url.encodedPath == "/api/v2/transaction" ->
                    400 to """{"error":"Transaction submission failed"}"""
                req.method == "GET" && req.url.encodedPath == "/api/v2/transaction/$expectedTxId" -> {
                    rejectedProbeCalls.incrementAndGet()
                    404 to """{"error":"Transaction not found"}"""
                }
                else -> 404 to "{}"
            }
        }

        val rejectedRes = rejectedClient.submitSignedTransaction(
            signedTxHex = "01020304",
            expectedTxId = expectedTxId
        )
        assertTrue("Genuine rejection must fail after probing expectedTxId", rejectedRes.isFailure)
        assertEquals(1, rejectedProbeCalls.get())
        val errMsg = rejectedRes.exceptionOrNull()?.message.orEmpty()
        assertTrue("Rejection error should explain generic v1.5.0 submission failure: $errMsg", errMsg.contains("Transaction submission failed"))
    }

    @Test
    fun submitSignedTransaction_sendsUnquotedRawHexAsTextPlainAndPreservesFlatBlockRewardSourceType() = runTest {
        var capturedContentType: String? = null
        var capturedRawBody: String? = null
        val returnedTxId = "ee".repeat(32)
        val rawSignedHex = "01020304AABBCCDD"

        val client = buildTestApiClient { req ->
            when {
                req.method == "POST" && req.url.encodedPath == "/api/v2/transaction" -> {
                    capturedContentType = req.body?.contentType()?.toString()
                    val buf = okio.Buffer()
                    req.body?.writeTo(buf)
                    capturedRawBody = buf.readUtf8()
                    200 to """{"tx_id":"$returnedTxId"}"""
                }
                req.method == "GET" && req.url.encodedPath.endsWith("/spendable-utxos") -> {
                    200 to """
                        [
                          {
                            "outpoint": {
                              "source_type": "BlockReward",
                              "source_id": "${"99".repeat(32)}",
                              "index": 0
                            },
                            "utxo": {
                              "type": "Transfer",
                              "destination": "${testBech32m("mtc", 21, 7)}",
                              "value": { "type": "Coin", "amount": { "atoms": "100000000000", "decimal": "1" } }
                            }
                          }
                        ]
                    """.trimIndent()
                }
                else -> 404 to "{}"
            }
        }

        val submitRes = client.submitSignedTransaction(signedTxHex = "0x$rawSignedHex", expectedTxId = returnedTxId)
        assertTrue("Valid raw-hex broadcast must succeed: ${submitRes.exceptionOrNull()}", submitRes.isSuccess)
        assertEquals(returnedTxId, submitRes.getOrNull())
        assertEquals(
            "POST /api/v2/transaction must send raw unquoted lowercase hex (HexEncoded::<SignedTransaction>::from_str)",
            rawSignedHex.lowercase(),
            capturedRawBody
        )
        assertTrue(
            "POST /api/v2/transaction must use text/plain Content-Type, got: $capturedContentType",
            capturedContentType?.startsWith("text/plain", ignoreCase = true) == true
        )

        val rewardAddr = testBech32m("mtc", 21, 7)
        val utxos = client.fetchSpendableUtxosForSigning(rewardAddr)
        assertEquals(1, utxos.size)
        assertEquals("BlockReward", utxos.first().outpoint.sourceType)
        assertEquals("99".repeat(32), utxos.first().outpoint.sourceId)
    }

    // =========================================================================
    // 4. CONFIRMATIONS PARSING ("0", "15", INTEGER, AND null)
    // =========================================================================

    @Test
    fun confirmationsParsing_handlesStringZeroStringPositiveIntegerAndNullCleanly() = runBlocking {
        assertEquals(0L, MintlayerApiV2Client.parseOptionalConfirmationsLong(JSONObject("""{"confirmations":"0"}""")))
        assertEquals(0L, MintlayerApiV2Client.parseConfirmationsLong(JSONObject("""{"confirmations":"0"}""")))
        assertEquals(15L, MintlayerApiV2Client.parseOptionalConfirmationsLong(JSONObject("""{"confirmations":"15"}""")))
        assertEquals(7L, MintlayerApiV2Client.parseOptionalConfirmationsLong(JSONObject("""{"confirmations":7}""")))
        assertNull(MintlayerApiV2Client.parseOptionalConfirmationsLong(JSONObject("""{"confirmations":null}""")))
        assertEquals(0L, MintlayerApiV2Client.parseConfirmationsLong(JSONObject("""{"confirmations":null}""")))

        val addr = testBech32m("mtc", 21, 55)
        val ownMap = mapOf(addr.lowercase() to "0/0")

        val mempoolZeroStrTx = JSONObject(
            """
            {
              "id": "${"d1".repeat(32)}",
              "confirmations": "0",
              "block_height": null,
              "inputs": [],
              "outputs": [{"type":"Transfer","destination":"$addr","value":{"type":"Coin","amount":{"atoms":"100000000000"}}}]
            }
            """.trimIndent()
        )
        val recZeroStr = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = "d1".repeat(32),
            json = mempoolZeroStrTx,
            ownAddressToPathMap = ownMap,
            chainTipHeight = 806_500L
        )
        assertEquals(WalletTxConfirmationStatus.MEMPOOL, recZeroStr.status)
        assertEquals(0L, recZeroStr.confirmations)

        val mempoolNullTx = JSONObject(
            """
            {
              "id": "${"d2".repeat(32)}",
              "confirmations": null,
              "block_height": null,
              "inputs": [],
              "outputs": [{"type":"Transfer","destination":"$addr","value":{"type":"Coin","amount":{"atoms":"100000000000"}}}]
            }
            """.trimIndent()
        )
        val recNull = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = "d2".repeat(32),
            json = mempoolNullTx,
            ownAddressToPathMap = ownMap,
            chainTipHeight = 806_500L
        )
        assertEquals(WalletTxConfirmationStatus.MEMPOOL, recNull.status)
        assertEquals(0L, recNull.confirmations)

        val confirmedStrTx = JSONObject(
            """
            {
              "id": "${"d3".repeat(32)}",
              "confirmations": "18",
              "block_id": "${"e3".repeat(32)}",
              "inputs": [],
              "outputs": [{"type":"Transfer","destination":"$addr","value":{"type":"Coin","amount":{"atoms":"100000000000"}}}]
            }
            """.trimIndent()
        )
        val recConfirmedStr = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = "d3".repeat(32),
            json = confirmedStrTx,
            ownAddressToPathMap = ownMap,
            chainTipHeight = 0L
        )
        assertEquals(WalletTxConfirmationStatus.CONFIRMED, recConfirmedStr.status)
        assertEquals(18L, recConfirmedStr.confirmations)

        // Repository flow parser treats explicit null and "0" confirmations (with null block_height) as MEMPOOL_UNCONFIRMED
        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = MintlayerRepository(db.trackedWalletDao(), scope, autoStartSimulation = false)
            val txArr = JSONArray(
                """[
                    {
                      "id": "${"f1".repeat(32)}",
                      "confirmations": null,
                      "block_height": null,
                      "inputs": [{"utxo":{"destination":"$addr","value":{"type":"Coin","amount":{"atoms":"500000000000"}}}}],
                      "outputs": [{"type":"Transfer","destination":"${testBech32m("mtc", 21, 56)}","value":{"type":"Coin","amount":{"atoms":"400000000000","decimal":"4.0"}}}]
                    },
                    {
                      "id": "${"f2".repeat(32)}",
                      "confirmations": "0",
                      "block_height": null,
                      "inputs": [{"utxo":{"destination":"$addr","value":{"type":"Coin","amount":{"atoms":"500000000000"}}}}],
                      "outputs": [{"type":"Transfer","destination":"${testBech32m("mtc", 21, 56)}","value":{"type":"Coin","amount":{"atoms":"400000000000","decimal":"4.0"}}}]
                    }
                ]"""
            )
            val flows = repo.parseMainnetTransactionsJsonArrayToFlows(txArr, emptySet(), 0.05)
            assertEquals(2, flows.size)
            assertTrue(flows.all { it.originProofTier == "MEMPOOL_UNCONFIRMED" && it.confirmedBlockHeight == null })
        } finally {
            scope.cancel()
            db.close()
        }
    }

    // =========================================================================
    // 5. MAINNET BLOCK 806,500 CONSENSUS: ZERO-AMOUNT TOKEN TRANSFER REJECTION
    // =========================================================================

    @Test
    fun zeroAmountTokenTransfers_areStrictlyRejectedAcrossBuildersAndCryptoEngine() = runTest {
        val addr0 = testBech32m("mtc", 21, 61)
        val addr1 = testBech32m("mtc", 21, 62)
        val tokenId = testBech32m("mmltk", 32, 63)
        val orderId = testBech32m("mordr", 32, 64)
        val secretPreimage = "22".repeat(32)
        val secretHash = MintlayerHtlcSwapEngine.sha256Hex(NativeMintlayerCryptoEngine.hexToBytes(secretPreimage))

        val coinUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "11".repeat(32),
            outputIndex = 0,
            ownerAddress = addr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = BigInteger("1000000000000")
        )
        val tokenUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "12".repeat(32),
            outputIndex = 0,
            ownerAddress = addr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = BigInteger.ZERO,
            tokenId = tokenId,
            tokenAtoms = BigInteger("500000")
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = addr0,
            nextUnusedReceiveAddress = addr0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = addr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 806_500L,
            spendableMlAtoms = coinUtxo.coinAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, liquidAtoms = coinUtxo.coinAtoms)),
            spendableUtxos = listOf(coinUtxo, tokenUtxo),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )

        // 1) NativeMintlayerCryptoEngine consensus validator & entry points reject 0-atom token outputs BEFORE JNI!
        val zeroTokenOut = listOf(TransferOutputSpec.TokenTransfer(addr1, tokenId, BigInteger.ZERO))
        assertThrowsIllegalArgument("TokenTransfer with 0 atoms must be rejected") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(zeroTokenOut)
        }
        assertThrowsIllegalArgument("buildAndSignTransfer must reject 0-atom TokenTransfer") {
            NativeMintlayerCryptoEngine.buildAndSignTransfer(
                mnemonic = testMnemonic,
                passphrase = null,
                inputs = listOf(coinUtxo),
                outputs = zeroTokenOut,
                inclusionBlockHeight = 806_500L
            )
        }
        assertThrowsIllegalArgument("CreateOrder with 0 token give must be rejected") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(TransferOutputSpec.CreateOrder(BigInteger.TEN, null, BigInteger.ZERO, tokenId, addr0))
            )
        }
        assertThrowsIllegalArgument("HtlcLock with 0 token amount must be rejected") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(TransferOutputSpec.HtlcLock(BigInteger.ZERO, tokenId, secretHash, addr1, addr0, 1440L))
            )
        }
        assertThrowsIllegalArgument("buildAndSignOrderAction must reject 0-atom FillOrder / 0-atom token output") {
            val orderInfo = OrderAdditionalInfoSpec(
                orderId = orderId,
                initiallyAskedAtoms = BigInteger("1000"),
                initiallyAskedTokenId = null,
                initiallyGivenAtoms = BigInteger("1000"),
                initiallyGivenTokenId = tokenId,
                askBalanceAtoms = BigInteger("1000"),
                giveBalanceAtoms = BigInteger("1000")
            )
            NativeMintlayerCryptoEngine.buildAndSignOrderAction(
                mnemonic = testMnemonic,
                passphrase = null,
                orderInput = OrderActionInputSpec.FillOrder(orderId, BigInteger.ZERO, addr1, 0L, orderInfo),
                utxoInputs = listOf(coinUtxo),
                outputs = zeroTokenOut,
                inclusionBlockHeight = 806_500L
            )
        }
        assertThrowsIllegalArgument("buildAndSignHtlcSpend must reject 0-atom token HTLC spend") {
            NativeMintlayerCryptoEngine.buildAndSignHtlcSpend(
                mnemonic = testMnemonic,
                passphrase = null,
                htlcInput = HtlcSpendInputSpec(
                    sourceIdHex = "13".repeat(32),
                    outputIndex = 0,
                    amountAtoms = BigInteger.ZERO,
                    tokenId = tokenId,
                    secretHashHex = secretHash,
                    spendAddress = addr0,
                    refundAddress = addr0,
                    refundTimelockBlocks = 720L,
                    refundLockKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT,
                    signerAddress = addr0,
                    signerChainType = HdChainType.EXTERNAL,
                    signerKeyIndex = 0,
                    secretPreimageHex = secretPreimage
                ),
                extraCoinInputs = listOf(coinUtxo),
                outputs = zeroTokenOut,
                inclusionBlockHeight = 806_500L
            )
        }

        // 2) Send builder rejects 0-atom token transfer
        val txBuilder = MintlayerTransactionBuilder(cryptoEngine = fakeCryptoEngine())
        val zeroSendRes = txBuilder.prepareSendPlan(
            snapshot = snapshot,
            recipientAddress = addr1,
            assetRequest = SendAssetRequest.Mls01TokenOrNft(tokenId, "TKN", 6, BigInteger.ZERO)
        )
        assertTrue("Send builder must reject 0-atom token send", zeroSendRes.isFailure)

        // 3) DEX builder rejects 0-atom Create, Fill, and empty zero Conclude
        val dexBuilder = MintlayerDexTransactionBuilder(cryptoEngine = fakeCryptoEngine())
        val tokenAsset = DexAssetDescriptor(tokenId = tokenId, symbol = "TKN", decimals = 6)
        val mlAsset = DexAssetDescriptor(tokenId = null, symbol = "ML", decimals = 11)
        assertTrue(
            "DEX CreateOrder must reject 0-atom token give",
            dexBuilder.prepareCreateOrder(snapshot, tokenAsset, BigInteger.ZERO, mlAsset, BigInteger("100000000000")).isFailure
        )
        assertTrue(
            "DEX CreateOrder must reject 0-atom token ask",
            dexBuilder.prepareCreateOrder(snapshot, mlAsset, BigInteger("100000000000"), tokenAsset, BigInteger.ZERO).isFailure
        )
        val dummyOrder = AtomicSwapOrder(
            id = orderId,
            orderIdBech32 = orderId,
            direction = "TKN -> ML",
            mlAmount = 100.0,
            btcAmount = 0.01,
            impliedMlUsdPrice = 0.05,
            htlcState = "OPEN",
            makerWallet = addr1,
            timelockBlocksRemaining = 0,
            timestamp = 1_700_000_000_000L,
            giveAssetSymbol = "TKN",
            giveTokenId = tokenId,
            giveAmount = 100.0,
            askAssetSymbol = "ML",
            askTokenId = "",
            askAmount = 100.0
        )
        assertTrue(
            "DEX FillOrder must reject 0-atom fill",
            dexBuilder.prepareFillOrder(snapshot, dummyOrder, BigInteger.ZERO, addr0).isFailure
        )
        val emptyTokenOrder = WalletDexLockedOrder(
            orderId = orderId,
            concludeDestination = addr0,
            lockedMlAtoms = BigInteger.ZERO,
            giveSymbol = "TKN",
            askSymbol = "TKN2",
            giveTokenId = tokenId,
            askTokenId = testBech32m("mmltk", 32, 65),
            initiallyGivenAtoms = BigInteger.ZERO,
            initiallyAskedAtoms = BigInteger.ZERO,
            remainingGiveAtoms = BigInteger.ZERO,
            remainingAskAtoms = BigInteger.ZERO
        )
        assertTrue(
            "DEX ConcludeOrder must reject 0-balance order",
            dexBuilder.prepareConcludeOrder(snapshot, emptyTokenOrder, addr0).isFailure
        )

        // 4) HTLC engine rejects 0-atom token Initiate, Claim, and Refund!
        val htlcEngine = MintlayerHtlcSwapEngine(cryptoEngine = fakeCryptoEngine())
        assertTrue(
            "HTLC Initiate must reject 0-atom token lock",
            htlcEngine.prepareInitiateHtlc(
                snapshot = snapshot,
                amountAtoms = BigInteger.ZERO,
                secretHashHex = secretHash,
                spendAddress = addr1,
                refundAddress = addr0,
                tokenId = tokenId,
                assetSymbol = "TKN",
                decimals = 6
            ).isFailure
        )
        val zeroTokenHtlc = WalletHtlcPosition(
            sourceTxId = "14".repeat(32),
            outputIndex = 0,
            amountAtoms = BigInteger.ZERO,
            tokenId = tokenId,
            assetSymbol = "TKN",
            decimals = 6,
            secretHashHex = secretHash,
            spendAddress = addr0,
            refundAddress = addr0,
            refundTimelockBlocks = 720L,
            remainingBlocksEstimate = 0L,
            canUserClaim = true,
            canUserRefund = true,
            refundLockKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT
        )
        assertTrue(
            "HTLC Claim must reject 0-atom token UTXO",
            htlcEngine.prepareClaimHtlc(snapshot, zeroTokenHtlc, secretPreimage, addr0).isFailure
        )
        assertTrue(
            "HTLC Refund must reject 0-atom token UTXO",
            htlcEngine.prepareRefundHtlc(snapshot, zeroTokenHtlc, addr0).isFailure
        )
    }

    // =========================================================================
    // 6. PSBT VECTOR CONSISTENCY, RFC 3339 UntilTime, & POOLOPS v1.5.0 HEALTH
    // =========================================================================

    @Test
    fun psbtValidation_rfc3339UntilTime_andPoolOpsV150UpgradeReadiness() {
        val poolId = testBech32m("mpool", 32, 70)
        val vaultAddr = testBech32m("mtc", 21, 71)

        fun buildColdPtx(witnesses: JSONArray?): JSONObject {
            val v1 = JSONObject()
                .put("destinations", JSONArray().put(vaultAddr))
                .put("htlc_secrets", JSONArray().put(JSONObject.NULL))
                .put("input_utxos", JSONArray().put(JSONObject().put("CreateStakePool", JSONArray())))
                .put(
                    "additional_info",
                    JSONObject().put(
                        "pool_info",
                        JSONObject().put(
                            poolId,
                            JSONObject().put("staker_balance", JSONObject().put("atoms", "4000000000000000"))
                        )
                    )
                )
                .put(
                    "tx",
                    JSONObject().put(
                        "V1",
                        JSONObject()
                            .put("inputs", JSONArray().put(JSONObject().put("Utxo", JSONObject().put("index", 0))))
                            .put(
                                "outputs",
                                JSONArray().put(
                                    JSONObject().put(
                                        "LockThenTransfer",
                                        JSONArray()
                                            .put(JSONObject().put("Coin", JSONObject().put("atoms", "3999999900000000")))
                                            .put(vaultAddr)
                                            .put(JSONObject().put("ForBlockCount", 7200))
                                    )
                                )
                            )
                    )
                )
            if (witnesses != null) v1.put("witnesses", witnesses)
            return JSONObject().put("V1", v1)
        }

        // Valid 1-input unsigned PSBT passes
        val okPtx = NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
            topJson = buildColdPtx(JSONArray().put(JSONObject.NULL)),
            expectedPoolId = poolId,
            expectedDestinationAddress = vaultAddr
        )
        assertEquals(1, okPtx.numInputs)

        // Core v1.5.0 PSBT per-input vector consistency: mismatched witnesses length MUST fail
        assertThrowsIllegalArgument("PSBT with 2 witnesses for 1 input must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildColdPtx(JSONArray().put(JSONObject.NULL).put(JSONObject.NULL)),
                expectedPoolId = poolId,
                expectedDestinationAddress = vaultAddr
            )
        }
        // Non-null witness inside unsigned cold decommission PSBT MUST fail
        assertThrowsIllegalArgument("PSBT with already-present witness must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildColdPtx(JSONArray().put(JSONObject().put("Standard", "abcd"))),
                expectedPoolId = poolId,
                expectedDestinationAddress = vaultAddr
            )
        }

        // Strict zero-padded RFC 3339 UTC timestamp formatting (YYYY-MM-DDTHH:MM:SSZ)
        // 2026-01-05T04:05:09Z = 1767585909
        val rfc3339 = MintlayerHtlcSwapEngine.formatRfc3339UtcTimestamp(1_767_585_909L)
        assertEquals("2026-01-05T04:05:09Z", rfc3339)
        val untilLabel = MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(
            SpendableLockEncodingKind.UNTIL_TIME,
            1_767_585_909L
        )
        assertTrue(untilLabel.contains("2026-01-05T04:05:09Z"))
        assertTrue(untilLabel.contains("UTC"))

        // PoolOps canonical Core v1.5.0–v1.5.2 audited ceiling / block 806,500 readiness + sync.is_initial_block_download
        // ML-PoolOps enforces stable-only Core >=1.5.0 <=1.5.2 (rejects prereleases & unaudited >=1.5.3)
        assertEquals(true, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("1.5.0"))
        assertEquals(true, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("mintlayer-core v1.5.2 (RBB Lab Official)"))
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("1.5.3"))
        assertEquals(
            PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER,
            PoolOpsCoreUpgradeReadiness.classifyCoreCompatibility("1.5.3")
        )
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("v1.5.2-rc1"))
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("1.6.0"))
        assertEquals(false, PoolOpsCoreUpgradeReadiness.isVersionAtLeast("1.4.2"))

        val v14HealthJson = """
            {
              "schema_version": 1,
              "node_id": "poolops-home",
              "network": "mainnet",
              "node_version": "1.4.0",
              "status": "SYNCING",
              "sync": {
                "is_synced": false,
                "is_initial_block_download": true,
                "best_block_height": 800000,
                "peer_count": 12
              },
              "telemetry": {
                "core_upgrade": {
                  "target_version": "1.5.2",
                  "recommended_version": "1.5.2",
                  "activation_block_height": 806500,
                  "is_core_v150_compatible": false,
                  "upgrade_required": true,
                  "headline": "Upgrade node to Mintlayer Core v1.5.2 before block 806,500.",
                  "detail": "Mainnet consensus rules activate at block #806,500."
                }
              }
            }
        """.trimIndent()
        val parsedV14 = PoolOpsCompanionClient.parseHealthJson(v14HealthJson, latencyMs = 20L)
        assertTrue("sync.is_initial_block_download must be parsed cleanly", parsedV14.sync.isInitialBlockDownload)
        assertNotNull(parsedV14.upgradeReadiness)
        assertTrue(parsedV14.upgradeReadiness!!.upgradeRequired)
        assertFalse(parsedV14.upgradeReadiness!!.isNodeReady)
        assertEquals("1.5.2", parsedV14.upgradeReadiness!!.targetVersion)
        assertEquals("1.5.2", parsedV14.upgradeReadiness!!.recommendedVersion)
        assertEquals(806_500L, parsedV14.upgradeReadiness!!.consensusForkHeight)
        assertEquals(6_500L, parsedV14.upgradeReadiness!!.blocksRemaining)

        val v15HealthJson = """
            {
              "schema_version": 1,
              "node_id": "poolops-upgraded",
              "network": "mainnet",
              "node_version": "1.5.2",
              "status": "HEALTHY",
              "sync": {
                "is_synced": true,
                "is_initial_block_download": false,
                "best_block_height": 806600,
                "peer_count": 28
              }
            }
        """.trimIndent()
        val parsedV15 = PoolOpsCompanionClient.parseHealthJson(v15HealthJson, latencyMs = 15L)
        assertFalse(parsedV15.sync.isInitialBlockDownload)
        assertNotNull(parsedV15.upgradeReadiness)
        assertTrue(parsedV15.upgradeReadiness!!.isNodeReady)
        assertFalse(parsedV15.upgradeReadiness!!.upgradeRequired)
        assertEquals("CORE v1.5.2 READY", parsedV15.upgradeReadiness!!.statusLabel)
        assertEquals(0L, parsedV15.upgradeReadiness!!.blocksRemaining)

        val v151HealthJson = """
            {
              "schema_version": 1,
              "node_id": "poolops-151",
              "network": "mainnet",
              "node_version": "1.5.1",
              "status": "HEALTHY",
              "sync": {
                "is_synced": true,
                "is_initial_block_download": false,
                "best_block_height": 806600,
                "peer_count": 28
              }
            }
        """.trimIndent()
        val parsedV151 = PoolOpsCompanionClient.parseHealthJson(v151HealthJson, latencyMs = 15L)
        assertNotNull(parsedV151.upgradeReadiness)
        assertTrue(parsedV151.upgradeReadiness!!.isNodeReady)
        assertEquals("CORE v1.5.1 COMPATIBLE (v1.5.2 AVAILABLE)", parsedV151.upgradeReadiness!!.statusLabel)
    }

    @Test
    fun babbageTestnetOfficialHrps_allNinePrefixesRejectedAsTestnetNotUnrecognized() {
        val officialTestnetCases = listOf(
            "tmt" to 21,
            "tpmt" to 34,
            "tstc" to 33,
            "tmtc" to 21,
            "tpool" to 32,
            "tdelg" to 32,
            "tmltk" to 32,
            "tordr" to 32,
            "tvrfpk" to 33
        )
        for ((hrp, byteLen) in officialTestnetCases) {
            val encoded = testBech32m(hrp, byteLen, seed = byteLen + hrp.length)
            assertTrue("MintlayerNetwork.isTestnetAddress must detect official HRP $hrp ($encoded)", MintlayerNetwork.isTestnetAddress(encoded))
            assertFalse("MintlayerNetwork.isMainnetAddress must reject official testnet HRP $hrp", MintlayerNetwork.isMainnetAddress(encoded))
            val res = MintlayerBech32mCodec.validate(encoded)
            assertFalse("MintlayerBech32mCodec must reject testnet HRP $hrp", res.isValidMainnet)
            assertEquals("Expected TESTNET_REJECTED for $hrp, got ${res.status}", Bech32mValidationStatus.TESTNET_REJECTED, res.status)
        }
    }

    @Test
    fun bundledMintlayerWalletBindingsAar_containsZeroLocalUserBuildPaths() {
        val aarFile = java.io.File("libs/mintlayer-wallet-bindings-0.2.0.aar")
        assertTrue("Expected bundled AAR at ${aarFile.absolutePath}", aarFile.isFile)
        val forbiddenPrefix = "C:\\Users\\".toByteArray(Charsets.US_ASCII)
        java.util.zip.ZipFile(aarFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.name.endsWith(".so")) continue
                val bytes = zf.getInputStream(entry).use { it.readBytes() }
                var found = false
                outer@ for (i in 0..(bytes.size - forbiddenPrefix.size)) {
                    for (j in forbiddenPrefix.indices) {
                        if (bytes[i + j] != forbiddenPrefix[j]) continue@outer
                    }
                    found = true
                    break
                }
                assertFalse("Bundled native library ${entry.name} must not leak local C:\\Users\\ build paths", found)
            }
        }
    }

    // =========================================================================
    // 10. BALANCE REFRESH HARDENING & CORE v1.5.1 CATCH-UP 503 REGRESSIONS (#27)
    // =========================================================================

    @Test
    fun apiV2Client_fastAbortsOnCoreV151HyphenatedCatchup503_andBranchScanPreservesVerifiedAddresses() = runTest {
        val addr503 = testBech32m("mtc", 21, 91)
        val attempts = AtomicInteger(0)
        assertTrue(MintlayerApiV2Client.isCatchupInProgressBody("""{"error":"Indexing catch-up in progress"}"""))
        assertTrue(MintlayerApiV2Client.isCatchupInProgressBody("""{"error":"CatchupInProgress"}"""))
        assertFalse(MintlayerApiV2Client.isCatchupInProgressBody("""{"error":"temporary overload"}"""))

        val client = buildTestApiClient(maxRetries = 3) { req ->
            if (req.url.encodedPath == "/api/v2/address/$addr503") {
                attempts.incrementAndGet()
                503 to """{"error":"Indexing catch-up in progress"}"""
            } else {
                404 to "{}"
            }
        }

        val rep = client.reconcileAddressAccounting(addr503)
        assertEquals(UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR, rep.status)
        assertEquals(503, rep.httpStatus)
        assertEquals(
            "Core v1.5+ hyphenated 'Indexing catch-up in progress' 503 must fast-abort on attempt 1 without retry stall",
            1,
            attempts.get()
        )
        assertTrue(rep.diagnosticDetail.orEmpty().contains("CatchupInProgress", ignoreCase = true))

        // Branch scan: addr0 is funded, tail unused addresses hit catch-up 503 -> breaks early after 2 catch-up 503s
        // without burning inline retries and preserves freshly verified addr0 balance!
        val crypto = fakeCryptoEngine()
        val xpub = crypto.deriveMainnetAccount(testMnemonic, null).accountPubKeyBlob
        val recv0 = crypto.deriveReceivingAddress(xpub, 0)
        val reconcileCallsByAddr = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()

        val fakeIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 810_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                reconcileCallsByAddr.computeIfAbsent(address.lowercase()) { AtomicInteger(0) }.incrementAndGet()
                return if (address.equals(recv0, ignoreCase = true)) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger("7500000000000"),
                        summaryLiquidAtoms = BigInteger("7500000000000"),
                        transactionHistoryIds = listOf("77".repeat(32)),
                        hasEmbeddedSpendableUtxos = true
                    )
                } else {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
                        httpStatus = 503,
                        diagnosticDetail = "Mintlayer API v2 is catching up / rescanning storage (HTTP 503 CatchupInProgress)."
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> =
                Triple("TKN", 6, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = crypto, indexer = fakeIndexer, gapLimit = 20, batchSize = 3)
        val snap = engine.syncAccount(xpub)
        assertFalse("Catch-up 503 must mark gap scan incomplete", snap.isCompleteGapVerified)
        assertEquals("Freshly verified addr0 balance must be preserved", BigInteger("7500000000000"), snap.spendableMlAtoms)
        val recv1 = crypto.deriveReceivingAddress(xpub, 1)
        assertEquals(
            "Catch-up 503 must NOT burn inline 450ms retries on unused addresses",
            1,
            reconcileCallsByAddr[recv1.lowercase()]?.get() ?: 0
        )
        assertTrue(
            "Early break after 2 catch-up 503s must avoid scanning full 20-address gap (scanned=${reconcileCallsByAddr.size})",
            reconcileCallsByAddr.size <= 8
        )
    }

    @Test
    fun apiV2Client_transientFailureOnSpendableOrAllUtxos_returnsTransientErrorNotSummaryOnlyVerified() = runTest {
        val addr429 = testBech32m("mtc", 21, 92)
        val addrAll503 = testBech32m("mtc", 21, 93)
        val addr404 = testBech32m("mtc", 21, 94)

        val client = buildTestApiClient(maxRetries = 0) { req ->
            when (req.url.encodedPath) {
                "/api/v2/address/$addr429" ->
                    200 to """{"coin_balance":{"atoms":"50000000000000"},"locked_coin_balance":{"atoms":"0"},"transaction_history":["tx1"]}"""
                "/api/v2/address/$addr429/spendable-utxos" ->
                    429 to """{"error":"Too Many Requests"}"""
                "/api/v2/address/$addr429/all-utxos" ->
                    429 to """{"error":"Too Many Requests"}"""

                "/api/v2/address/$addrAll503" ->
                    200 to """{"coin_balance":{"atoms":"50000000000000"},"locked_coin_balance":{"atoms":"10000000000000"},"transaction_history":["tx2"]}"""
                "/api/v2/address/$addrAll503/spendable-utxos" ->
                    200 to """[{"outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"tx2"}},"index":0},"utxo":{"type":"Transfer","destination":"$addrAll503","value":{"type":"Coin","amount":{"atoms":"50000000000000"}}}}]"""
                "/api/v2/address/$addrAll503/all-utxos" ->
                    503 to """{"error":"service unavailable"}"""

                "/api/v2/address/$addr404" ->
                    200 to """{"coin_balance":{"atoms":"25000000000000"},"locked_coin_balance":{"atoms":"0"},"transaction_history":["tx3"]}"""
                "/api/v2/address/$addr404/spendable-utxos",
                "/api/v2/address/$addr404/all-utxos" ->
                    404 to """{"error":"not found"}"""
                else -> 404 to "{}"
            }
        }

        val rep429 = client.reconcileAddressAccounting(addr429)
        assertEquals(
            "Transient 429 on /spendable-utxos must return TRANSIENT_INDEXER_ERROR, NEVER SUMMARY_ONLY_VERIFIED",
            UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
            rep429.status
        )
        assertEquals(429, rep429.httpStatus)
        assertFalse(rep429.succeeded)

        val repAll503 = client.reconcileAddressAccounting(addrAll503)
        assertEquals(
            "Transient 503 on /all-utxos with locked balance must return TRANSIENT_INDEXER_ERROR",
            UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
            repAll503.status
        )
        assertEquals(503, repAll503.httpStatus)
        assertFalse(repAll503.succeeded)

        // Genuine 404 on UTXO endpoints still gracefully returns SUMMARY_ONLY_VERIFIED
        val rep404 = client.reconcileAddressAccounting(addr404)
        assertEquals(UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED, rep404.status)
        assertTrue(rep404.succeeded)
        assertEquals(BigInteger("25000000000000"), rep404.liquidAtoms)
    }

    @Test
    fun walletHdSyncEngine_fastPathNullDelegationListingOrDetail_marksIncompleteAndRefreshesZeroBalanceDelegation() = runTest {
        val crypto = fakeCryptoEngine()
        val xpub = crypto.deriveMainnetAccount(testMnemonic, null).accountPubKeyBlob
        val recv0 = crypto.deriveReceivingAddress(xpub, 0)
        val poolId = testBech32m("mpool", 32, 95)
        val dlgEmptyNonce = testBech32m("mdelg", 32, 96)

        val prevSnapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = recv0,
            nextUnusedReceiveAddress = crypto.deriveReceivingAddress(xpub, 1),
            nextUnusedChangeAddress = crypto.deriveChangeAddress(xpub, 0),
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 810_000L,
            spendableMlAtoms = BigInteger("1000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(recv0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("1000000000000"), txHistoryIds = listOf("aa".repeat(32)))
            ),
            spendableUtxos = emptyList(),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = dlgEmptyNonce,
                    poolId = poolId,
                    spendDestination = recv0,
                    balanceAtoms = BigInteger.ZERO,
                    nextNonce = 3L,
                    discoveredAtAddress = recv0
                )
            ),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf("aa".repeat(32)),
            isCompleteGapVerified = true
        )

        // Subcase A: Stage 1 delegation listing returns null on newly transacted address -> fastCompleteVerified MUST be false!
        val failListingIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 810_010L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address.equals(recv0, ignoreCase = true)) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger("1000000000000"),
                        summaryLiquidAtoms = BigInteger("1000000000000"),
                        transactionHistoryIds = listOf("aa".repeat(32), "bb".repeat(32)), // New tx triggers listing!
                        hasEmbeddedSpendableUtxos = true
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchDelegationsListing(address: String): ParsedApiListingResult? = null
            override suspend fun fetchDelegationDetail(delegationId: String): JSONObject? = JSONObject()
                .put("pool_id", poolId)
                .put("spend_destination", recv0)
                .put("balance", JSONObject().put("atoms", "50000000000000")) // Re-delegated 500 ML on previously 0-balance nextNonce=3 delegation!
                .put("next_nonce", 4)
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> = Triple("TKN", 6, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engineA = WalletHdSyncEngine(cryptoEngine = crypto, indexer = failListingIndexer, gapLimit = 3)
        val fastResA = engineA.refreshFastPathWithReports(xpub, prevSnapshot)
        assertNotNull(fastResA)
        assertFalse(
            "Null /delegations listing during Stage 1 must set isCompleteGapVerified=false so Stage 2 runs",
            fastResA!!.snapshot.isCompleteGapVerified
        )
        assertTrue(fastResA.snapshot.transientErrorCount > 0)
        assertEquals(
            "Known 0-balance delegation with nextNonce>0 must still be refreshed and pick up 500 ML re-delegation",
            BigInteger("50000000000000"),
            fastResA.snapshot.stakedMlAtoms
        )

        // Subcase B: Stage 1 fetchDelegationDetail returns null -> fastCompleteVerified MUST also be false!
        val failDetailIndexer = object : WalletHdIndexerPort by failListingIndexer {
            override suspend fun fetchDelegationsListing(address: String): ParsedApiListingResult =
                ParsedApiListingResult(JSONArray(), isTruncated = false)
            override suspend fun fetchDelegationDetail(delegationId: String): JSONObject? = null
        }
        val engineB = WalletHdSyncEngine(cryptoEngine = crypto, indexer = failDetailIndexer, gapLimit = 3)
        val fastResB = engineB.refreshFastPathWithReports(xpub, prevSnapshot)
        assertNotNull(fastResB)
        assertFalse(
            "Null /delegation/{id} detail during Stage 1 must set isCompleteGapVerified=false",
            fastResB!!.snapshot.isCompleteGapVerified
        )
    }

    @Test
    fun walletHdSyncEngine_preservesUnbondingMlAlongsideCoinHtlc_andMergesSummaryOnlyTokens() = runTest {
        val crypto = fakeCryptoEngine()
        val xpub = crypto.deriveMainnetAccount(testMnemonic, null).accountPubKeyBlob
        val recv0 = crypto.deriveReceivingAddress(xpub, 0)
        val tokenId = testBech32m("mmltk", 32, 97)

        val htlcUtxo = MintlayerParsedUtxo(
            outpoint = MintlayerOutpoint(
                sourceType = "Transaction",
                sourceId = "cc".repeat(32),
                index = 0,
                hasExplicitOutpoint = true
            ),
            utxoType = "Htlc",
            destination = recv0,
            isTokenV1 = false,
            coinAtoms = BigInteger("5000000000000"), // 50 ML coin HTLC
            lockType = MintlayerLockType.HTLC_CONTRACT,
            htlcSpendKey = recv0,
            htlcRefundKey = recv0
        )

        val fakeIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 810_500L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address.equals(recv0, ignoreCase = true)) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED,
                        httpStatus = 200,
                        liquidAtoms = BigInteger("10000000000000"),
                        lockedAtoms = BigInteger("25000000000000"), // 50 ML HTLC + 200 ML unbonding lock!
                        summaryLiquidAtoms = BigInteger("10000000000000"),
                        summaryLockedAtoms = BigInteger("25000000000000"),
                        lockedOutpoints = emptyList(), // e.g. /all-utxos unavailable (404)
                        htlcOutpoints = listOf(htlcUtxo),
                        mls01Tokens = listOf(
                            Mls01TokenBalance(
                                tokenId = tokenId,
                                symbol = "GOLD",
                                spendableBalance = 12.5,
                                lockedBalance = 0.0,
                                totalBalance = 12.5
                            )
                        ),
                        transactionHistoryIds = listOf("cc".repeat(32)),
                        hasEmbeddedSpendableUtxos = true
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> =
                Triple("GOLD", 6, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = crypto, indexer = fakeIndexer, gapLimit = 3)
        val snap = engine.syncAccount(xpub)

        assertEquals(BigInteger("5000000000000"), snap.dexLockedMlAtoms) // 50 ML coin HTLC
        assertEquals(
            "Unbonding lock ML (200 ML) MUST be preserved even when the same address also holds a 50 ML coin HTLC",
            BigInteger("20000000000000"),
            snap.unbondingLockedMlAtoms
        )
        val goldHolding = snap.tokenHoldings.firstOrNull { it.tokenId == tokenId }
        assertNotNull("SUMMARY_ONLY_VERIFIED mls01Tokens must be merged into tokenHoldings", goldHolding)
        assertEquals(BigInteger("12500000"), goldHolding!!.spendableAtoms)
    }

    @Test
    fun repository_getWalletSummary_doesNotCacheFailedNonAuthoritativeZeroBalance() = runTest {
        val addr = testBech32m("mtc", 21, 98)
        val failMode = java.util.concurrent.atomic.AtomicBoolean(true)
        val hits = AtomicInteger(0)

        val mockHttp = buildMockHttpClient { req ->
            when (req.url.encodedPath) {
                "/api/v2/address/$addr" -> {
                    hits.incrementAndGet()
                    if (failMode.get()) {
                        503 to """{"error":"Indexing catch-up in progress"}"""
                    } else {
                        200 to """{"coin_balance":{"atoms":"42000000000000"},"locked_coin_balance":{"atoms":"0"},"transaction_history":["tx_rec"]}"""
                    }
                }
                "/api/v2/address/$addr/spendable-utxos",
                "/api/v2/address/$addr/all-utxos" -> {
                    if (failMode.get()) {
                        503 to """{"error":"Indexing catch-up in progress"}"""
                    } else {
                        200 to """[{"outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"tx_rec"}},"index":0},"utxo":{"type":"Transfer","destination":"$addr","value":{"type":"Coin","amount":{"atoms":"42000000000000"}}}}]"""
                    }
                }
                "/api/v2/address/$addr/delegations" -> 200 to "[]"
                else -> 404 to "{}"
            }
        }

        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = MintlayerRepository(
                trackedWalletDao = db.trackedWalletDao(),
                scope = scope,
                autoStartSimulation = false,
                httpClientOverride = mockHttp
            )
            // First lookup hits 503 -> returns 0 ML (non-authoritative)
            val failedSummary = repo.getWalletSummary(addr)
            assertEquals(0.0, failedSummary.liquidBalanceMl, 0.0001)
            val hitsAfterFail = hits.get()
            assertTrue(hitsAfterFail >= 1)

            // Server recovers immediately -> second getWalletSummary() MUST NOT return stale 0 ML cache for 60s!
            failMode.set(false)
            val recoveredSummary = repo.getWalletSummary(addr)
            assertTrue("Second lookup must bypass failed non-authoritative cache", hits.get() > hitsAfterFail)
            assertEquals(420.0, recoveredSummary.liquidBalanceMl, 0.001)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    // =========================================================================
    // 11. CORE v1.5.2 SCRIPT-HASH PAYMENT PROTECTION & READ-ONLY PARITY
    // =========================================================================

    @Test
    fun coreV152_scriptHashPaymentsBlockedAcrossSendCryptoAndBridge_whileReadOnlyExplorerAllows() = runTest {
        val validMtc = testBech32m("mtc", 21, 101)
        val validMptc = testBech32m("mptc", 35, 102)
        val validMmtc = testBech32m("mmtc", 21, 103)
        val scriptHashMstc = testBech32m("mstc", 33, 104)
        val legacyScriptHashMshc = testBech32m("mshc", 33, 105)
        val tokenId = testBech32m("mmltk", 32, 106)

        assertTrue(MintlayerBech32mCodec.isScriptHashAddress(scriptHashMstc))
        assertTrue(MintlayerBech32mCodec.isScriptHashAddress(legacyScriptHashMshc))
        assertFalse(MintlayerBech32mCodec.isScriptHashAddress(validMtc))
        assertFalse(MintlayerBech32mCodec.isScriptHashAddress(validMptc))
        assertFalse(MintlayerBech32mCodec.isScriptHashAddress(validMmtc))

        // 1. Read-only validation & Explorer classification STILL accept mstc1, mmtc1, mptc1
        assertTrue(MintlayerBech32mCodec.validate(scriptHashMstc).isValidMainnet)
        assertTrue(MintlayerBech32mCodec.validate(validMmtc).isValidMainnet)
        assertTrue(MintlayerBech32mCodec.validate(validMptc).isValidMainnet)
        assertTrue(MobileBlockExplorerEngine.classifyQuery(scriptHashMstc).isValid)
        assertTrue(MobileBlockExplorerEngine.classifyQuery(validMmtc).isValid)
        assertTrue(MobileBlockExplorerEngine.classifyQuery(validMptc).isValid)

        // 2. NativeMintlayerCryptoEngine.validateOutputsForConsensusV150 rejects ScriptHash outputs
        assertThrowsIllegalArgument("CoinTransfer to mstc1 must be rejected (Core v1.5.2)") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(TransferOutputSpec.CoinTransfer(scriptHashMstc, BigInteger("100000000000")))
            )
        }
        assertThrowsIllegalArgument("TokenTransfer to mshc1 must be rejected (Core v1.5.2)") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(TransferOutputSpec.TokenTransfer(legacyScriptHashMshc, tokenId, BigInteger.TEN))
            )
        }
        assertThrowsIllegalArgument("LockThenTransferCoins to mstc1 must be rejected (Core v1.5.2)") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(TransferOutputSpec.LockThenTransferCoins(scriptHashMstc, BigInteger("100000000000"), 7200L))
            )
        }
        assertThrowsIllegalArgument("CreateOrder concludeAddress to mstc1 must be rejected (Core v1.5.2)") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(
                    TransferOutputSpec.CreateOrder(
                        askAmountAtoms = BigInteger("100000000000"),
                        askTokenId = null,
                        giveAmountAtoms = BigInteger("50000000"),
                        giveTokenId = tokenId,
                        concludeAddress = scriptHashMstc
                    )
                )
            )
        }
        assertThrowsIllegalArgument("HtlcLock spendAddress to mstc1 must be rejected (Core v1.5.2)") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(
                    TransferOutputSpec.HtlcLock(
                        amountAtoms = BigInteger("100000000000"),
                        tokenId = null,
                        secretHashHex = "ab".repeat(32),
                        spendAddress = scriptHashMstc,
                        refundAddress = validMtc,
                        refundTimelockBlocks = 720L
                    )
                )
            )
        }
        assertThrowsIllegalArgument("HtlcLock refundAddress to mshc1 must be rejected (Core v1.5.2)") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(
                    TransferOutputSpec.HtlcLock(
                        amountAtoms = BigInteger("100000000000"),
                        tokenId = null,
                        secretHashHex = "ab".repeat(32),
                        spendAddress = validMtc,
                        refundAddress = legacyScriptHashMshc,
                        refundTimelockBlocks = 720L
                    )
                )
            )
        }
        val validPoolId = testBech32m("mpool", 32, 107)
        assertThrowsIllegalArgument("CreateDelegation ownerAddress to mstc1 must be rejected (Core v1.5.2)") {
            NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
                listOf(TransferOutputSpec.CreateDelegation(poolId = validPoolId, ownerAddress = scriptHashMstc))
            )
        }
        // Valid spendable destinations pass
        NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(
            listOf(
                TransferOutputSpec.CoinTransfer(validMtc, BigInteger("100000000000")),
                TransferOutputSpec.CoinTransfer(validMptc, BigInteger("100000000000")),
                TransferOutputSpec.CoinTransfer(validMmtc, BigInteger("100000000000"))
            )
        )

        // 3. MintlayerTransactionBuilder.prepareSendPlan blocks mstc1 / mshc1 and accepts mtc1 / mptc1 / mmtc1
        val builder = MintlayerTransactionBuilder(cryptoEngine = fakeCryptoEngine(), apiClient = null)
        val snap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = validMtc,
            nextUnusedReceiveAddress = validMtc,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = validMtc,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 810_000L,
            spendableMlAtoms = BigInteger("500000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList(),
            spendableUtxos = listOf(
                SpendableUtxoInputSpec(
                    sourceIdHex = "aa".repeat(32),
                    outputIndex = 0,
                    ownerAddress = validMtc,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    coinAtoms = BigInteger("500000000000")
                )
            )
        )
        val mstcSend = builder.prepareSendPlan(
            snapshot = snap,
            recipientAddress = scriptHashMstc,
            assetRequest = SendAssetRequest.NativeMl(BigInteger("100000000000")),
            feeRateOverrideAtomsPerKb = BigInteger("1000000000")
        )
        assertTrue("Sending to mstc1 must fail", mstcSend.isFailure)
        assertTrue(
            "Failure must explain Core v1.5.2 ScriptHash restriction: ${mstcSend.exceptionOrNull()?.message}",
            mstcSend.exceptionOrNull()?.message?.contains("script-hash", ignoreCase = true) == true
        )

        val mshcSend = builder.prepareSendPlan(
            snapshot = snap,
            recipientAddress = legacyScriptHashMshc,
            assetRequest = SendAssetRequest.NativeMl(BigInteger("100000000000")),
            feeRateOverrideAtomsPerKb = BigInteger("1000000000")
        )
        assertTrue("Sending to mshc1 must fail", mshcSend.isFailure)

        for (spendableDest in listOf(validMtc, validMptc, validMmtc)) {
            val okSend = builder.prepareSendPlan(
                snapshot = snap,
                recipientAddress = spendableDest,
                assetRequest = SendAssetRequest.NativeMl(BigInteger("100000000000")),
                feeRateOverrideAtomsPerKb = BigInteger("1000000000")
            )
            assertTrue("Sending to spendable $spendableDest must succeed: ${okSend.exceptionOrNull()?.message}", okSend.isSuccess)
        }

        // Valid non-sendable Mainnet identifiers (mpool1 / mpkc1) must return an unsupported-prefix error,
        // never MintlayerBech32mCodec's positive "Verified BIP-350 Bech32m Checksum" string
        val validMpkc = testBech32m("mpkc", 35, 108)
        for (nonSendable in listOf(validPoolId, validMpkc)) {
            val res = builder.prepareSendPlan(
                snapshot = snap,
                recipientAddress = nonSendable,
                assetRequest = SendAssetRequest.NativeMl(BigInteger("100000000000")),
                feeRateOverrideAtomsPerKb = BigInteger("1000000000")
            )
            assertTrue("Sending to non-sendable $nonSendable must fail", res.isFailure)
            val errMsg = res.exceptionOrNull()?.message.orEmpty()
            assertTrue("Expected unsupported-prefix message, got: $errMsg", errMsg.contains("Unsupported recipient prefix", ignoreCase = true))
            assertFalse("Must not surface positive Verified checksum diagnostic as error: $errMsg", errMsg.contains("Verified BIP-350", ignoreCase = true))
        }

        // 4. MintlayerBridgeOrchestrator rejects mstc1 / mshc1 for EVM_TO_MINTLAYER receiver
        val bridgeOrch = MintlayerBridgeOrchestrator(cryptoEngine = fakeCryptoEngine())
        val mlAsset = MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES.first { it.assetSymbol == "ML" }
        for (blockedRecv in listOf(scriptHashMstc, legacyScriptHashMshc)) {
            val bridgeRes = bridgeOrch.prepareBridgeTransfer(
                direction = BridgeDirection.EVM_TO_MINTLAYER,
                asset = mlAsset,
                amountDecimal = 200.0,
                receiverAddress = blockedRecv
            )
            assertTrue("EVM->ML bridge to $blockedRecv must fail", bridgeRes.isFailure)
            assertTrue(
                "Bridge error must mention script-hash restriction: ${bridgeRes.exceptionOrNull()?.message}",
                bridgeRes.exceptionOrNull()?.message?.contains("script-hash", ignoreCase = true) == true
            )
        }

        // 5. Compact Bech32m formatting & linked-address extraction support mstc1 and mmtc1
        val compactMstc = formatBech32mIdentifier(scriptHashMstc, Bech32mDisplayMode.COMPACT)
        val compactMmtc = formatBech32mIdentifier(validMmtc, Bech32mDisplayMode.COMPACT)
        assertTrue("COMPACT mode must compact mstc1 address: $compactMstc", compactMstc.contains("···"))
        assertTrue("COMPACT mode must compact mmtc1 address: $compactMmtc", compactMmtc.contains("···"))

        val context = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = MintlayerRepository(
                trackedWalletDao = db.trackedWalletDao(),
                scope = scope,
                autoStartSimulation = false
            )
            val extracted = repo.extractLinkedAddressesFromText(
                "Watch script-hash $scriptHashMstc and multisig $validMmtc plus pool key $validMptc"
            )
            assertTrue("extractLinkedAddressesFromText must extract mstc1", extracted.any { it.equals(scriptHashMstc, ignoreCase = true) })
            assertTrue("extractLinkedAddressesFromText must extract mmtc1", extracted.any { it.equals(validMmtc, ignoreCase = true) })
            assertTrue("extractLinkedAddressesFromText must extract mptc1", extracted.any { it.equals(validMptc, ignoreCase = true) })
        } finally {
            scope.cancel()
            db.close()
        }
    }

    private fun assertThrowsIllegalArgument(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
