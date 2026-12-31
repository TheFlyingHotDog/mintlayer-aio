package com.example

import android.app.Application
import android.app.Notification
import androidx.core.app.NotificationCompat
import androidx.room.Database
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import com.example.data.local.AppDatabase
import com.example.data.local.AppPrivacyAndLockStore
import com.example.data.local.BackgroundAlertCheckpoints
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRule
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.AlertTransactionType
import com.example.data.model.ExchangeType
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.NetworkType as ModelNetworkType
import com.example.data.model.NotificationPreferences
import com.example.data.model.SurveillanceAlert
import com.example.data.model.WalletLabelType
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerApiV2Config
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerOutpoint
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.UtxoReconciliationStatus
import com.example.data.remote.VenueDiscoveryEngine
import com.example.data.repository.MintlayerRepository
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.notifications.QuietHoursConfig
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletAssetHolding
import com.example.wallet.WalletDexLockedOrder
import com.example.wallet.WalletHdIndexerPort
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletTransactionHistoryEngine
import com.example.worker.BackgroundAlertScheduler
import com.example.worker.BgChainSnapshot
import com.example.worker.BgMintlayerTxSample
import com.example.worker.OnChainAlertEvaluator
import com.example.worker.OnChainBackgroundAlertWorker
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 3 Pre-Mainnet Data-Layer, Sync, API v2, Bridge, Repository, Room Migration,
 * Lock-Screen Notification Privacy & Background Worker Regression Suite.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Wave3DataAndWorkerAuditTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AppPrivacyAndLockStore.setHideBalancesEnabled(app, false)
        AppPrivacyAndLockStore.setAppLockEnabled(app, false)
        MintlayerNotificationHelper.saveQuietHoursConfig(app, QuietHoursConfig(enabled = false))
    }

    @After
    fun tearDown() {
        AppPrivacyAndLockStore.setHideBalancesEnabled(app, false)
        AppPrivacyAndLockStore.setAppLockEnabled(app, false)
        MintlayerNotificationHelper.saveQuietHoursConfig(app, QuietHoursConfig(enabled = false))
    }

    private fun validMtcAddress(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x00 // PublicKeyHash variant tag
        payload[1] = (branch and 0xFF).toByte()
        payload[2] = ((index ushr 8) and 0xFF).toByte()
        payload[3] = (index and 0xFF).toByte()
        for (i in 4 until 21) payload[i] = ((i * 13 + branch * 7 + index) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private fun validMainnetId(hrp: String, seed: Int): String {
        val payload = ByteArray(32) { i -> ((i * 17 + seed * 31 + 5) and 0xFF).toByte() }
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private val fakeCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(64) { 1 }, ByteArray(33) { 2 }, validMtcAddress(0, 0))

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            validMtcAddress(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            validMtcAddress(1, index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 250L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("aa".repeat(32), "00", 250L)
    }

    private fun buildMockApiClient(
        config: MintlayerApiV2Config = MintlayerApiV2Config(maxRetries = 0, baseRetryDelayMs = 1L),
        handler: (okhttp3.Request) -> Pair<Int, String>
    ): MintlayerApiV2Client {
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return MintlayerApiV2Client(config = config, httpClient = mockHttp)
    }

    // =========================================================================
    // 1. P2-15: WalletHtlcPosition keeps lockValue nullable (no ?: 720L fabrication)
    // =========================================================================

    @Test
    fun p2_15_htlcLockValueStaysNullableWithout720Fabrication() = runBlocking {
        val addr0 = validMtcAddress(0, 0)
        val counterparty = validMtcAddress(0, 99)
        val htlcTxId = "ab".repeat(32)
        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 750_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address == addr0) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = 750_000L,
                        lockedAtoms = BigInteger("500000000000"),
                        htlcOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", htlcTxId, 0, true),
                                utxoType = "Htlc",
                                destination = addr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("500000000000"),
                                lockType = MintlayerLockType.HTLC_CONTRACT,
                                lockValue = null, // Missing lock value from indexer
                                htlcSecretHashHex = "11".repeat(32),
                                htlcSpendKey = counterparty,
                                htlcRefundKey = addr0,
                                htlcRefundLockKind = MintlayerLockType.FOR_BLOCK_COUNT
                            )
                        ),
                        transactionHistoryIds = listOf(htlcTxId)
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 3)
        val snap = engine.syncAccount(ByteArray(33) { 2 })

        assertEquals(1, snap.htlcPositions.size)
        val htlc = snap.htlcPositions.first()
        assertNull("Missing HTLC lockValue must stay null and NEVER be fabricated as 720L", htlc.refundTimelockBlocks)
        assertNull("HTLC lockValue alias must stay null", htlc.lockValue)
        assertNull("Remaining blocks must be null when lockValue is missing", htlc.remainingBlocksEstimate)
    }

    // =========================================================================
    // 2. P2-14: Staking unbonding FOR_BLOCK_COUNT resolves fundingBlockHeight & counts down
    // =========================================================================

    @Test
    fun p2_14_unbondingForBlockCountResolvesFundingHeightAndCountsDown() = runBlocking {
        val addr0 = validMtcAddress(0, 0)
        val unbondTxId = "cd".repeat(32)
        var currentTip = 745_000L

        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = currentTip
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address == addr0) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = currentTip,
                        lockedAtoms = BigInteger("10000000000000"),
                        lockedOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", unbondTxId, 0, true),
                                utxoType = "LockThenTransfer",
                                destination = addr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("10000000000000"),
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            )
                        ),
                        transactionHistoryIds = listOf(unbondTxId)
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
            override suspend fun fetchTransactionDetailJson(txId: String): JSONObject? {
                return if (txId.equals(unbondTxId, ignoreCase = true)) {
                    JSONObject().put("id", unbondTxId).put("block_height", 740_000L)
                } else null
            }
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 3)
        val snap1 = engine.syncAccount(ByteArray(33) { 2 })

        assertEquals(1, snap1.unbondingLocks.size)
        val lock1 = snap1.unbondingLocks.first()
        assertEquals(740_000L, lock1.fundingBlockHeight)
        assertEquals(
            "Remaining blocks must count down from fundingBlockHeight + 7200 - tip",
            2_200L,
            lock1.remainingBlocksEstimate
        )

        // Advance tip and verify fast-path refresh continues counting down
        currentTip = 746_500L
        val fastRes = engine.refreshFastPathWithReports(ByteArray(33) { 2 }, snap1)
        assertNotNull(fastRes)
        assertEquals(700L, fastRes!!.snapshot.unbondingLocks.first().remainingBlocksEstimate)
    }

    // =========================================================================
    // 3. P2-4: Mid-scan HTTP 429 marks incomplete & preserves indices/tokens/delegations
    // =========================================================================

    @Test
    fun p2_4_midScanHttp429MarksIncompleteAndPreservesIndicesTokensAndDelegations() = runBlocking {
        val addr0 = validMtcAddress(0, 0)
        val addr5 = validMtcAddress(0, 5)
        val tokenId = validMainnetId("mmltk", 1)
        val dlgId = validMainnetId("mdelg", 1)
        val poolId = validMainnetId("mpool", 1)
        var simulateRateLimit = false

        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 750_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                if (simulateRateLimit && address != addr0) {
                    return AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
                        httpStatus = 429
                    )
                }
                return when (address) {
                    addr0 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger("5000000000000"),
                        hasEmbeddedSpendableUtxos = true,
                        spendableAllOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", "aa".repeat(32), 0, true),
                                utxoType = "Transfer",
                                destination = addr0,
                                isTokenV1 = false,
                                coinAtoms = BigInteger("5000000000000")
                            )
                        ),
                        transactionHistoryIds = listOf("aa".repeat(32))
                    )
                    addr5 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger.ZERO,
                        hasEmbeddedSpendableUtxos = true,
                        spendableAllOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", "bb".repeat(32), 0, true),
                                utxoType = "Transfer",
                                destination = addr5,
                                isTokenV1 = true,
                                tokenId = tokenId,
                                rawTokenAtoms = BigInteger("42000000")
                            )
                        ),
                        transactionHistoryIds = listOf("bb".repeat(32))
                    )
                    else -> AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray? {
                if (simulateRateLimit) return null
                return if (address == addr0) {
                    JSONArray().put(
                        JSONObject()
                            .put("delegation_id", dlgId)
                            .put("pool_id", poolId)
                            .put("spend_destination", addr0)
                            .put("balance", JSONObject().put("atoms", "20000000000000"))
                    )
                } else JSONArray()
            }
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("USDT", 6, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 6, batchSize = 2)
        val completeSnap = engine.syncAccount(ByteArray(33) { 2 })
        assertTrue(completeSnap.isCompleteGapVerified)
        assertEquals(6, completeSnap.nextUnusedReceiveIndex)
        assertEquals(1, completeSnap.tokenHoldings.size)
        assertEquals(BigInteger("42000000"), completeSnap.tokenHoldings.first().spendableAtoms)
        assertEquals(1, completeSnap.delegations.size)

        // Now hit HTTP 429 mid-scan & on delegations
        simulateRateLimit = true
        val partialSnap = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = completeSnap)
        assertFalse("Partial 429 scan MUST set isCompleteGapVerified = false", partialSnap.isCompleteGapVerified)
        assertEquals("Receive index must NOT regress on incomplete scan", 6, partialSnap.nextUnusedReceiveIndex)
        assertEquals("Previously verified token holding must NOT be clobbered", 1, partialSnap.tokenHoldings.size)
        assertEquals(BigInteger("42000000"), partialSnap.tokenHoldings.first().spendableAtoms)
        assertEquals("Previously verified delegation must NOT be wiped", 1, partialSnap.delegations.size)
    }

    // =========================================================================
    // 4. P2-13 & P3-3: Truncated DEX pages, fast-path order detail with real decimals, >200 HD cap
    // =========================================================================

    @Test
    fun p2_13_dexTruncatedPagesAndFastPathUseDirectLookupAndRealTokenDecimals() = runBlocking {
        val addr0 = validMtcAddress(0, 0)
        val usdtTokenId = validMainnetId("mmltk", 2)
        val trackedOrderId = validMainnetId("mordr", 1)

        // Full 100-item pages of unrelated orders simulate pagination truncation past 500 orders
        val unrelatedPage = JSONArray().apply {
            for (i in 0 until 100) {
                put(
                    JSONObject()
                        .put("order_id", validMainnetId("mordr", 10 + i))
                        .put("conclude_destination", validMtcAddress(0, 999))
                        .put("give_currency", JSONObject().put("type", "Coin"))
                        .put("ask_currency", JSONObject().put("type", "Coin"))
                        .put("give_balance", JSONObject().put("atoms", "100000000000"))
                )
            }
        }
        val liveTrackedOrderDetail = JSONObject()
            .put("order_id", trackedOrderId)
            .put("conclude_destination", addr0)
            .put("give_currency", JSONObject().put("type", "Token").put("token_id", usdtTokenId))
            .put("ask_currency", JSONObject().put("type", "Coin"))
            .put("give_balance", JSONObject().put("decimal", "25.5")) // 6-decimal token -> 25_500_000 atoms
            .put("ask_balance", JSONObject().put("atoms", "5000000000000"))
            .put("initially_given", JSONObject().put("decimal", "50"))
            .put("initially_asked", JSONObject().put("atoms", "10000000000000"))
            .put("next_nonce", 2L)

        var returnNullDetail = false
        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 760_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
                if (address == addr0) {
                    AddressUtxoReconciliationReport(
                        address = addr0,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger("1000000000000"),
                        transactionHistoryIds = listOf("dd".repeat(32))
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = unrelatedPage
            override suspend fun fetchOrderDetail(orderId: String): JSONObject? {
                if (returnNullDetail) return null
                return if (orderId == trackedOrderId) liveTrackedOrderDetail else null
            }
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("USDT", 6, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val prevSnapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = addr0,
            nextUnusedReceiveAddress = validMtcAddress(0, 1),
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = validMtcAddress(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 759_000L,
            spendableMlAtoms = BigInteger("1000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, BigInteger("1000000000000"), BigInteger.ZERO, listOf("dd".repeat(32)))),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = listOf(
                WalletDexLockedOrder(
                    orderId = trackedOrderId,
                    concludeDestination = addr0,
                    lockedMlAtoms = BigInteger.ZERO,
                    giveSymbol = "USDT",
                    askSymbol = "ML",
                    giveTokenId = usdtTokenId,
                    askTokenId = null,
                    giveDecimals = 6,
                    askDecimals = 11,
                    initiallyGivenAtoms = BigInteger("50000000"),
                    initiallyAskedAtoms = BigInteger("10000000000000"),
                    remainingGiveAtoms = BigInteger("50000000"),
                    remainingAskAtoms = BigInteger("10000000000000"),
                    nextNonce = 1L
                )
            ),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf("dd".repeat(32))
        )

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 3)
        val synced = engine.syncAccount(ByteArray(33) { 2 }, previousSnapshot = prevSnapshot)
        assertEquals("Truncated order pagination must query known order directly and keep it open", 1, synced.dexLockedOrders.size)
        val ord = synced.dexLockedOrders.first()
        assertEquals("6-decimal token must scale by 10^6, NOT 10^11", BigInteger("25500000"), ord.remainingGiveAtoms)
        assertEquals(6, ord.giveDecimals)
        assertEquals(2L, ord.nextNonce)

        // Fast-path sync when detail lookup returns null must NOT falsely conclude the order
        returnNullDetail = true
        val fastRes = engine.refreshFastPathWithReports(ByteArray(33) { 2 }, synced)
        assertNotNull(fastRes)
        assertEquals(1, fastRes!!.snapshot.dexLockedOrders.size)
        assertEquals(trackedOrderId, fastRes.snapshot.dexLockedOrders.first().orderId)
    }

    @Test
    fun p3_3_walletHdDiscoveryCapRaisedPast200WithStrictGapLimit() = runBlocking {
        assertTrue(
            "DEFAULT_MAX_INDICES_PER_BRANCH should exceed old 200 cap",
            WalletHdSyncEngine.DEFAULT_MAX_INDICES_PER_BRANCH >= 2_000
        )
        val activeIndices = (0..225 step 15).toSet()
        val activeAddrs = activeIndices.map { validMtcAddress(0, it) }.toSet()

        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 760_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
                if (address in activeAddrs) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        transactionHistoryIds = listOf("ee".repeat(32))
                    )
                } else {
                    AddressUtxoReconciliationReport(address, UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS, 404)
                }
            override suspend fun fetchSpendableUtxos(address: String) = emptyList<MintlayerParsedUtxo>()
            override suspend fun fetchDelegations(address: String): JSONArray = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String) = Triple("TKN", 8, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer, gapLimit = 20, batchSize = 10)
        val snap = engine.syncAccount(ByteArray(33) { 2 })
        assertEquals("Must discover heavily used wallet past index 200 up to 225", 226, snap.nextUnusedReceiveIndex)
        assertTrue(snap.isCompleteGapVerified)
    }

    // =========================================================================
    // 5. P2-7: WalletTransactionHistoryEngine resolves unheld historical token decimals
    // =========================================================================

    @Test
    fun p2_7_transactionHistoryResolvesUnheldHistoricalTokenDecimals() = runBlocking {
        val ownAddr = validMtcAddress(0, 0)
        val externalAddr = validMtcAddress(0, 50)
        val unheldTokenId = validMainnetId("mmltk", 7)
        val txId = "12".repeat(32)

        val txJson = JSONObject()
            .put("id", txId)
            .put("block_height", 760_100L)
            .put("block_id", "99".repeat(32))
            .put("timestamp", 1_760_000_000L)
            .put(
                "inputs",
                JSONArray().put(
                    JSONObject()
                        .put("input", JSONObject().put("input_type", "Utxo").put("source_id", "34".repeat(32)).put("index", 0))
                        .put(
                            "utxo",
                            JSONObject()
                                .put("type", "Transfer")
                                .put("destination", externalAddr)
                                .put(
                                    "value",
                                    JSONObject()
                                        .put("type", "TokenV1")
                                        .put("token_id", unheldTokenId)
                                        .put("amount", JSONObject().put("atoms", "15000000"))
                                )
                        )
                )
            )
            .put(
                "outputs",
                JSONArray().put(
                    JSONObject()
                        .put("type", "Transfer")
                        .put("destination", ownAddr)
                        .put(
                            "value",
                            JSONObject()
                                .put("type", "TokenV1")
                                .put("token_id", unheldTokenId)
                                .put("amount", JSONObject().put("atoms", "15000000"))
                        )
                )
            )

        val tokenMetaJson = JSONObject()
            .put("token_ticker", JSONObject().put("string", "USDT"))
            .put("number_of_decimals", 6)

        val mockApi = buildMockApiClient { req ->
            when {
                req.url.encodedPath.endsWith("/transaction/$txId") -> 200 to txJson.toString()
                req.url.encodedPath.endsWith("/token/$unheldTokenId") -> 200 to tokenMetaJson.toString()
                else -> 404 to "{}"
            }
        }

        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = ownAddr,
            nextUnusedReceiveAddress = validMtcAddress(0, 1),
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = validMtcAddress(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 760_105L,
            spendableMlAtoms = BigInteger.ZERO,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(ownAddr, HdChainType.EXTERNAL, 0, txHistoryIds = listOf(txId))),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(), // Token is NO LONGER held!
            mergedTransactionIds = listOf(txId)
        )

        val historyEngine = WalletTransactionHistoryEngine(apiClient = mockApi)
        val records = historyEngine.loadMergedWalletHistory(snapshot)
        assertEquals(1, records.size)
        val delta = records.first().tokenDeltas.single()
        assertEquals(unheldTokenId, delta.tokenId)
        assertEquals("USDT", delta.symbol)
        assertEquals("Historical unheld token must resolve real 6 decimals, not hardcoded 11", 6, delta.decimals)
        assertEquals(BigInteger("15000000"), delta.netAtoms)
        assertEquals("15", WalletAssetHolding.formatAtomsWithDecimals(delta.netAtoms, delta.decimals))
    }

    // =========================================================================
    // 6. P2-16: Reject negative UTXO values & exact BigInteger/BigDecimal token math
    // =========================================================================

    @Test
    fun p2_16_apiV2AndRepositoryRejectNegativeUtxosAndUseExactTokenMath() = runBlocking {
        val addr = validMtcAddress(0, 0)
        val tokId = validMainnetId("mmltk", 9)

        val utxosJson = JSONArray()
            .put(
                JSONObject()
                    .put("outpoint", JSONObject().put("source_id", JSONObject().put("type", "Transaction").put("content", JSONObject().put("tx_id", "aa".repeat(32)))).put("index", 0))
                    .put("utxo", JSONObject().put("type", "Transfer").put("destination", addr).put("value", JSONObject().put("type", "Coin").put("amount", JSONObject().put("atoms", "2000000000000"))))
            )
            .put(
                // Malicious negative coin UTXO MUST be rejected!
                JSONObject()
                    .put("outpoint", JSONObject().put("source_id", JSONObject().put("type", "Transaction").put("content", JSONObject().put("tx_id", "bb".repeat(32)))).put("index", 0))
                    .put("utxo", JSONObject().put("type", "Transfer").put("destination", addr).put("value", JSONObject().put("type", "Coin").put("amount", JSONObject().put("atoms", "-1500000000000"))))
            )
            .put(
                JSONObject()
                    .put("outpoint", JSONObject().put("source_id", JSONObject().put("type", "Transaction").put("content", JSONObject().put("tx_id", "cc".repeat(32)))).put("index", 0))
                    .put("utxo", JSONObject().put("type", "Transfer").put("destination", addr).put("value", JSONObject().put("type", "TokenV1").put("token_id", tokId).put("amount", JSONObject().put("atoms", "1000000"))))
            )
            .put(
                // Malicious negative token UTXO MUST be rejected!
                JSONObject()
                    .put("outpoint", JSONObject().put("source_id", JSONObject().put("type", "Transaction").put("content", JSONObject().put("tx_id", "dd".repeat(32)))).put("index", 0))
                    .put("utxo", JSONObject().put("type", "Transfer").put("destination", addr).put("value", JSONObject().put("type", "TokenV1").put("token_id", tokId).put("amount", JSONObject().put("atoms", "-900000"))))
            )

        val summaryJson = JSONObject()
            .put("coin_balance", JSONObject().put("atoms", "2000000000000"))
            .put("locked_coin_balance", JSONObject().put("atoms", "0"))
            .put("transaction_history", JSONArray())

        val mockApi = buildMockApiClient { req ->
            when {
                req.url.encodedPath.endsWith("/address/$addr") -> 200 to summaryJson.toString()
                req.url.encodedPath.endsWith("/address/$addr/spendable-utxos") -> 200 to utxosJson.toString()
                req.url.encodedPath.endsWith("/address/$addr/all-utxos") -> 200 to utxosJson.toString()
                req.url.encodedPath.endsWith("/token/$tokId") -> 200 to JSONObject()
                    .put("token_ticker", JSONObject().put("string", "USDC"))
                    .put("number_of_decimals", 6).toString()
                else -> 404 to "{}"
            }
        }

        val report = mockApi.reconcileAddressAccounting(addr)
        assertEquals(BigInteger("2000000000000"), report.liquidAtoms)
        assertEquals(1, report.spendableCoinUtxoCount)
        assertEquals(1, report.mls01Tokens.size)
        assertEquals(1.0, report.mls01Tokens.first().spendableBalance, 1e-9)

        // Exact BigInteger-to-BigDecimal conversion precision test
        assertEquals(
            BigDecimal("9007199254740993.000000").stripTrailingZeros(),
            mockApi.atomsToExactDecimal(BigInteger("9007199254740993000000"), 6).stripTrailingZeros()
        )

        // MintlayerRepository negative amount parsers must fail closed (return null)
        assertNull(MintlayerRepository.parseApiAmount(JSONObject().put("atoms", "-100")))
        assertNull(MintlayerRepository.parseApiAmount(JSONObject().put("decimal", "-5.25")))
        assertNull(MintlayerRepository.parseApiAmountAtoms(JSONObject().put("atoms", "-1")))
        assertNull(MintlayerRepository.parseTokenDecimalAmount(JSONObject().put("atoms", "-10"), 6))
        assertNull(MintlayerRepository.parseCurrencyAwareOrderAmount(JSONObject().put("decimal", "-1.5"), "Token", 6))
    }

    // =========================================================================
    // 7. P3-5 & P3-7: URL path-segment hardening, HTTPS enforcement, VenueDiscovery cleanup,
    //    and submitSignedTransaction 5xx/408/429 probe
    // =========================================================================

    @Test
    fun p3_5_urlBuilderEnforcesHttpsAndBlocksPathTraversalAndCmcParserRemoved() {
        val httpsClient = MintlayerApiV2Client()
        assertNotNull(httpsClient.buildApiUrl("chain", "tip"))
        assertNull("Path traversal segment '..' must be rejected", httpsClient.buildApiUrl("transaction", ".."))
        assertNull("Slash injection must be rejected", httpsClient.buildApiUrl("transaction", "abc/../../admin"))
        assertNull("Query smuggling in segment must be rejected", httpsClient.buildApiUrl("transaction", "abc?x=1"))
        assertNull("Fragment smuggling in segment must be rejected", httpsClient.buildApiUrl("transaction", "abc#frag"))

        val insecureClient = MintlayerApiV2Client(MintlayerApiV2Config(baseUrl = "http://api-server.mintlayer.org/api/v2"))
        assertNull("Cleartext http:// baseUrl must be rejected", insecureClient.buildApiUrl("chain", "tip"))

        val bridgeClient = MintlayerBridgeApiClient()
        assertEquals(
            "https://bridge-api.mintlayer.org/api/v1/bridge-request/uuid-123",
            bridgeClient.buildBridgeUrl("api", "v1", "bridge-request", "uuid-123").toString()
        )
        assertTrue(runCatching { bridgeClient.buildBridgeUrl("api", "v1", "bridge-request", "../fees") }.isFailure)
        assertTrue(runCatching { MintlayerBridgeApiClient(baseUrl = "http://bridge-api.mintlayer.org").buildBridgeUrl("api", "v1", "fees") }.isFailure)
        assertTrue(runCatching { MintlayerBridgeApiClient(baseUrl = "https://user:pass@bridge-api.mintlayer.org").buildBridgeUrl("api", "v1", "fees") }.isFailure)

        // VenueDiscoveryEngine P2-17 / P3-5 checks
        assertTrue(VenueDiscoveryEngine.buildDexScreenerSearchUrl("Mintlayer").isHttps)
        assertEquals(ExchangeType.MINTLAYER_DEX, VenueDiscoveryEngine.mapIdentifierToExchangeType("mintlayer_dex"))
        assertNull("Deprecated CEX identifier must not map to CEX", VenueDiscoveryEngine.mapIdentifierToExchangeType("gate_io"))
        assertTrue(
            "Dead CoinMarketCap parser must be removed from VenueDiscoveryEngine",
            VenueDiscoveryEngine::class.java.declaredMethods.none { it.name == "parseCoinMarketCapMarketPairsJson" }
        )
        val dexJson = """
            {"pairs":[{
              "chainId":"ethereum","dexId":"uniswap","pairAddress":"0x1234",
              "baseToken":{"symbol":"ML","name":"Mintlayer","address":"0xabcdef"},
              "quoteToken":{"symbol":"USDT","name":"Tether","address":"0xdac17f"},
              "priceUsd":"0.04","liquidity":{"usd":50000},"volume":{"h24":10000},
              "txns":{"h24":{"buys":5,"sells":4}},
              "url":"http://insecure.example.com/pool"
            }]}
        """.trimIndent()
        val (pools, _) = VenueDiscoveryEngine.parseDexScreenerBridgedPoolsJson(dexJson, 0.04)
        assertEquals(1, pools.size)
        assertEquals("Cleartext pairUrl must be stripped", "", pools.first().pairUrl)
    }

    @Test
    fun p3_7_submitSignedTransactionProbesExpectedTxIdOnAmbiguousHttp5xx408And429() = runBlocking {
        val expectedTxId = "ab".repeat(32)
        for (ambiguousCode in listOf(502, 408, 429)) {
            var probedTx = false
            val api = buildMockApiClient { req ->
                when {
                    req.method == "POST" && req.url.encodedPath.endsWith("/transaction") ->
                        ambiguousCode to """{"error":"gateway timeout / rate limit"}"""
                    req.method == "GET" && req.url.encodedPath.endsWith("/transaction/$expectedTxId") -> {
                        probedTx = true
                        200 to JSONObject().put("id", expectedTxId).toString()
                    }
                    else -> 404 to "{}"
                }
            }
            val res = api.submitSignedTransaction(signedTxHex = "deadbeef", expectedTxId = expectedTxId)
            assertTrue("HTTP $ambiguousCode must probe txid", probedTx)
            assertTrue("HTTP $ambiguousCode must recover as success when tx is in mempool/chain", res.isSuccess)
            assertEquals(expectedTxId, res.getOrThrow())
        }

        // Definitive 400 validation error must NOT probe and must fail closed
        var probedOn400 = false
        val api400 = buildMockApiClient { req ->
            when {
                req.method == "POST" -> 400 to """{"error":"invalid signature"}"""
                else -> {
                    probedOn400 = true
                    200 to "{}"
                }
            }
        }
        val res400 = api400.submitSignedTransaction(signedTxHex = "deadbeef", expectedTxId = expectedTxId)
        assertFalse("Definitive HTTP 400 rejection must not probe", probedOn400)
        assertTrue(res400.isFailure)
    }

    // =========================================================================
    // 8. P2-13: MintlayerRepository DEX pagination truncation preserves open orders
    // =========================================================================

    @Test
    fun p2_13_repositoryTruncatedDexPaginationDoesNotFalselyConcludeTrackedOrder() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            seenDexOrderDao = db.seenDexOrderDao(),
            scope = scope,
            autoStartSimulation = false
        )
        try {
            val orderId = validMainnetId("mordr", 42)
            val openOrderJson = JSONArray().put(
                JSONObject()
                    .put("order_id", orderId)
                    .put("conclude_destination", validMtcAddress(0, 1))
                    .put("give_currency", JSONObject().put("type", "Coin"))
                    .put("ask_currency", JSONObject().put("type", "Coin"))
                    .put("give_balance", JSONObject().put("atoms", "50000000000000"))
                    .put("ask_balance", JSONObject().put("atoms", "10000000000000"))
                    .put("initially_given", JSONObject().put("atoms", "50000000000000"))
                    .put("initially_asked", JSONObject().put("atoms", "10000000000000"))
            ).toString()

            // Establish baseline with the open order
            repo.ingestNativeDexOrdersJsonForTest(openOrderJson, allPagesComplete = true)
            assertEquals("OPEN ON-CHAIN ORDER", repo.peekSeenDexOrderForTest("api_order_$orderId")?.htlcState)

            // Truncated second page (allPagesComplete = false) omits orderId; must NOT falsely conclude it
            repo.ingestNativeDexOrdersJsonForTest("[]", allPagesComplete = false)
            assertEquals(
                "Truncated pagination must never falsely mark tracked order CONCLUDED/CANCELLED",
                "OPEN ON-CHAIN ORDER",
                repo.peekSeenDexOrderForTest("api_order_$orderId")?.htlcState
            )
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 9. P2-17: Room MIGRATION_1_2 -> 2_3 -> 3_4 -> 4_5 chain, exportSchema = true, no destructive wipe
    // =========================================================================

    @Test
    fun p2_17_roomMigrationsChainV1ToV4PreservesWatchlistAndExportsSchema() {
        // @Database has BINARY retention, so verify the KSP-exported v5 Room schema JSON directly
        val schemaFile = File("schemas/com.example.data.local.AppDatabase/5.json")
        assertTrue(
            "Room exportSchema = true must emit schema snapshot at ${schemaFile.absolutePath}",
            schemaFile.isFile && schemaFile.length() > 500L
        )
        val schemaJson = JSONObject(schemaFile.readText())
        assertEquals(5, schemaJson.getJSONObject("database").getInt("version"))

        val chain = AppDatabase.ALL_MIGRATIONS.map { it.startVersion to it.endVersion }
        assertEquals(listOf(1 to 2, 2 to 3, 3 to 4, 4 to 5), chain)

        // Execute real SQLite v1 -> v2 -> v3 -> v4 -> v5 migration on a legacy v1 tracked_wallets table
        val dbFile = File(app.cacheDir, "wave3_migration_test_${System.nanoTime()}.db")
        val watchedAddr = validMtcAddress(0, 7)
        try {
            val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(app)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `tracked_wallets` (
                                `address` TEXT NOT NULL,
                                `nickname` TEXT NOT NULL,
                                `category` TEXT NOT NULL,
                                PRIMARY KEY(`address`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `tracked_wallets` (`address`, `nickname`, `category`) VALUES (?, ?, ?)",
                            arrayOf(watchedAddr, "Treasury Cold Vault", "Whale")
                        )
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
            val helper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
            val sqliteDb = helper.writableDatabase
            try {
                AppDatabase.MIGRATION_1_2.migrate(sqliteDb)
                AppDatabase.MIGRATION_2_3.migrate(sqliteDb)
                AppDatabase.MIGRATION_3_4.migrate(sqliteDb)
                AppDatabase.MIGRATION_4_5.migrate(sqliteDb)
                // Re-running MIGRATION_4_5 must be safely idempotent via PRAGMA table_info guard
                AppDatabase.MIGRATION_4_5.migrate(sqliteDb)

                // Verify watched wallet row survived intact with migrated v2 + v5 columns
                sqliteDb.query(
                    "SELECT address, nickname, notes, alertOnWithdrawal, cachedBalance, isPinned, pinnedTimestamp FROM tracked_wallets"
                ).use { c ->
                    assertTrue("Existing watched wallet must survive v1->v5 migration", c.moveToFirst())
                    assertEquals(watchedAddr, c.getString(0))
                    assertEquals("Treasury Cold Vault", c.getString(1))
                    assertEquals("", c.getString(2))
                    assertEquals(1, c.getInt(3))
                    assertEquals(0.0, c.getDouble(4), 1e-9)
                    assertEquals(0, c.getInt(5))
                    assertEquals(0L, c.getLong(6))
                }

                // Verify v3 and v4 tables were created
                val tables = HashSet<String>()
                sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
                    while (c.moveToNext()) tables.add(c.getString(0))
                }
                assertTrue("discovered_venues table must exist", "discovered_venues" in tables)
                assertTrue("seen_dex_orders table must exist", "seen_dex_orders" in tables)
            } finally {
                sqliteDb.close()
                helper.close()
            }

            // Re-open a fresh v1 SQLite database via Room.databaseBuilder so RoomOpenDelegate.onValidateSchema
            // exercises the real v1 -> v5 migration chain end-to-end against compiled AppDatabase_Impl.
            val roomMigFile = File(app.cacheDir, "wave3_room_open_v1_to_v5_${System.nanoTime()}.db")
            try {
                val seedHelper = FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration.builder(app)
                        .name(roomMigFile.absolutePath)
                        .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                            override fun onCreate(db: SupportSQLiteDatabase) {
                                db.execSQL(
                                    """
                                    CREATE TABLE `tracked_wallets` (
                                        `address` TEXT NOT NULL,
                                        `nickname` TEXT NOT NULL,
                                        `category` TEXT NOT NULL,
                                        PRIMARY KEY(`address`)
                                    )
                                    """.trimIndent()
                                )
                                db.execSQL(
                                    "INSERT INTO `tracked_wallets` (`address`, `nickname`, `category`) VALUES (?, ?, ?)",
                                    arrayOf(watchedAddr, "Treasury Cold Vault", "Whale")
                                )
                            }
                            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                        })
                        .build()
                )
                seedHelper.writableDatabase.close()
                seedHelper.close()

                val migratedRoomDb = Room.databaseBuilder(
                    app,
                    AppDatabase::class.java,
                    roomMigFile.absolutePath
                )
                    .setJournalMode(androidx.room.RoomDatabase.JournalMode.TRUNCATE)
                    .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                    .allowMainThreadQueries()
                    .build()
                try {
                    val migratedRow = runBlocking { migratedRoomDb.trackedWalletDao().getWalletDirect(watchedAddr) }
                    assertNotNull("Room.databaseBuilder v1->v5 migration must preserve existing wallet row", migratedRow)
                    assertEquals(watchedAddr, migratedRow!!.address)
                    assertEquals("Treasury Cold Vault", migratedRow.nickname)
                    assertFalse(migratedRow.isPinned)
                    assertEquals(0L, migratedRow.pinnedTimestamp)
                    assertEquals(5, migratedRoomDb.openHelper.writableDatabase.version)
                } finally {
                    migratedRoomDb.close()
                }
            } finally {
                roomMigFile.delete()
                File("${roomMigFile.absolutePath}-wal").delete()
                File("${roomMigFile.absolutePath}-shm").delete()
            }
        } finally {
            dbFile.delete()
        }
    }

    @Test
    fun trackedWalletDao_ordersPinnedFirstAndUpdatesCaseInsensitivelyWithoutResurrectingDeletedRows() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.trackedWalletDao()
            val addrOld = validMtcAddress(1, 1)
            val addrMid = validMtcAddress(1, 2)
            val addrNew = validMtcAddress(1, 3)
            val addrMissing = validMtcAddress(1, 4)

            dao.insertWallet(
                TrackedWalletEntity(
                    address = addrOld,
                    nickname = "Older Wallet",
                    category = "Personal",
                    savedTimestamp = 1_000L
                )
            )
            dao.insertWallet(
                TrackedWalletEntity(
                    address = addrMid,
                    nickname = "Middle Wallet",
                    category = "Personal",
                    savedTimestamp = 2_000L
                )
            )
            dao.insertWallet(
                TrackedWalletEntity(
                    address = addrNew,
                    nickname = "Newer Wallet",
                    category = "Personal",
                    savedTimestamp = 3_000L
                )
            )

            // Default unpinned sort: newest savedTimestamp first
            assertEquals(
                listOf(addrNew, addrMid, addrOld),
                dao.getAllTrackedWallets().first().map { it.address }
            )

            // Case-insensitive pin update moves addrOld above newer unpinned rows
            dao.updatePinState(addrOld.uppercase(), isPinned = true, pinnedTimestamp = 10_000L)
            assertEquals(
                listOf(addrOld, addrNew, addrMid),
                dao.getAllTrackedWallets().first().map { it.address }
            )

            // More recently pinned addrMid floats above earlier-pinned addrOld
            dao.updatePinState(addrMid, isPinned = true, pinnedTimestamp = 20_000L)
            assertEquals(
                listOf(addrMid, addrOld, addrNew),
                dao.getAllTrackedWallets().first().map { it.address }
            )

            // Pure SQL updatePinState must never resurrect a deleted or missing row
            dao.deleteWallet(addrOld)
            dao.updatePinState(addrOld, isPinned = true, pinnedTimestamp = 30_000L)
            dao.updatePinState(addrMissing, isPinned = true, pinnedTimestamp = 30_000L)
            assertNull(dao.getWalletDirect(addrOld))
            assertNull(dao.getWalletDirect(addrMissing))
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 10. P2-8: Lock-screen privacy (VISIBILITY_PRIVATE + publicVersion) & Privacy Mode / App Lock
    // =========================================================================

    @Test
    fun p2_8_notificationsEnforcePrivateVisibilityPublicVersionAndPrivacyRedaction() {
        val secretAddr = validMtcAddress(0, 12)
        val alert = SurveillanceAlert(
            id = "alert_priv_1",
            timestamp = System.currentTimeMillis(),
            title = "Whale Transfer",
            message = "Moved 125,000.00 ML from $secretAddr",
            walletAddress = secretAddr,
            walletLabel = WalletLabelType.RETAIL,
            amountMl = 125_000.0,
            totalUsd = 5_000.0,
            exchange = ExchangeType.MINTLAYER_DEX,
            isWithdrawal = false,
            isSavedWallet = true,
            transactionType = AlertTransactionType.WALLET_TO_WALLET_TRANSFER,
            network = ModelNetworkType.MAINNET
        )
        val prefs = NotificationPreferences(phoneNotificationsEnabled = true)

        // Default (Privacy Mode OFF, App Lock OFF): still VISIBILITY_PRIVATE with redacted publicVersion!
        val normalNotif = MintlayerNotificationHelper.buildPhoneNotificationForAlert(app, alert, prefs)
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, normalNotif.visibility)
        assertNotNull("Must attach generic redacted publicVersion for lock screen", normalNotif.publicVersion)
        val pubTitle = normalNotif.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val pubText = normalNotif.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertEquals(MintlayerNotificationHelper.REDACTED_PUBLIC_TITLE, pubTitle)
        assertEquals(MintlayerNotificationHelper.REDACTED_PUBLIC_TEXT, pubText)
        assertFalse(pubText.contains(secretAddr))
        assertFalse(pubText.contains("125,000"))

        // Privacy Mode ON -> unlocked banner MUST redact amounts, addresses, and PoolOps hostnames
        AppPrivacyAndLockStore.setHideBalancesEnabled(app, true)
        val redactedAlertNotif = MintlayerNotificationHelper.buildPhoneNotificationForAlert(app, alert, prefs)
        val rTitle = redactedAlertNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val rText = redactedAlertNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val rBig = redactedAlertNotif.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertFalse("Redacted title must not leak amount/title", rTitle.contains("125,000"))
        assertFalse("Redacted text must not leak address", rText.contains(secretAddr))
        assertFalse("Redacted bigText must not leak address", rBig.contains(secretAddr))
        assertFalse("Redacted bigText must not leak amount", rBig.contains("125,000"))

        // App Lock ON (Hide Balances OFF) -> PoolOps background alert MUST ALSO be fully redacted
        AppPrivacyAndLockStore.setHideBalancesEnabled(app, false)
        AppPrivacyAndLockStore.setAppLockEnabled(app, true)
        val bgNotif = MintlayerNotificationHelper.buildBackgroundOnChainNotification(
            context = app,
            categoryShortBadge = "POOLOPS",
            title = "pool-prod-01.tail99.ts.net: Node Offline",
            summary = "Height #760000 • 40,000 ML pledge on 192.168.1.50",
            targetIdentifier = "node-prod-01"
        )
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, bgNotif.visibility)
        assertNotNull(bgNotif.publicVersion)
        val bgTitle = bgNotif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bgText = bgNotif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bgBig = bgNotif.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertFalse("Redacted bg title must not leak PoolOps host/label", bgTitle.contains("tail99.ts.net"))
        assertFalse("Redacted bg text must not leak IP/amount", bgText.contains("192.168.1.50") || bgText.contains("40,000"))
        assertFalse("Redacted bg bigText must not leak target nodeId", bgBig.contains("node-prod-01"))
    }

    // =========================================================================
    // 11. P2-17: BackgroundAlertScheduler, OnChainAlertEvaluator, Worker prioritization,
    //     unresolved tx handling & Quiet Hours
    // =========================================================================

    @Test
    fun p2_17_schedulerEvaluatorPrioritizationUnresolvedTxsAndQuietHours() {
        // 1. Periodic scheduler enforces BatteryNotLow + Connected network
        val periodicReq = BackgroundAlertScheduler.buildPeriodicWorkRequest(15L)
        assertTrue("Periodic background work must require BatteryNotLow", periodicReq.workSpec.constraints.requiresBatteryNotLow())
        assertEquals(NetworkType.CONNECTED, periodicReq.workSpec.constraints.requiredNetworkType)

        // 2. Evaluator: Wildcard default rule must NEVER shadow specific custom rules
        val whaleAddr = validMtcAddress(0, 88)
        val rules = listOf(
            OnChainAlertRule(
                id = "default_wallet_tx",
                title = "Default Wildcard Wallet Alert",
                category = OnChainAlertCategory.WALLET_TX,
                targetIdentifier = "",
                minAmountMl = 0.0,
                enabled = true
            ),
            OnChainAlertRule(
                id = "custom_whale_1",
                title = "Custom Whale Watch",
                category = OnChainAlertCategory.WALLET_TX,
                targetIdentifier = whaleAddr,
                minAmountMl = 500.0,
                enabled = true
            ),
            OnChainAlertRule(
                id = "custom_whale_2",
                title = "Custom Treasury Alert",
                category = OnChainAlertCategory.WALLET_TX,
                targetIdentifier = whaleAddr,
                minAmountMl = 100.0,
                enabled = true
            )
        )
        val evalOut = OnChainAlertEvaluator.evaluate(
            rules = rules,
            previous = BackgroundAlertCheckpoints(initializedBaseline = true, lastTipHeight = 760_000L),
            snapshot = BgChainSnapshot(
                currentTipHeight = 760_001L,
                mintlayerTxs = listOf(BgMintlayerTxSample("tx_whale_hit", whaleAddr, 1_000.0, "Received"))
            )
        )
        val firedRuleIds = evalOut.triggeredAlerts.map { it.ruleId }.toSet()
        assertTrue("Custom rule 1 must fire without being shadowed by wildcard", "custom_whale_1" in firedRuleIds)
        assertTrue("Custom rule 2 must fire independently", "custom_whale_2" in firedRuleIds)
        assertFalse("Generic wildcard default rule should not shadow specific custom rules", "default_wallet_tx" in firedRuleIds)

        // 3. Worker address prioritization: custom alert rule targets must NOT be starved behind saved wallets
        val savedWallets = (1..10).map { validMtcAddress(0, 100 + it) }
        val customTargets = (1..4).map { validMtcAddress(0, 200 + it) }
        val selected = OnChainBackgroundAlertWorker.selectPrioritizedTargets(
            customRuleTargets = customTargets,
            primaryTargets = listOf(validMtcAddress(0, 0)),
            savedWalletTargets = savedWallets,
            maxTotal = 12,
            reservedCustomSlots = 6
        )
        assertTrue("All 4 custom alert rule targets must be included", customTargets.all { it in selected })
        assertEquals(12, selected.size)

        // 4. Worker unresolved tx #4..#8 handling: never mark unresolved or failed txs as seen with 0.0
        val txIds = (1..8).map { "tx_new_$it" }
        val samples = OnChainBackgroundAlertWorker.resolveAddressTxSamples(
            address = whaleAddr,
            txIds = txIds,
            seenIds = emptySet(),
            resolveUnseenAmounts = true,
            maxDetailCalls = 3,
            fetchDetail = { txId, _ ->
                if (txId == "tx_new_2") null else 250.0 to "Received"
            }
        )
        assertEquals("Only actually resolved txs (#1 and #3) may be emitted", listOf("tx_new_1", "tx_new_3"), samples.map { it.txId })
        assertTrue("All emitted txs carry real resolved amounts", samples.all { it.amountMl == 250.0 })

        // 5. Quiet hours evaluation (overnight & daytime windows)
        val overnight = QuietHoursConfig(enabled = true, startHour = 22, endHour = 7)
        assertTrue(MintlayerNotificationHelper.isWithinQuietHours(overnight, 23))
        assertTrue(MintlayerNotificationHelper.isWithinQuietHours(overnight, 3))
        assertFalse(MintlayerNotificationHelper.isWithinQuietHours(overnight, 7))
        assertFalse(MintlayerNotificationHelper.isWithinQuietHours(overnight, 14))

        val daytime = QuietHoursConfig(enabled = true, startHour = 13, endHour = 15)
        assertTrue(MintlayerNotificationHelper.isWithinQuietHours(daytime, 13))
        assertTrue(MintlayerNotificationHelper.isWithinQuietHours(daytime, 14))
        assertFalse(MintlayerNotificationHelper.isWithinQuietHours(daytime, 15))
    }
}
