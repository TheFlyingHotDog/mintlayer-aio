package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PoolOperatorWalletRole
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletAssetHolding
import com.example.wallet.WalletDelegationPosition
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * End-to-end regression suite running on Robolectric's real Android Main Looper
 * (`Dispatchers.Main.immediate`) verifying:
 *  1. P0 deterministic `job-identity` race fix across `syncNonCustodialWalletNow`,
 *     `syncPoolPayoutsDestinationNow`, `syncPoolOperatorWallet`, `refreshPoolOpsNow`, and
 *     `inspectWallet` (zero self-abort, zero stuck spinner, consecutive refreshes succeed).
 *  2. P1 `forceFullAudit = true` deep audit override, outgoing-spend preservation in
 *     `reconcilePartialWalletSnapshot`, and suppression of fake `"Live block #..."` status
 *     when Stage 1 fast-path fails completely.
 *  3. P2 `unlockApp()`, `setNavIndex(0)`, and `setWalletsHubSubTab(0)` stale-balance refresh.
 *  4. Track 5 accidental-tap ViewModel concurrency & non-overwrite guards (C1–C5):
 *     `wipePoolOperatorWallet`, `disconnectPoolOps`, `createOrImportPoolOperatorWallet`,
 *     `createOrImportNonCustodialWallet`, `createDedicatedPoolPayoutsMainAccount`,
 *     `pairPoolOpsWithCode`, and `pairPoolOpsManual`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletBalanceRefreshRegressionTest {

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val mnemonicC =
        "letter advice cage absurd amount doctor acoustic avoid letter advice cage above"
    private val validTlsPin = "ab".repeat(32)

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        clearAllWalletAndPoolOpsState()
    }

    @After
    fun tearDown() {
        clearAllWalletAndPoolOpsState()
    }

    private fun clearAllWalletAndPoolOpsState() {
        NonCustodialSnapshotCacheStore.clearAllWalletCaches(app)
        listOf(
            "ml_noncustodial_wallet_vault_v1",
            "ml_poolops_operator_payouts_vault_v1",
            "ml_poolops_operator_cold_vault_v1",
            "ml_pool_payouts_destination_prefs_v1",
            "ml_poolops_companion_store_v1",
            "ml_pool_operator_ui_prefs_v1",
            "mintlayer_aio_privacy_prefs_v1",
            "mintlayer_phone_notification_prefs",
            "mintlayer_verified_wallet_snapshots_v3"
        ).forEach { name ->
            app.getSharedPreferences(name, android.content.Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun deterministicBech32m(hrp: String, byteLen: Int, tagByte: Int, index: Int): String {
        val payload = ByteArray(byteLen) { pos ->
            when {
                pos == 0 && (hrp == "mtc" || hrp == "mmtc") -> 0x00.toByte()
                pos == 1 -> (tagByte and 0xFF).toByte()
                pos == 2 -> ((index shr 8) and 0xFF).toByte()
                pos == 3 -> (index and 0xFF).toByte()
                else -> (((tagByte + 17) * 31 + index * 13 + pos * 7) and 0xFF).toByte()
            }
        }
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun buildFakeCryptoEngine(): MintlayerCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val tag = digest[0].toInt() and 0xFF
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = digest.copyOf(),
                accountPubKeyBlob = digest.copyOf(),
                primaryReceiveAddress = deterministicBech32m("mtc", 21, tag, 0)
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String {
            val tag = (accountPubKeyBlob.firstOrNull()?.toInt() ?: 1) and 0xFF
            return deterministicBech32m("mtc", 21, tag, index)
        }

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String {
            val tag = (accountPubKeyBlob.firstOrNull()?.toInt() ?: 1) and 0xFF
            return deterministicBech32m("mtc", 21, tag, 10_000 + index)
        }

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

    private fun buildMockHttpClient(onRequest: (Request) -> Pair<Int, String>): OkHttpClient {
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

    private fun addressSummaryJson(liquidAtoms: BigInteger, txId: String = "aa".repeat(32)): String =
        """{"coin_balance":{"atoms":"$liquidAtoms"},"locked_coin_balance":{"atoms":"0"},"transaction_history":["$txId"]}"""

    private fun singleCoinUtxoArrayJson(address: String, atoms: BigInteger, txId: String = "aa".repeat(32)): String =
        """[{"outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"$txId"}},"index":0},"utxo":{"type":"Transfer","destination":"$address","value":{"type":"Coin","amount":{"atoms":"$atoms"}}}}]"""

    private fun awaitCondition(
        timeoutMs: Long = 15_000L,
        failureMessage: String,
        diagnostics: (() -> String)? = null,
        predicate: () -> Boolean
    ) {
        val start = System.currentTimeMillis()
        val deadline = start + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val ok = predicate()
        if (!ok) {
            val diagSuffix = runCatching { diagnostics?.invoke() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { " [$it]" }
                .orEmpty()
            assertTrue("$failureMessage (timed out after ${System.currentTimeMillis() - start}ms)$diagSuffix", false)
        }
    }

    private fun createTestViewModel(
        httpClient: OkHttpClient,
        cryptoEngine: MintlayerCryptoEngine = buildFakeCryptoEngine(),
        gapLimit: Int = 4
    ): MintlayerSurveillanceViewModel {
        return MintlayerSurveillanceViewModel(
            application = app,
            autoStartNetworkSync = false,
            httpClientOverride = httpClient,
            cryptoEngine = cryptoEngine,
            walletKeyProviderOverride = TestVaultKeyProviders.inMemoryWalletKeyProvider(),
            poolOpsKeyProviderOverride = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider(),
            hdSyncGapLimit = gapLimit
        )
    }

    // =========================================================================
    // 1. P0 DISPATCHERS.MAIN.IMMEDIATE JOB-IDENTITY RACE REGRESSION TESTS
    // =========================================================================

    @Test
    fun syncNonCustodialWalletNow_executesHttpClearsSpinnerAndRefreshesConsecutivelyOnMainImmediate() {
        val crypto = buildFakeCryptoEngine()
        val derived = crypto.deriveMainnetAccount(mnemonicA, null)
        val addr0 = derived.primaryReceiveAddress
        val balanceAtoms = AtomicReference(BigInteger("12500000000000")) // 125 ML
        val tipHeight = AtomicInteger(810_100)
        val addressHits = AtomicInteger(0)

        val mockHttp = buildMockHttpClient { req ->
            val path = req.url.encodedPath
            when {
                !req.url.host.contains("mintlayer", ignoreCase = true) -> 404 to "{}"
                path == "/api/v2/chain/tip" -> 200 to """{"block_height":${tipHeight.get()},"block_id":"0000abc"}"""
                path == "/api/v2/address/$addr0" -> {
                    addressHits.incrementAndGet()
                    200 to addressSummaryJson(balanceAtoms.get(), txId = "11".repeat(32))
                }
                path == "/api/v2/address/$addr0/spendable-utxos" || path == "/api/v2/address/$addr0/all-utxos" ->
                    200 to singleCoinUtxoArrayJson(addr0, balanceAtoms.get(), txId = "11".repeat(32))
                path.endsWith("/delegations") -> 200 to "[]"
                path.startsWith("/api/v2/order") -> 200 to "[]"
                path.startsWith("/api/v2/transaction/") -> 404 to "{}"
                else -> 404 to "{}"
            }
        }

        val vm = createTestViewModel(httpClient = mockHttp, cryptoEngine = crypto, gapLimit = 3)
        try {
            val importDone = AtomicReference<Result<*>?>(null)
            vm.createOrImportNonCustodialWallet(
                rawMnemonic = mnemonicA,
                walletName = "Main Wallet",
                backupVerified = true
            ) { res -> importDone.set(res) }

            awaitCondition(
                failureMessage = "Initial wallet import + sync must complete and clear spinner",
                diagnostics = {
                    "importDone=${importDone.get()} snap=${vm.nonCustodialSnapshot.value != null} syncing=${vm.isSyncingNonCustodialWallet.value} status=${vm.nonCustodialStatusMessage.value} addrHits=${addressHits.get()}"
                }
            ) {
                importDone.get()?.isSuccess == true &&
                    vm.nonCustodialSnapshot.value != null &&
                    !vm.isSyncingNonCustodialWallet.value
            }

            assertTrue("Must have executed HTTP requests to /address/$addr0", addressHits.get() >= 1)
            assertEquals(BigInteger("12500000000000"), vm.nonCustodialSnapshot.value!!.spendableMlAtoms)
            assertFalse("Spinner must be cleared after sync completes", vm.isSyncingNonCustodialWallet.value)

            // Mutate on-chain balance (simulate incoming 75 ML -> 200 ML) and trigger consecutive manual refresh
            val hitsBeforeRefresh = addressHits.get()
            balanceAtoms.set(BigInteger("20000000000000"))
            tipHeight.set(810_105)
            vm.syncNonCustodialWalletNow(forceFullAudit = true)

            awaitCondition(
                failureMessage = "Second consecutive refresh must execute and reflect 200 ML",
                diagnostics = {
                    "syncing=${vm.isSyncingNonCustodialWallet.value} spendable=${vm.nonCustodialSnapshot.value?.spendableMlAtoms} status=${vm.nonCustodialStatusMessage.value} addrHits=${addressHits.get()}"
                }
            ) {
                !vm.isSyncingNonCustodialWallet.value &&
                    vm.nonCustodialSnapshot.value?.spendableMlAtoms == BigInteger("20000000000000")
            }

            assertTrue("Second refresh must hit Mainnet API v2", addressHits.get() > hitsBeforeRefresh)
            assertEquals(810_105L, vm.nonCustodialSnapshot.value!!.chainTipHeight)
            assertFalse("Spinner must not remain stuck after second refresh", vm.isSyncingNonCustodialWallet.value)
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun forceFullAudit_discoversNewlyFundedDeepAddressEvenWithin30MinWindow() {
        val crypto = buildFakeCryptoEngine()
        val derived = crypto.deriveMainnetAccount(mnemonicA, null)
        val addr0 = derived.primaryReceiveAddress
        // Index 6 is beyond Stage 1 fast-path frontier (nextUnused=1 -> probes 1..4)
        val deepAddr6 = crypto.deriveReceivingAddress(derived.accountPubKeyBlob, 6)
        val deepAddrFunded = AtomicReference(false)

        val mockHttp = buildMockHttpClient { req ->
            val path = req.url.encodedPath
            when {
                !req.url.host.contains("mintlayer", ignoreCase = true) -> 404 to "{}"
                path == "/api/v2/chain/tip" -> 200 to """{"block_height":810200,"block_id":"0000def"}"""
                path == "/api/v2/address/$addr0" ->
                    200 to addressSummaryJson(BigInteger("5000000000000"), txId = "21".repeat(32))
                path == "/api/v2/address/$addr0/spendable-utxos" || path == "/api/v2/address/$addr0/all-utxos" ->
                    200 to singleCoinUtxoArrayJson(addr0, BigInteger("5000000000000"), txId = "21".repeat(32))
                deepAddrFunded.get() && path == "/api/v2/address/$deepAddr6" ->
                    200 to addressSummaryJson(BigInteger("3000000000000"), txId = "22".repeat(32))
                deepAddrFunded.get() && (path == "/api/v2/address/$deepAddr6/spendable-utxos" || path == "/api/v2/address/$deepAddr6/all-utxos") ->
                    200 to singleCoinUtxoArrayJson(deepAddr6, BigInteger("3000000000000"), txId = "22".repeat(32))
                path.endsWith("/delegations") -> 200 to "[]"
                path.startsWith("/api/v2/order") -> 200 to "[]"
                else -> 404 to "{}"
            }
        }

        // Gap limit 8 ensures Stage 2 deep scan reaches index 6 while Stage 1 fast-path only checks 0..4
        val vm = createTestViewModel(httpClient = mockHttp, cryptoEngine = crypto, gapLimit = 8)
        try {
            vm.createOrImportNonCustodialWallet(rawMnemonic = mnemonicA, backupVerified = true)
            awaitCondition(failureMessage = "Initial complete sync must finish with 50 ML") {
                !vm.isSyncingNonCustodialWallet.value &&
                    vm.nonCustodialSnapshot.value?.isCompleteGapVerified == true &&
                    vm.nonCustodialSnapshot.value?.spendableMlAtoms == BigInteger("5000000000000")
            }

            // Fund deep address index 6 right after a fresh full audit (< 30 min old)
            deepAddrFunded.set(true)
            vm.syncNonCustodialWalletNow(forceFullAudit = true)

            awaitCondition(failureMessage = "forceFullAudit=true must force Stage 2 deep scan and discover 30 ML at index 6") {
                !vm.isSyncingNonCustodialWallet.value &&
                    vm.nonCustodialSnapshot.value?.spendableMlAtoms == BigInteger("8000000000000")
            }
            assertEquals(BigInteger("8000000000000"), vm.nonCustodialSnapshot.value!!.spendableMlAtoms)
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun siblingSyncCoroutines_payoutsDestPoolOperatorPoolOpsAndInspectWallet_executeAndClearSpinners() {
        val crypto = buildFakeCryptoEngine()
        val mainDerived = crypto.deriveMainnetAccount(mnemonicA, null)
        val coldDerived = crypto.deriveMainnetAccount(mnemonicB, null)
        val mainAddr0 = mainDerived.primaryReceiveAddress
        val coldAddr0 = coldDerived.primaryReceiveAddress
        val poolOpsHits = AtomicInteger(0)
        val coldHits = AtomicInteger(0)

        val mockHttp = buildMockHttpClient { req ->
            val path = req.url.encodedPath
            when {
                req.url.host == "poolops.example.com" && path == "/api/poolops/v1/health" -> {
                    poolOpsHits.incrementAndGet()
                    200 to """{"schema_version":1,"node_id":"node-1","network":"mainnet","node_version":"1.5.1","status":"HEALTHY","sync":{"is_synced":true,"is_initial_block_download":false,"best_block_height":810500,"peer_count":20}}"""
                }
                req.url.host == "poolops.example.com" && path == "/api/poolops/v1/pools" -> 200 to "[]"
                !req.url.host.contains("mintlayer", ignoreCase = true) -> 404 to "{}"
                path == "/api/v2/chain/tip" -> 200 to """{"block_height":810500,"block_id":"0000fff"}"""
                path == "/api/v2/address/$mainAddr0" ->
                    200 to addressSummaryJson(BigInteger("9000000000000"), txId = "31".repeat(32))
                path == "/api/v2/address/$mainAddr0/spendable-utxos" || path == "/api/v2/address/$mainAddr0/all-utxos" ->
                    200 to singleCoinUtxoArrayJson(mainAddr0, BigInteger("9000000000000"), txId = "31".repeat(32))
                path == "/api/v2/address/$coldAddr0" -> {
                    coldHits.incrementAndGet()
                    200 to addressSummaryJson(BigInteger("4000000000000"), txId = "32".repeat(32))
                }
                path == "/api/v2/address/$coldAddr0/spendable-utxos" || path == "/api/v2/address/$coldAddr0/all-utxos" ->
                    200 to singleCoinUtxoArrayJson(coldAddr0, BigInteger("4000000000000"), txId = "32".repeat(32))
                path.endsWith("/delegations") -> 200 to "[]"
                path.startsWith("/api/v2/order") -> 200 to "[]"
                else -> 404 to "{}"
            }
        }

        val vm = createTestViewModel(httpClient = mockHttp, cryptoEngine = crypto, gapLimit = 3)
        try {
            // 1. Main wallet + Pool Payouts destination sync
            vm.createOrImportNonCustodialWallet(rawMnemonic = mnemonicA, backupVerified = true)
            awaitCondition(
                failureMessage = "Main wallet initial sync must finish",
                diagnostics = {
                    "snap=${vm.nonCustodialSnapshot.value != null} syncing=${vm.isSyncingNonCustodialWallet.value} status=${vm.nonCustodialStatusMessage.value} prof=${vm.nonCustodialVaultProfile.value?.accountId}"
                }
            ) {
                !vm.isSyncingNonCustodialWallet.value && vm.nonCustodialSnapshot.value != null
            }
            vm.syncPoolPayoutsDestinationNow()
            awaitCondition(
                failureMessage = "syncPoolPayoutsDestinationNow must finish and clear isSyncing",
                diagnostics = { "payouts=${vm.poolPayoutsDestinationState.value}" }
            ) {
                !vm.poolPayoutsDestinationState.value.isSyncing &&
                    vm.poolPayoutsDestinationState.value.snapshot?.spendableMlAtoms == BigInteger("9000000000000")
            }

            // 2. Pool Operator Cold Decommission wallet sync
            val coldCreated = AtomicReference<Result<*>?>(null)
            vm.createOrImportPoolOperatorWallet(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                rawMnemonic = mnemonicB,
                backupVerified = true
            ) { coldCreated.set(it) }
            awaitCondition(
                failureMessage = "Cold decommission sync must finish and clear isSyncing",
                diagnostics = {
                    "coldCreated=${coldCreated.get()} err=${coldCreated.get()?.exceptionOrNull()?.stackTraceToString()} state=${vm.coldDecommWalletState.value} coldHits=${coldHits.get()}"
                }
            ) {
                coldCreated.get()?.isSuccess == true &&
                    !vm.coldDecommWalletState.value.isSyncing &&
                    vm.coldDecommWalletState.value.snapshot?.spendableMlAtoms == BigInteger("4000000000000")
            }
            assertTrue("Cold decommission sync must hit API v2", coldHits.get() >= 1)

            // 3. PoolOps companion manual refresh
            val pairedRes = AtomicReference<Result<*>?>(null)
            vm.pairPoolOpsManual(
                baseUrl = "https://poolops.example.com:8443",
                bearerToken = "mlpo_live_test_token_123",
                nodeId = "node-1",
                label = "Primary Node",
                certFingerprintSha256 = validTlsPin
            ) { pairedRes.set(it) }
            assertTrue("PoolOps manual pair must succeed", pairedRes.get()?.isSuccess == true)
            vm.setPoolOpsForegroundActive(false) // Stop background poll loop so we test explicit refreshPoolOpsNow
            val hitsBefore = poolOpsHits.get()
            vm.refreshPoolOpsNow()
            awaitCondition(
                failureMessage = "refreshPoolOpsNow must complete and clear isSyncingPoolOps",
                diagnostics = {
                    "syncing=${vm.isSyncingPoolOps.value} hits=${poolOpsHits.get()} hitsBefore=$hitsBefore health=${vm.poolOpsHealth.value} status=${vm.poolOpsStatusMessage.value}"
                }
            ) {
                !vm.isSyncingPoolOps.value && poolOpsHits.get() > hitsBefore && vm.poolOpsHealth.value != null
            }

            // 4. inspectWallet on Main.immediate
            vm.inspectWallet(mainAddr0)
            awaitCondition(
                failureMessage = "inspectWallet must complete and clear isLoadingWallet",
                diagnostics = {
                    "loading=${vm.isLoadingWallet.value} inspected=${vm.inspectedWallet.value?.address}"
                }
            ) {
                !vm.isLoadingWallet.value && vm.inspectedWallet.value?.address.equals(mainAddr0, ignoreCase = true)
            }
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun unlockAppAndNavReturn_refreshStaleWalletAndNeverEmitFakeLiveBlockOnFastPathFailure() {
        val crypto = buildFakeCryptoEngine()
        val derived = crypto.deriveMainnetAccount(mnemonicA, null)
        val addr0 = derived.primaryReceiveAddress
        val return503All = AtomicReference(false)
        val apiHits = AtomicInteger(0)

        val mockHttp = buildMockHttpClient { req ->
            val path = req.url.encodedPath
            when {
                !req.url.host.contains("mintlayer", ignoreCase = true) -> 404 to "{}"
                return503All.get() && path.startsWith("/api/v2/address/") -> {
                    apiHits.incrementAndGet()
                    503 to """{"error":"Indexing catch-up in progress"}"""
                }
                path == "/api/v2/chain/tip" -> 200 to """{"block_height":810900,"block_id":"0000aaa"}"""
                path == "/api/v2/address/$addr0" -> {
                    apiHits.incrementAndGet()
                    200 to addressSummaryJson(BigInteger("10000000000000"), txId = "41".repeat(32))
                }
                path == "/api/v2/address/$addr0/spendable-utxos" || path == "/api/v2/address/$addr0/all-utxos" ->
                    200 to singleCoinUtxoArrayJson(addr0, BigInteger("10000000000000"), txId = "41".repeat(32))
                path.endsWith("/delegations") -> 200 to "[]"
                path.startsWith("/api/v2/order") -> 200 to "[]"
                else -> 404 to "{}"
            }
        }

        val vm = createTestViewModel(httpClient = mockHttp, cryptoEngine = crypto, gapLimit = 3)
        try {
            vm.createOrImportNonCustodialWallet(rawMnemonic = mnemonicA, backupVerified = true)
            awaitCondition(failureMessage = "Initial sync must populate snapshot") {
                !vm.isSyncingNonCustodialWallet.value && vm.nonCustodialSnapshot.value != null
            }
            val accountId = vm.nonCustodialVaultProfile.value!!.accountId
            // Age the cached snapshot by 60s and force all address endpoints to return catch-up 503
            val staleSnap = vm.nonCustodialSnapshot.value!!.copy(
                syncedAtMs = System.currentTimeMillis() - 60_000L
            )
            NonCustodialSnapshotCacheStore.saveMlSnapshot(app, accountId, staleSnap)
            // Reload stale snapshot via switchWalletAccount? Instead test unlockApp() after forcing 503:
            // Set syncedAtMs in ViewModel via re-creating ViewModel over the aged cache!
            vm.closeForTest()

            return503All.set(true)
            val hitsBeforeUnlock = apiHits.get()
            val vm2 = createTestViewModel(httpClient = mockHttp, cryptoEngine = crypto, gapLimit = 3)
            try {
                vm2.setAppLockEnabled(true)
                vm2.lockAppIfEnabled()
                assertTrue(vm2.isAppLocked.value)

                vm2.unlockApp()
                assertFalse(vm2.isAppLocked.value)

                awaitCondition(failureMessage = "unlockApp() must trigger fast-path refresh on stale cached snapshot") {
                    apiHits.get() > hitsBeforeUnlock && !vm2.isSyncingNonCustodialWallet.value
                }
                val status = vm2.nonCustodialStatusMessage.value.orEmpty()
                assertFalse(
                    "Fast-path failure with 0 verified addresses must NOT emit fake 'Live block #...': $status",
                    status.startsWith("Live block #", ignoreCase = true)
                )
                assertTrue(
                    "Expected honest cached/paused status message, got: $status",
                    status.contains("paused", ignoreCase = true) || status.contains("cached", ignoreCase = true)
                )

                // Now recover server & switch nav tab to 0 -> must trigger stale refresh!
                return503All.set(false)
                val hitsBeforeNav = apiHits.get()
                vm2.setNavIndex(2)
                vm2.setNavIndex(0)
                awaitCondition(failureMessage = "setNavIndex(0) must trigger stale fast-path refresh") {
                    apiHits.get() > hitsBeforeNav && !vm2.isSyncingNonCustodialWallet.value
                }
                assertTrue(
                    "Recovered fast-path refresh must display live block height",
                    vm2.nonCustodialStatusMessage.value.orEmpty().contains("810900")
                )
            } finally {
                vm2.closeForTest()
            }
        } finally {
            vm.closeForTest()
        }
    }

    // =========================================================================
    // 2. P1 PARTIAL SNAPSHOT RECONCILIATION (OUTGOING SPEND PRESERVATION)
    // =========================================================================

    @Test
    fun reconcilePartialWalletSnapshot_reflectsOutgoingSpendWhenFundedAddressesVerified_andProtectsMissingFundedAddr() {
        val addr0 = deterministicBech32m("mtc", 21, 9, 0)
        val addr1 = deterministicBech32m("mtc", 21, 9, 1)
        val token = WalletAssetHolding(
            tokenId = deterministicBech32m("mmltk", 32, 9, 1),
            symbol = "MLT",
            decimals = 6,
            spendableAtoms = BigInteger("1000000")
        )

        val previous = NonCustodialWalletSnapshot(
            primaryReceiveAddress = addr0,
            nextUnusedReceiveAddress = deterministicBech32m("mtc", 21, 9, 2),
            nextUnusedChangeAddress = deterministicBech32m("mtc", 21, 9, 10_000),
            nextUnusedReceiveIndex = 2,
            nextUnusedChangeIndex = 1,
            spendableMlAtoms = BigInteger("10000000000000"), // 100 ML
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("10000000000000"), txHistoryIds = listOf("t1")),
                DerivedHdAddressState(addr1, HdChainType.EXTERNAL, 1, liquidAtoms = BigInteger.ZERO)
            ),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = listOf(token),
            mergedTransactionIds = listOf("t1"),
            chainTipHeight = 810_000L,
            isCompleteGapVerified = true
        )

        // Case A: User spent 80 ML from addr0 -> incoming verified addr0=20 ML & addr1=0 ML,
        // then tail unused addr2 hit 503 catch-up (isCompleteGapVerified = false).
        val incomingAfterSpend = previous.copy(
            spendableMlAtoms = BigInteger("2000000000000"), // 20 ML
            derivedAddresses = listOf(
                DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("2000000000000"), txHistoryIds = listOf("t1", "t2")),
                DerivedHdAddressState(addr1, HdChainType.EXTERNAL, 1, liquidAtoms = BigInteger.ZERO)
            ),
            chainTipHeight = 810_005L,
            isCompleteGapVerified = false
        )
        val reconciledSpend = MintlayerSurveillanceViewModel.reconcilePartialWalletSnapshot(
            previous = previous,
            incoming = incomingAfterSpend
        )
        assertEquals(
            "Verified outgoing spend on addr0 MUST NOT snap back to stale 100 ML when only tail gap failed",
            BigInteger("2000000000000"),
            reconciledSpend.spendableMlAtoms
        )
        assertEquals(810_005L, reconciledSpend.chainTipHeight)
        assertEquals(1, reconciledSpend.tokenHoldings.size)

        // Case B: Previous had TWO funded addresses (addr0 = 60 ML, addr1 = 40 ML);
        // incoming partial scan is MISSING addr1 because it failed mid-scan.
        val previousTwoFunded = previous.copy(
            derivedAddresses = listOf(
                DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("6000000000000"), txHistoryIds = listOf("t1")),
                DerivedHdAddressState(addr1, HdChainType.EXTERNAL, 1, liquidAtoms = BigInteger("4000000000000"), txHistoryIds = listOf("t2"))
            )
        )
        val incomingMissingAddr1 = previousTwoFunded.copy(
            spendableMlAtoms = BigInteger("6000000000000"),
            derivedAddresses = listOf(
                DerivedHdAddressState(addr0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("6000000000000"), txHistoryIds = listOf("t1"))
            ),
            isCompleteGapVerified = false
        )
        val reconciledProtected = MintlayerSurveillanceViewModel.reconcilePartialWalletSnapshot(
            previous = previousTwoFunded,
            incoming = incomingMissingAddr1
        )
        assertEquals(
            "Partial scan missing a previously funded address MUST preserve previous 100 ML total",
            BigInteger("10000000000000"),
            reconciledProtected.spendableMlAtoms
        )
    }

    // =========================================================================
    // 3. TRACK 5 (C1–C5) VIEWMODEL CONCURRENCY & NON-OVERWRITE GUARDS
    // =========================================================================

    @Test
    fun track5_c1_c2_c3_c4_c5_viewModelConcurrencyAndNonOverwriteGuards() {
        val crypto = buildFakeCryptoEngine()
        val mockHttp = buildMockHttpClient { 404 to "{}" }
        val vm = createTestViewModel(httpClient = mockHttp, cryptoEngine = crypto, gapLimit = 2)
        try {
            // Setup Cold Decommission vault (C3 initial creation succeeds when vault does not exist)
            val initCold = AtomicReference<Result<*>?>(null)
            vm.createOrImportPoolOperatorWallet(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                rawMnemonic = mnemonicB,
                backupVerified = true
            ) { initCold.set(it) }
            awaitCondition(failureMessage = "Initial Cold Decommission creation must succeed") {
                initCold.get()?.isSuccess == true && vm.coldDecommWalletState.value.profile != null
            }
            val originalColdAddr = vm.coldDecommWalletState.value.profile!!.primaryReceiveAddress

            // C3: Attempting to overwrite an existing Pool Operator vault with default allowOverwriteExisting=false MUST fail closed!
            val overwriteBlocked = AtomicReference<Result<*>?>(null)
            vm.createOrImportPoolOperatorWallet(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                rawMnemonic = mnemonicC,
                backupVerified = true
            ) { overwriteBlocked.set(it) }
            awaitCondition(failureMessage = "C3 overwrite attempt without allowOverwriteExisting must fail") {
                overwriteBlocked.get() != null
            }
            assertTrue("C3 must fail closed when vault already exists", overwriteBlocked.get()!!.isFailure)
            assertEquals(
                "Existing Cold Decommission address must remain untouched on blocked overwrite",
                originalColdAddr,
                vm.coldDecommWalletState.value.profile!!.primaryReceiveAddress
            )

            // Pair PoolOps so we can test C2 disconnectPoolOps guard
            val pairOk = AtomicReference<Result<*>?>(null)
            vm.pairPoolOpsManual(
                baseUrl = "https://poolops.example.com:8443",
                bearerToken = "mlpo_live_guard_test",
                nodeId = "guard-node",
                label = "Guard Node",
                certFingerprintSha256 = validTlsPin
            ) { pairOk.set(it) }
            assertTrue(pairOk.get()?.isSuccess == true)
            assertNotNull(vm.poolOpsConfig.value)

            // Acquire txExecutionMutex -> C1, C2, C3, C4 MUST all refuse while broadcast is active
            assertTrue(vm.tryAcquireTxExecutionLockForTest())
            try {
                // C1: wipePoolOperatorWallet blocked during tx broadcast
                vm.wipePoolOperatorWallet(PoolOperatorWalletRole.COLD_DECOMMISSION)
                assertNotNull("C1 must preserve Cold Decommission vault during active broadcast", vm.coldDecommWalletState.value.profile)
                assertTrue(vm.coldDecommWalletState.value.statusMessage.orEmpty().contains("broadcast is in progress", ignoreCase = true))

                // C2: disconnectPoolOps blocked during tx broadcast
                vm.disconnectPoolOps()
                assertNotNull("C2 must preserve PoolOps pairing during active broadcast", vm.poolOpsConfig.value)
                assertTrue(vm.poolOpsStatusMessage.value.orEmpty().contains("broadcast is in progress", ignoreCase = true))

                // C3: createOrImportPoolOperatorWallet blocked during tx broadcast
                val c3TxBlocked = AtomicReference<Result<*>?>(null)
                vm.createOrImportPoolOperatorWallet(
                    role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                    rawMnemonic = mnemonicC,
                    allowOverwriteExisting = true
                ) { c3TxBlocked.set(it) }
                assertTrue("C3 must reject while txExecutionMutex is locked", c3TxBlocked.get()?.isFailure == true)

                // C4: createOrImportNonCustodialWallet & createDedicatedPoolPayoutsMainAccount blocked during tx broadcast
                val c4MainBlocked = AtomicReference<Result<*>?>(null)
                vm.createOrImportNonCustodialWallet(rawMnemonic = mnemonicA) { c4MainBlocked.set(it) }
                assertTrue("C4 createOrImportNonCustodialWallet must reject during broadcast", c4MainBlocked.get()?.isFailure == true)

                val c4PayoutsBlocked = AtomicReference<Result<*>?>(null)
                vm.createDedicatedPoolPayoutsMainAccount(rawMnemonic = mnemonicA) { c4PayoutsBlocked.set(it) }
                assertTrue("C4 createDedicatedPoolPayoutsMainAccount must reject during broadcast", c4PayoutsBlocked.get()?.isFailure == true)
            } finally {
                vm.releaseTxExecutionLockForTest()
            }

            // Acquire vaultMutationMutex -> C1, C3, C4 single-flight rejection
            assertTrue(vm.tryAcquireVaultMutationLockForTest())
            try {
                val c4Busy = AtomicReference<Result<*>?>(null)
                vm.createOrImportNonCustodialWallet(rawMnemonic = mnemonicA) { c4Busy.set(it) }
                awaitCondition(failureMessage = "C4 must fail single-flight when vaultMutationMutex is locked") {
                    c4Busy.get() != null
                }
                assertTrue(c4Busy.get()!!.isFailure)

                val c4PayoutsBusy = AtomicReference<Result<*>?>(null)
                vm.createDedicatedPoolPayoutsMainAccount(rawMnemonic = mnemonicA) { c4PayoutsBusy.set(it) }
                awaitCondition(failureMessage = "C4 payouts must fail single-flight when vaultMutationMutex is locked") {
                    c4PayoutsBusy.get() != null
                }
                assertTrue(c4PayoutsBusy.get()!!.isFailure)

                vm.wipePoolOperatorWallet(PoolOperatorWalletRole.COLD_DECOMMISSION)
                assertNotNull("C1 wipe must be serialized under vaultMutationMutex", vm.coldDecommWalletState.value.profile)
            } finally {
                vm.releaseVaultMutationLockForTest()
            }

            // Acquire poolOpsPairingMutex -> C5 single-flight guard on pairPoolOpsWithCode & pairPoolOpsManual (+ C2 disconnect)
            assertTrue(vm.tryAcquirePoolOpsPairingLockForTest())
            try {
                val codeBusy = AtomicReference<Result<*>?>(null)
                vm.pairPoolOpsWithCode(
                    baseUrl = "https://poolops.example.com:8443",
                    sixDigitCode = "123456",
                    certFingerprintSha256 = validTlsPin
                ) { codeBusy.set(it) }
                awaitCondition(failureMessage = "C5 pairPoolOpsWithCode must reject while pairing mutex is locked") {
                    codeBusy.get() != null
                }
                assertTrue(codeBusy.get()!!.isFailure)

                val manualBusy = AtomicReference<Result<*>?>(null)
                vm.pairPoolOpsManual(
                    baseUrl = "https://poolops.example.com:8443",
                    bearerToken = "mlpo_live_second_tap",
                    nodeId = "guard-node",
                    label = "Guard Node",
                    certFingerprintSha256 = validTlsPin
                ) { manualBusy.set(it) }
                assertTrue("C5 pairPoolOpsManual must reject while pairing mutex is locked", manualBusy.get()?.isFailure == true)

                vm.disconnectPoolOps()
                assertNotNull("disconnectPoolOps must wait/reject while pairing mutex is held", vm.poolOpsConfig.value)
            } finally {
                vm.releasePoolOpsPairingLockForTest()
            }

            // Once unlocked, C1 wipe, C2 disconnect, and C3 explicit allowOverwriteExisting=true all succeed cleanly
            val explicitOverwrite = AtomicReference<Result<*>?>(null)
            vm.createOrImportPoolOperatorWallet(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                rawMnemonic = mnemonicC,
                backupVerified = true,
                allowOverwriteExisting = true
            ) { explicitOverwrite.set(it) }
            awaitCondition(failureMessage = "C3 explicit allowOverwriteExisting=true must succeed") {
                explicitOverwrite.get()?.isSuccess == true &&
                    vm.coldDecommWalletState.value.profile?.primaryReceiveAddress != originalColdAddr
            }

            vm.wipePoolOperatorWallet(PoolOperatorWalletRole.COLD_DECOMMISSION)
            assertNull("C1 wipe must succeed once unlocked", vm.coldDecommWalletState.value.profile)

            vm.disconnectPoolOps()
            assertNull("C2 disconnectPoolOps must succeed once unlocked", vm.poolOpsConfig.value)
        } finally {
            vm.closeForTest()
        }
    }
}
