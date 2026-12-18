package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.NonCustodialWalletCard
import com.example.ui.components.StakingAndTxGlobalDialogsHost
import com.example.ui.components.TradeDexHtlcBridgeCard
import com.example.ui.dialogs.BitcoinHtlcBottomSheet
import com.example.ui.dialogs.BitcoinReceiveBottomSheet
import com.example.ui.dialogs.BitcoinSendBottomSheet
import com.example.ui.dialogs.TransactionDetailBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinTxOutputSpec
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BtcRbfMetadata
import com.example.wallet.DecodedTxInputItem
import com.example.wallet.DecodedTxOutputItem
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedBtcAddressState
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSwapChainLeg
import com.example.wallet.HtlcSwapLifecycleStatus
import com.example.wallet.HtlcSwapPersistenceStore
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.PendingSpentChain
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.PreparedBitcoinSendPlan
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import fr.acinq.bitcoin.Transaction
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BitcoinWalletUiAndViewModelAuditTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val externalRecipient = "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"
    private val externalRecipient2 = "bc1q7cyrfmck2ffu2ud3rn5l5a8yv6f0chkp0zpemf"

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        InAppAuthPromptGuard.resetForTests()
        clearAllStores()
    }

    @After
    fun tearDown() {
        InAppAuthPromptGuard.resetForTests()
        clearAllStores()
    }

    private fun clearAllStores() {
        NonCustodialSnapshotCacheStore.clearAllWalletCaches(app)
        app.getSharedPreferences("ml_non_custodial_vault_v1", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("ml_pool_payouts_vault_v1", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("ml_cold_decomm_vault_v1", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(HtlcSwapPersistenceStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun deterministicMtc(tagByte: Int, index: Int): String {
        val payload = ByteArray(21) { pos ->
            when (pos) {
                0 -> 0x00
                1 -> (tagByte and 0xFF).toByte()
                2 -> ((index shr 8) and 0xFF).toByte()
                3 -> (index and 0xFF).toByte()
                else -> (((tagByte + 17) * 31 + index * 13 + pos * 7) and 0xFF).toByte()
            }
        }
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private fun buildFakeMlCrypto(): MintlayerCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val tag = digest[0].toInt() and 0xFF
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = digest.copyOf(),
                accountPubKeyBlob = digest.copyOf(),
                primaryReceiveAddress = deterministicMtc(tag, 0)
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc((accountPubKeyBlob.firstOrNull()?.toInt() ?: 1) and 0xFF, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc((accountPubKeyBlob.firstOrNull()?.toInt() ?: 1) and 0xFF, 10_000 + index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 260L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("01".repeat(32), "01020304", 260L)
    }

    private fun buildMockHttpClient(handler: (Request) -> Pair<Int, String>): OkHttpClient {
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "Error")
                    .body(body.toResponseBody(jsonMedia))
                    .build()
            }
            .build()
    }

    private fun awaitCondition(timeoutMs: Long = 10_000L, failureMessage: String, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(failureMessage, predicate())
    }

    private fun createVm(
        httpClient: OkHttpClient,
        keyProvider: TestVaultKeyProviders.InMemoryWalletKeyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider(),
        mlCrypto: MintlayerCryptoEngine = buildFakeMlCrypto(),
        htlcSecretKey: javax.crypto.SecretKey? = null
    ): MintlayerSurveillanceViewModel = MintlayerSurveillanceViewModel(
        application = app,
        autoStartNetworkSync = false,
        httpClientOverride = httpClient,
        cryptoEngine = mlCrypto,
        walletKeyProviderOverride = keyProvider,
        poolOpsKeyProviderOverride = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider(),
        hdSyncGapLimit = 2,
        htlcSecretKeyOverride = htlcSecretKey
    )

    private fun emptyEsploraStatsJson(): String =
        """{"chain_stats":{"funded_txo_sum":0,"spent_txo_sum":0,"tx_count":0},"mempool_stats":{"funded_txo_sum":0,"spent_txo_sum":0,"tx_count":0}}"""

    private fun esploraTxJson(
        txid: String,
        confirmed: Boolean,
        blockHeight: Long? = null,
        feeSats: Long = 500L,
        weight: Long = 564L,
        vins: List<Triple<String, Int, Long>> = emptyList(),
        vinAddresses: List<String> = emptyList(),
        vouts: List<Pair<String, Long>> = emptyList()
    ): JSONObject {
        val status = JSONObject().put("confirmed", confirmed)
        if (blockHeight != null) status.put("block_height", blockHeight)
        if (confirmed) status.put("block_time", 1_735_000_000L)
        val vinArr = JSONArray()
        vins.forEachIndexed { idx, (inTx, voutIdx, valSats) ->
            vinArr.put(
                JSONObject()
                    .put("txid", inTx)
                    .put("vout", voutIdx)
                    .put("sequence", BitcoinCryptoEngine.RBF_SEQUENCE)
                    .put(
                        "prevout",
                        JSONObject()
                            .put("scriptpubkey_address", vinAddresses.getOrNull(idx).orEmpty())
                            .put("value", valSats)
                    )
            )
        }
        val voutArr = JSONArray()
        vouts.forEach { (addr, sats) ->
            voutArr.put(
                JSONObject()
                    .put("scriptpubkey_address", addr)
                    .put("scriptpubkey_type", "v0_p2wpkh")
                    .put("value", sats)
            )
        }
        return JSONObject()
            .put("txid", txid)
            .put("status", status)
            .put("fee", feeSats)
            .put("weight", weight)
            .put("vin", vinArr)
            .put("vout", voutArr)
    }

    private fun buildSampleBtcSnapshot(
        derived: com.example.wallet.DerivedBitcoinAccountMaterial = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null),
        utxoValueSats: Long = 200_000L,
        fees: BitcoinFeeRecommendations = BitcoinFeeRecommendations(20, 12, 8, 4, 1, isLiveEstimate = true)
    ): BitcoinWalletSnapshot {
        val changeAddr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 0
        )
        return BitcoinWalletSnapshot(
            primarySegwitAddress = derived.primarySegwitAddress,
            primaryNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = derived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = derived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 1,
            nextUnusedNestedSegwitReceiveAddress = derived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 1,
            nextUnusedSegwitChangeAddress = changeAddr,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = utxoValueSats,
            unconfirmedDeltaSats = 0L,
            chainTipHeight = 890_000L,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = fees,
            derivedAddresses = listOf(
                DerivedBtcAddressState(derived.primarySegwitAddress, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0, confirmedSats = utxoValueSats, txCount = 1),
                DerivedBtcAddressState(changeAddr, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 0, txCount = 1)
            ),
            spendableUtxos = if (utxoValueSats > 0L) {
                listOf(
                    BitcoinUtxoInputSpec(
                        txid = "11".repeat(32),
                        vout = 0,
                        valueSats = utxoValueSats,
                        address = derived.primarySegwitAddress,
                        addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                        chainType = HdChainType.EXTERNAL,
                        keyIndex = 0,
                        confirmed = true
                    )
                )
            } else emptyList(),
            transactions = emptyList()
        )
    }

    // =========================================================================
    // 1. VIEWMODEL: F6.1 PRESERVE BTC HISTORY, F6.2 PRUNE RBF CONFLICTS,
    //    F6.4 SYNC ERROR SURFACE & F5.3 EXTERNAL HTLC RECONCILIATION
    // =========================================================================

    @Test
    fun viewModel_preservesBtcHistoryOnBtcNull_prunesRbfConflict_surfacesBtcWarning_andReconcilesExternalHtlc() {
        val mlCrypto = buildFakeMlCrypto()
        val mlAddr0 = mlCrypto.deriveMainnetAccount(mnemonicA, null).primaryReceiveAddress
        val btcDerived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val btcAddr0 = btcDerived.primarySegwitAddress
        val btcChange0 = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            btcDerived.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 0
        )

        val confirmedBtcTxId = "c1".repeat(32)
        val deadPendingBtcTxId = "d2".repeat(32)
        val chainReplacementTxId = "e3".repeat(32)
        val externalHtlcClaimTxId = "f4".repeat(32)
        val sharedOutpointTxId = "aa".repeat(32)

        val failBtcSync = AtomicBoolean(false)
        val emitReplacementTx = AtomicBoolean(false)
        val externalClaimConfirmed = AtomicBoolean(false)

        val mockHttp = buildMockHttpClient { req ->
            val host = req.url.host
            val path = req.url.encodedPath
            if (!host.contains("mintlayer", ignoreCase = true) && req.method == "POST" && path == "/api/tx") {
                return@buildMockHttpClient 200 to deadPendingBtcTxId
            }
            if (host.contains("mintlayer", ignoreCase = true)) {
                return@buildMockHttpClient when {
                    path == "/api/v2/chain/tip" -> 200 to """{"block_height":810000,"block_id":"0000"}"""
                    path == "/api/v2/address/$mlAddr0" ->
                        200 to """{"coin_balance":{"atoms":"10000000000000"},"locked_coin_balance":{"atoms":"0"},"transaction_history":["${"01".repeat(32)}"]}"""
                    path == "/api/v2/address/$mlAddr0/spendable-utxos" || path == "/api/v2/address/$mlAddr0/all-utxos" ->
                        200 to """[{"outpoint":{"source_id":{"type":"Transaction","content":{"tx_id":"${"01".repeat(32)}"}},"index":0},"utxo":{"type":"Transfer","destination":"$mlAddr0","value":{"type":"Coin","amount":{"atoms":"10000000000000"}}}}]"""
                    path.endsWith("/delegations") || path.startsWith("/api/v2/order") -> 200 to "[]"
                    path == "/api/v2/feerate" -> 200 to """{"amount_per_kb":{"atoms":"100000000000"}}"""
                    else -> 404 to "{}"
                }
            }
            if (failBtcSync.get()) {
                // Return 200 "{}" so fetchAddressStats returns null immediately without retry backoff
                return@buildMockHttpClient when {
                    path.endsWith("/blocks/tip/height") -> 400 to "down"
                    else -> 200 to "{}"
                }
            }
            when {
                path.endsWith("/blocks/tip/height") -> 200 to "890100"
                path.endsWith("/v1/fees/recommended") -> 200 to """{"fastestFee":20,"halfHourFee":12,"hourFee":8,"economyFee":4,"minimumFee":1}"""
                path.endsWith("/v1/prices") -> 200 to """{"USD":95000.0}"""
                path == "/api/address/$btcAddr0" ->
                    200 to """{"chain_stats":{"funded_txo_sum":100000,"spent_txo_sum":0,"tx_count":1},"mempool_stats":{"funded_txo_sum":0,"spent_txo_sum":0,"tx_count":0}}"""
                path == "/api/address/$btcAddr0/utxo" ->
                    200 to """[{"txid":"$sharedOutpointTxId","vout":0,"value":100000,"status":{"confirmed":true,"block_height":890000}}]"""
                path == "/api/address/$btcAddr0/txs" -> {
                    val arr = JSONArray().apply {
                        put(
                            esploraTxJson(
                                txid = confirmedBtcTxId,
                                confirmed = true,
                                blockHeight = 890050L,
                                vins = listOf(Triple("99".repeat(32), 0, 101_000L)),
                                vinAddresses = listOf(externalRecipient2),
                                vouts = listOf(btcAddr0 to 100_000L)
                            )
                        )
                        if (emitReplacementTx.get()) {
                            put(
                                esploraTxJson(
                                    txid = chainReplacementTxId,
                                    confirmed = false,
                                    feeSats = 2_000L,
                                    vins = listOf(Triple(sharedOutpointTxId, 0, 100_000L)),
                                    vinAddresses = listOf(btcAddr0),
                                    vouts = listOf(externalRecipient2 to 50_000L, btcChange0 to 48_000L)
                                )
                            )
                        }
                    }
                    200 to arr.toString()
                }
                path == "/api/tx/$externalHtlcClaimTxId" ->
                    200 to """{"txid":"$externalHtlcClaimTxId","status":{"confirmed":${externalClaimConfirmed.get()},"block_height":890090}}"""
                path.endsWith("/utxo") || path.endsWith("/txs") -> 200 to "[]"
                path.contains("/api/address/") -> 200 to emptyEsploraStatsJson()
                else -> 404 to "{}"
            }
        }

        // Persist an active external-destination BTC HTLC settlement tx BEFORE VM init (F5.3)
        val htlcTestKey = TestVaultKeyProviders.generateTestAes256Key()
        val htlcStore = HtlcSwapPersistenceStore(app, testSecretKey = htlcTestKey)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val swapId = "bitcoin_${pair.sha256HashHex.take(16)}_ext"
        htlcStore.upsertBeforeBroadcast(
            PersistedHtlcSwapRecord(
                swapId = swapId,
                chainLeg = HtlcSwapChainLeg.BITCOIN,
                role = HtlcSwapRole.INITIATOR,
                status = HtlcSwapLifecycleStatus.CLAIM_BROADCAST_MEMPOOL,
                secretPreimageHex = pair.secretPreimageHex,
                secretHashHex = pair.sha256HashHex,
                assetSymbol = "BTC",
                amountDisplay = "0.001 BTC",
                amountBaseUnits = "100000",
                fundingTxId = "ab".repeat(32),
                fundingVout = 0,
                settlementTxId = externalHtlcClaimTxId
            )
        ).getOrThrow()

        val keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val vm1 = createVm(mockHttp, keyProvider = keyProvider, mlCrypto = mlCrypto, htlcSecretKey = htlcTestKey)
        val accountId: String
        try {
            // 1. Import wallet and sync cleanly -> confirmedBtcTxId is in history & cached on disk
            val importRes = AtomicReference<Result<*>?>(null)
            vm1.createOrImportNonCustodialWallet(mnemonicA, null, "Audit VM", backupVerified = true) { importRes.set(it) }
            awaitCondition(failureMessage = "Initial sync must populate BTC snapshot & confirmed tx") {
                importRes.get()?.isSuccess == true &&
                    vm1.bitcoinSnapshot.value != null &&
                    !vm1.isSyncingNonCustodialWallet.value &&
                    vm1.nonCustodialTxHistory.value.any { it.txId == confirmedBtcTxId }
            }
            accountId = vm1.nonCustodialVaultProfile.value!!.accountId
        } finally {
            vm1.closeForTest()
        }

        // 2. Cold restart while Esplora fails (btcSnap == null):
        //    Cached _bitcoinSnapshot.transactions is empty on cold load, yet F6.1 MUST preserve confirmedBtcTxId!
        failBtcSync.set(true)
        val vm2 = createVm(mockHttp, keyProvider = keyProvider, mlCrypto = mlCrypto, htlcSecretKey = htlcTestKey)
        try {
            assertTrue("Cold cache load must hydrate BTC history", vm2.nonCustodialTxHistory.value.any { it.txId == confirmedBtcTxId })
            vm2.syncNonCustodialWalletNow(forceFullAudit = true)
            awaitCondition(failureMessage = "Sync with failed Esplora must complete") {
                !vm2.isSyncingNonCustodialWallet.value &&
                    vm2.nonCustodialStatusMessage.value?.contains("txs") == true
            }
            assertTrue(
                "F6.1: Confirmed BTC history MUST NOT be wiped when btcSnap == null",
                vm2.nonCustodialTxHistory.value.any { it.txId == confirmedBtcTxId }
            )

            // 3. F6.2 + F5.3: Broadcast an outgoing BTC tx spending (sharedOutpointTxId, 0) via ViewModel,
            //    then sync with a conflicting replacement tx on chain + external HTLC claim confirmed!
            val deadPlanRef = AtomicReference<Result<PreparedBitcoinSendPlan>?>(null)
            vm2.prepareBitcoinSend(externalRecipient2, 50_000L, 5) { deadPlanRef.set(it) }
            awaitCondition(failureMessage = "Prepare pending BTC send must succeed") { deadPlanRef.get() != null }
            val deadPlan = deadPlanRef.get()!!.getOrThrow()

            val deadSendOutcome = AtomicReference<Result<com.example.wallet.BroadcastBitcoinOutcome>?>(null)
            vm2.signAndBroadcastBitcoinSend(deadPlan, onResult = { deadSendOutcome.set(it) })
            awaitCondition(failureMessage = "Broadcast pending BTC tx must appear in history") {
                deadSendOutcome.get()?.isSuccess == true &&
                    vm2.nonCustodialTxHistory.value.any { it.txId == deadPendingBtcTxId }
            }

            failBtcSync.set(false)
            emitReplacementTx.set(true)
            externalClaimConfirmed.set(true)
            vm2.syncNonCustodialWalletNow(forceFullAudit = true)

            awaitCondition(failureMessage = "Replacement sync must prune dead pending tx and reconcile external HTLC") {
                !vm2.isSyncingNonCustodialWallet.value &&
                    vm2.nonCustodialTxHistory.value.any { it.txId == chainReplacementTxId }
            }
            assertFalse(
                "F6.2: Conflicting/replaced pending BTC tx must be pruned from history",
                vm2.nonCustodialTxHistory.value.any { it.txId == deadPendingBtcTxId }
            )
            val reconciledSwap = vm2.persistedHtlcSwaps.value.firstOrNull { it.swapId == swapId }
            assertEquals(
                "F5.3: External BTC HTLC settlement tx must advance to CLAIMED_CONFIRMED",
                HtlcSwapLifecycleStatus.CLAIMED_CONFIRMED,
                reconciledSwap?.status
            )
        } finally {
            vm2.closeForTest()
        }

        // 4. F6.4: BTC sync error surfaces warning when _bitcoinSnapshot.value == null
        clearAllStores()
        failBtcSync.set(true)
        val vm3 = createVm(mockHttp, keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider(), mlCrypto = mlCrypto)
        try {
            val importDone = AtomicReference<Result<*>?>(null)
            vm3.createOrImportNonCustodialWallet(mnemonicA, null, "No Cache BTC Fail", backupVerified = true) { importDone.set(it) }
            awaitCondition(failureMessage = "Sync with null bitcoinSnapshot & failing Esplora must surface BTC warning") {
                importDone.get()?.isSuccess == true &&
                    !vm3.isSyncingNonCustodialWallet.value &&
                    vm3.nonCustodialStatusMessage.value?.contains("BTC sync warning", ignoreCase = true) == true
            }
            assertNull(vm3.bitcoinSnapshot.value)
        } finally {
            vm3.closeForTest()
        }
    }

    @Test
    fun viewModel_resetsBtcSyncThrottleOnAccountSwitch_andExecutesSendMaxAndRbfWithoutDoubleDeduction() {
        val mlCrypto = buildFakeMlCrypto()
        val btcA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val btcB = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicB, null)
        val btcAddrA = btcA.primarySegwitAddress
        val btcAddrB = btcB.primarySegwitAddress
        val btcBHits = AtomicInteger(0)
        val broadcastCount = AtomicInteger(0)

        val mockHttp = buildMockHttpClient { req ->
            val host = req.url.host
            val path = req.url.encodedPath
            if (host.contains("mintlayer", ignoreCase = true)) {
                return@buildMockHttpClient when {
                    path == "/api/v2/chain/tip" -> 200 to """{"block_height":810000,"block_id":"0000"}"""
                    path == "/api/v2/feerate" -> 200 to """{"amount_per_kb":{"atoms":"100000000000"}}"""
                    path.endsWith("/delegations") || path.startsWith("/api/v2/order") -> 200 to "[]"
                    else -> 404 to "{}"
                }
            }
            if (req.method == "POST" && path == "/api/tx") {
                val rawHex = okio.Buffer().apply { req.body?.writeTo(this) }.readUtf8()
                broadcastCount.incrementAndGet()
                return@buildMockHttpClient 200 to Transaction.read(rawHex).txid.toString()
            }
            when {
                path.endsWith("/blocks/tip/height") -> 200 to "890100"
                path.endsWith("/v1/fees/recommended") -> 200 to """{"fastestFee":20,"halfHourFee":12,"hourFee":8,"economyFee":4,"minimumFee":1}"""
                path.endsWith("/v1/prices") -> 200 to """{"USD":95000.0}"""
                path == "/api/address/$btcAddrA" ->
                    200 to """{"chain_stats":{"funded_txo_sum":200000,"spent_txo_sum":0,"tx_count":1},"mempool_stats":{"funded_txo_sum":0,"spent_txo_sum":0,"tx_count":0}}"""
                path == "/api/address/$btcAddrA/utxo" ->
                    200 to """[{"txid":"${"11".repeat(32)}","vout":0,"value":200000,"status":{"confirmed":true,"block_height":890000}}]"""
                path == "/api/address/$btcAddrB" -> {
                    btcBHits.incrementAndGet()
                    200 to """{"chain_stats":{"funded_txo_sum":75000,"spent_txo_sum":0,"tx_count":1},"mempool_stats":{"funded_txo_sum":0,"spent_txo_sum":0,"tx_count":0}}"""
                }
                path == "/api/address/$btcAddrB/utxo" ->
                    200 to """[{"txid":"${"22".repeat(32)}","vout":0,"value":75000,"status":{"confirmed":true,"block_height":890000}}]"""
                path.endsWith("/utxo") || path.endsWith("/txs") -> 200 to "[]"
                path.contains("/api/address/") -> 200 to emptyEsploraStatsJson()
                else -> 404 to "{}"
            }
        }

        val vm = createVm(mockHttp, mlCrypto = mlCrypto)
        try {
            // Create Account A and sync (populates lastBtcSyncMs & 200,000 sats)
            val resA = AtomicReference<Result<*>?>(null)
            vm.createOrImportNonCustodialWallet(mnemonicA, null, "Account A", backupVerified = true) { resA.set(it) }
            awaitCondition(failureMessage = "Account A initial sync must succeed") {
                resA.get()?.isSuccess == true && vm.bitcoinSnapshot.value?.totalSats == 200_000L && !vm.isSyncingNonCustodialWallet.value
            }
            val acctAId = vm.nonCustodialVaultProfile.value!!.accountId

            // Create Account B (lastBtcSyncMs resets to 0L) -> syncs 75,000 sats
            val resB = AtomicReference<Result<*>?>(null)
            vm.createOrImportNonCustodialWallet(mnemonicB, null, "Account B", backupVerified = true) { resB.set(it) }
            awaitCondition(failureMessage = "Account B import & BTC sync must succeed") {
                resB.get()?.isSuccess == true && vm.bitcoinSnapshot.value?.totalSats == 75_000L && !vm.isSyncingNonCustodialWallet.value
            }
            val acctBId = vm.nonCustodialVaultProfile.value!!.accountId
            assertTrue(btcBHits.get() >= 1)

            // Switch back to Account A -> lastBtcSyncMs resets to 0L -> syncs Account A immediately!
            vm.switchWalletAccount(acctAId)
            awaitCondition(failureMessage = "Switch back to Account A must sync Account A BTC balance") {
                vm.bitcoinSnapshot.value?.primarySegwitAddress == btcAddrA &&
                    vm.bitcoinSnapshot.value?.totalSats == 200_000L &&
                    !vm.isSyncingNonCustodialWallet.value
            }

            // Verify prepareBitcoinSend forwards accountId & allowHighFeeOverride
            val blockedHigh = AtomicReference<Result<PreparedBitcoinSendPlan>?>(null)
            vm.prepareBitcoinSend(externalRecipient2, 10_000L, 50, allowHighFeeOverride = false) { blockedHigh.set(it) }
            awaitCondition(failureMessage = "High fee send without override must return failure") { blockedHigh.get() != null }
            assertTrue(blockedHigh.get()!!.isFailure)

            val allowedHigh = AtomicReference<Result<PreparedBitcoinSendPlan>?>(null)
            vm.prepareBitcoinSend(externalRecipient2, 10_000L, 50, allowHighFeeOverride = true) { allowedHigh.set(it) }
            awaitCondition(failureMessage = "High fee send with override must succeed") { allowedHigh.get() != null }
            val highPlan = allowedHigh.get()!!.getOrThrow()
            assertEquals(acctAId, highPlan.accountId)
            assertNotNull(highPlan.highFeeWarning)

            // Verify prepareBitcoinSendMax (sync & async overloads)
            val syncMax = vm.prepareBitcoinSendMax(externalRecipient, feeRateSatPerVb = 10).getOrThrow()
            assertEquals(acctAId, syncMax.accountId)
            assertEquals(200_000L - syncMax.feeSats, syncMax.amountSats)
            assertEquals(0L, syncMax.changeSats)

            val asyncMax = AtomicReference<Result<PreparedBitcoinSendPlan>?>(null)
            vm.prepareBitcoinSendMax(externalRecipient, feeRateSatPerVb = 10, allowHighFeeOverride = false) { asyncMax.set(it) }
            awaitCondition(failureMessage = "Async prepareBitcoinSendMax must return") { asyncMax.get() != null }
            assertEquals(syncMax.amountSats, asyncMax.get()!!.getOrThrow().amountSats)

            // Broadcast initial BTC send (50,000 sats @ 5 sat/vB -> fee ~705 sats, remaining totalSats = 200,000 - 200,000 = 0 in spendableUtxos)
            val origPlanRef = AtomicReference<Result<PreparedBitcoinSendPlan>?>(null)
            vm.prepareBitcoinSend(externalRecipient2, 50_000L, 5) { origPlanRef.set(it) }
            awaitCondition(failureMessage = "Original send plan must prepare") { origPlanRef.get() != null }
            val origPlan = origPlanRef.get()!!.getOrThrow()

            val origOutcomeRef = AtomicReference<Result<com.example.wallet.BroadcastBitcoinOutcome>?>(null)
            vm.signAndBroadcastBitcoinSend(origPlan, onResult = { origOutcomeRef.set(it) })
            awaitCondition(failureMessage = "Original BTC send must broadcast") { origOutcomeRef.get() != null }
            val origOutcome = origOutcomeRef.get()!!.getOrThrow()
            val origTxId = origOutcome.txid
            assertEquals(0L, vm.bitcoinSnapshot.value!!.totalSats) // 200,000 UTXO evicted from spendableUtxos

            // Prepare RBF bump (test Double & Int & callback overloads)
            assertTrue(vm.prepareBitcoinRbfBump(origOutcome.optimisticRecord, newFeeRateSatPerVb = 5.0).isFailure)
            val rbfPlanSync = vm.prepareBitcoinRbfBump(origOutcome.optimisticRecord, newFeeRateSatPerVb = 19.5).getOrThrow()
            assertEquals(20, rbfPlanSync.feeRateSatPerVb)
            assertEquals(acctAId, rbfPlanSync.accountId)

            val rbfPlanAsync = AtomicReference<Result<PreparedBitcoinSendPlan>?>(null)
            vm.prepareBitcoinRbfBump(origOutcome.optimisticRecord, newFeeRateSatPerVb = 20, allowHighFeeOverride = false) { rbfPlanAsync.set(it) }
            awaitCondition(failureMessage = "Async RBF prepare must succeed") { rbfPlanAsync.get() != null }
            val rbfPlan = rbfPlanAsync.get()!!.getOrThrow()

            val deltaBeforeRbf = vm.bitcoinSnapshot.value!!.unconfirmedDeltaSats
            val rbfOutcomeRef = AtomicReference<Result<com.example.wallet.BroadcastBitcoinOutcome>?>(null)
            vm.signAndBroadcastBitcoinRbfBump(rbfPlan) { rbfOutcomeRef.set(it) }
            awaitCondition(failureMessage = "RBF replacement broadcast must succeed") { rbfOutcomeRef.get() != null }
            val rbfOutcome = rbfOutcomeRef.get()!!.getOrThrow()

            assertNotEquals(origTxId, rbfOutcome.txid)
            assertEquals(origTxId, rbfOutcome.replacedTxId)
            assertFalse(
                "Replaced txId MUST be removed immediately from _nonCustodialTxHistory",
                vm.nonCustodialTxHistory.value.any { it.txId == origTxId }
            )
            assertTrue(
                "Replacement optimistic record MUST be inserted in _nonCustodialTxHistory",
                vm.nonCustodialTxHistory.value.any { it.txId == rbfOutcome.txid }
            )
            assertEquals(
                "RBF broadcast must NOT double-deduct origInputs from unconfirmedDeltaSats",
                deltaBeforeRbf,
                vm.bitcoinSnapshot.value!!.unconfirmedDeltaSats
            )
            assertEquals(2, broadcastCount.get())

            // Removing Account B / wiping resets state cleanly
            vm.removeWalletAccount(acctBId)
            vm.wipeNonCustodialWallet()
            assertNull(vm.bitcoinSnapshot.value)
            assertTrue(vm.nonCustodialTxHistory.value.isEmpty())
        } finally {
            vm.closeForTest()
        }
    }

    // =========================================================================
    // 2. UI DIALOGS: RECEIVE, SEND (MAX, VALIDATION, CACHED NOTICE, OVERRIDE),
    //    HTLC FEE PRESETS, TRANSACTION DETAIL (BIGDECIMAL + RBF FLOW)
    // =========================================================================

    @Test
    fun bitcoinReceiveBottomSheet_rendersAsyncQrWhenPopulated_andDisablesCopyShareWhenBlank() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        var segwitAddr by mutableStateOf("")
        var nestedAddr by mutableStateOf("")

        composeTestRule.setContent {
            MyApplicationTheme {
                BitcoinReceiveBottomSheet(
                    segwitAddress = segwitAddr,
                    segwitPath = "m/84'/0'/0'/0/0",
                    nestedSegwitAddress = nestedAddr,
                    nestedSegwitPath = "m/49'/0'/0'/0/0",
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Blank address -> Copy & Share disabled, warning text shown, no QR spinner
        composeTestRule.onNodeWithTag("btc_copy_address_btn").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("btc_share_address_btn").performScrollTo().assertIsNotEnabled()
        assertTrue(composeTestRule.onAllNodesWithTag("btc_receive_qr_loading").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("not yet activated", substring = true).fetchSemanticsNodes().isNotEmpty())

        // Populate addresses -> async QR completes and Copy & Share enable
        composeTestRule.runOnIdle {
            segwitAddr = derived.primarySegwitAddress
            nestedAddr = derived.primaryNestedSegwitAddress
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("btc_receive_qr_loading").fetchSemanticsNodes().isEmpty()
        }
        composeTestRule.onNodeWithTag("btc_copy_address_btn").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("btc_share_address_btn").performScrollTo().assertIsEnabled()
        assertTrue(
            composeTestRule.onAllNodesWithText(derived.primarySegwitAddress, substring = true).fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun bitcoinSendBottomSheet_supportsValidationBadge_sendMax_cachedFeeKeying_andHighFeeOverride() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val cachedFees = BitcoinFeeRecommendations(20, 12, 8, 4, 1, isLiveEstimate = false)
        val liveFees = BitcoinFeeRecommendations(30, 18, 10, 5, 1, isLiveEstimate = true)
        var snapState by mutableStateOf(buildSampleBtcSnapshot(derived, utxoValueSats = 10_000L, fees = cachedFees))
        var overrideCalledWithTrue = false

        composeTestRule.setContent {
            MyApplicationTheme {
                BitcoinSendBottomSheet(
                    snapshot = snapState,
                    onDismiss = {},
                    onPrepareSend = { _, _, _, _ -> },
                    onSignAndBroadcast = { _, _ -> },
                    onInspectBroadcastTx = {},
                    onPrepareSendWithOverride = { recip, sats, rate, allowOverride, cb ->
                        if (allowOverride) overrideCalledWithTrue = true
                        val res = com.example.wallet.BitcoinWalletSyncAndTxEngine().prepareBtcSend(
                            snapshot = snapState,
                            recipientAddress = recip,
                            amountSats = sats,
                            feeRateSatPerVb = rate,
                            allowHighFeeOverride = allowOverride
                        )
                        cb(res)
                    },
                    onPrepareSendMax = { recip, rate, allowOverride, cb ->
                        cb(
                            com.example.wallet.BitcoinWalletSyncAndTxEngine().prepareBtcSendMax(
                                snapshot = snapState,
                                recipientAddress = recip,
                                feeRateSatPerVb = rate,
                                allowHighFeeOverride = allowOverride
                            )
                        )
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Cached fee notice shown when isLiveEstimate == false
        composeTestRule.onNodeWithTag("btc_fee_cached_notice").performScrollTo().assertIsDisplayed()

        // 2. Refreshing live fees hides cached notice and updates Medium preset label to 18 sat/vB
        composeTestRule.runOnIdle {
            snapState = snapState.copy(recommendedFees = liveFees)
        }
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithTag("btc_fee_cached_notice").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("Medium (18 sat/vB)", substring = true).fetchSemanticsNodes().isNotEmpty())

        // 3. Live Mainnet address validation badge
        composeTestRule.onNodeWithTag("btc_send_recipient_input").performTextInput("mtc1invalid")
        composeTestRule.onNodeWithTag("btc_send_address_validation_badge").assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("Invalid Bitcoin Mainnet address", substring = true).fetchSemanticsNodes().isNotEmpty())

        composeTestRule.onNodeWithTag("btc_send_recipient_input").performTextClearance()
        composeTestRule.onNodeWithTag("btc_send_recipient_input").performTextInput(externalRecipient)
        assertTrue(composeTestRule.onAllNodesWithText("Taproot (bc1p)", substring = true).fetchSemanticsNodes().isNotEmpty())

        // 4. MAX button calculates exact send-max on 10,000 sats at Medium (18 sat/vB -> Taproot 122 vB = 2,196 sats fee -> 7,804 sats)
        composeTestRule.onNodeWithTag("btc_send_max_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithText("0.00007804", substring = true).fetchSemanticsNodes().isNotEmpty())

        // 5. Small amount + high custom rate triggers High-Fee Override card, then Confirm Override -> Pre-sign + warning
        composeTestRule.onNodeWithTag("btc_send_amount_input").performTextClearance()
        composeTestRule.onNodeWithTag("btc_send_amount_input").performTextInput("0.00005000")
        composeTestRule.onNodeWithTag("btc_fee_preset_custom").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("btc_fee_custom_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("btc_fee_custom_input").performTextInput("20")
        composeTestRule.onNodeWithTag("btc_send_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("btc_send_high_fee_override_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_send_confirm_high_fee_override_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(overrideCalledWithTrue)
        composeTestRule.onNodeWithTag("btc_send_presign_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_send_high_fee_warning").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun bitcoinHtlcBottomSheet_exposesFeePresetsAndCustomInputAcrossFundClaimRefund() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val snap = buildSampleBtcSnapshot(
            derived,
            utxoValueSats = 500_000L,
            fees = BitcoinFeeRecommendations(24, 15, 9, 4, 1, isLiveEstimate = false)
        )
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = derived.primarySegwitPubKeyHex,
            refundPubKeyHex = derived.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )
        val rec = PersistedHtlcSwapRecord(
            swapId = "btc_htlc_fee_test",
            chainLeg = HtlcSwapChainLeg.BITCOIN,
            role = HtlcSwapRole.RESPONDER,
            status = HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL,
            secretPreimageHex = pair.secretPreimageHex,
            secretHashHex = pair.sha256HashHex,
            assetSymbol = "BTC",
            amountDisplay = "0.002 BTC",
            amountBaseUnits = "200000",
            p2wshAddress = contract.p2wshAddress,
            witnessScriptHex = contract.witnessScriptHex,
            spendPubKeyHex = contract.spendPubKeyHex,
            refundPubKeyHex = contract.refundPubKeyHex,
            refundCsvBlocks = 72,
            fundingTxId = "ab".repeat(32),
            fundingVout = 0
        )

        val capturedFundFeeRate = AtomicInteger(0)
        var modeState by mutableStateOf(0)

        composeTestRule.setContent {
            MyApplicationTheme {
                BitcoinHtlcBottomSheet(
                    snapshot = snap,
                    initialRecoveryRecord = rec,
                    initialMode = modeState,
                    onDismiss = {},
                    onPrepareFundBtcHtlc = { _, _, _, _, rate, cb ->
                        capturedFundFeeRate.set(rate)
                        cb(Result.failure(IllegalStateException("stop")))
                    },
                    onSignAndBroadcastFund = { _, _ -> },
                    onSignAndBroadcastClaim = { _, _, _, _, _, _, _, _ -> },
                    onSignAndBroadcastRefund = { _, _, _, _, _, _, _, _ -> },
                    onInspectBroadcastTx = {},
                    onPrepareFundBtcHtlcWithTimelock = { _, _, _, _, rate, _, _, cb ->
                        capturedFundFeeRate.set(rate)
                        cb(
                            com.example.wallet.BitcoinWalletSyncAndTxEngine().prepareBtcHtlcFunding(
                                snapshot = snap,
                                secretHashHex = pair.sha256HashHex,
                                counterpartySpendPubKeyHex = derived.primarySegwitPubKeyHex,
                                amountSats = 200_000L,
                                refundCsvBlocks = 72,
                                feeRateSatPerVb = rate,
                                mlCounterpartyTimelockBlocks = 1440L
                            )
                        )
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Cached notice + Slow/Medium/Fast/Custom fee presets visible on Fund tab (mode 0)
        composeTestRule.onNodeWithTag("btc_htlc_fee_cached_notice").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_htlc_fee_preset_slow").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_htlc_fee_preset_medium").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_htlc_fee_preset_fast").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_htlc_fee_preset_custom").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("btc_htlc_fee_custom_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("btc_htlc_fee_custom_input").performTextInput("42")
        composeTestRule.onNodeWithTag("btc_htlc_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(42, capturedFundFeeRate.get())
        composeTestRule.onNodeWithTag("btc_htlc_fund_presign_card").performScrollTo().assertIsDisplayed()

        // Switch to Claim tab (mode 1): select Fast preset (24 sat/vB) -> pre-sign preview reflects 24 sat/vB
        composeTestRule.onAllNodesWithText("EDIT")[0].performScrollTo().performClick()
        composeTestRule.onAllNodesWithText("CLAIM")[0].performScrollTo().performClick()
        composeTestRule.onNodeWithTag("btc_htlc_fee_preset_fast").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("btc_htlc_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btc_htlc_spend_presign_card").performScrollTo().assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("24 sat/vB", substring = true).fetchSemanticsNodes().isNotEmpty())

        // Switch to Refund tab (mode 2): select Slow preset (9 sat/vB) -> pre-sign preview reflects 9 sat/vB
        composeTestRule.onAllNodesWithText("EDIT")[0].performScrollTo().performClick()
        composeTestRule.onAllNodesWithText("REFUND")[0].performScrollTo().performClick()
        composeTestRule.onNodeWithTag("btc_htlc_fee_preset_slow").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("btc_htlc_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("btc_htlc_spend_presign_card").performScrollTo().assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("9 sat/vB", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun transactionDetailBottomSheet_formatsExactBigDecimalBtc_andDrivesRbfBumpAndHighFeeOverrideFlow() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val changeAddr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 0
        )
        val rbfTx = TransactionDetailRecord(
            txId = "ab".repeat(32),
            status = WalletTxConfirmationStatus.MEMPOOL,
            timestampMs = 1_735_000_000_000L,
            actionType = WalletTxActionType.BTC_SENT,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = externalRecipient2,
            assetSymbol = "BTC",
            btcNetSats = -2_099_999_999_999_999L, // exercises exact BigDecimal without Double rounding drift
            btcFeeSats = 12_345L,
            inputs = listOf(
                DecodedTxInputItem(
                    index = 0,
                    inputType = "BTC UTXO",
                    address = derived.primarySegwitAddress,
                    isOwnDerivedAddress = true,
                    coinAtoms = BigInteger.valueOf(200_000L),
                    coinSymbol = "BTC",
                    coinDecimals = 8,
                    sourceTxId = "11".repeat(32),
                    sourceVout = 0,
                    sequence = BitcoinCryptoEngine.RBF_SEQUENCE
                )
            ),
            outputs = listOf(
                DecodedTxOutputItem(0, "V0_P2WPKH", externalRecipient2, false, coinAtoms = BigInteger.valueOf(50_000L), coinSymbol = "BTC", coinDecimals = 8),
                DecodedTxOutputItem(1, "V0_P2WPKH", changeAddr, true, coinAtoms = BigInteger.valueOf(149_000L), coinSymbol = "BTC", coinDecimals = 8)
            ),
            btcRbfMeta = BtcRbfMetadata(
                isRbfSignaled = true,
                vsizeBytes = 141L,
                feeRateSatPerVb = 7.0,
                allInputsOwn = true,
                canRbfBump = true
            )
        )

        var overrideInvoked = false
        composeTestRule.setContent {
            MyApplicationTheme {
                TransactionDetailBottomSheet(
                    tx = rbfTx,
                    spotPriceUsd = 95_000.0,
                    onDismiss = {},
                    btcRecommendedFees = BitcoinFeeRecommendations(20, 12, 8, 4, 1),
                    onPrepareRbfBump = { _, newRate, allowOverride, cb ->
                        if (!allowOverride && newRate >= 100) {
                            cb(Result.failure(IllegalArgumentException("Bitcoin network fee exceeds safety guard; confirm high-fee override.")))
                        } else {
                            if (allowOverride) overrideInvoked = true
                            cb(
                                Result.success(
                                    PreparedBitcoinSendPlan(
                                        recipientAddress = externalRecipient2,
                                        amountSats = 50_000L,
                                        feeRateSatPerVb = newRate,
                                        estimatedVsizeBytes = 141L,
                                        feeSats = 141L * newRate,
                                        changeAddress = changeAddr,
                                        changeSats = 150_000L - (141L * newRate),
                                        selectedInputs = listOf(
                                            BitcoinUtxoInputSpec("11".repeat(32), 0, 200_000L, derived.primarySegwitAddress, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
                                        ),
                                        outputs = listOf(
                                            BitcoinTxOutputSpec(externalRecipient2, 50_000L),
                                            BitcoinTxOutputSpec(changeAddr, 150_000L - (141L * newRate))
                                        ),
                                        highFeeWarning = if (allowOverride) "High Bitcoin fee warning" else null,
                                        isRbfReplacement = true,
                                        replacedTxId = rbfTx.txId,
                                        originalFeeSats = 1_000L,
                                        originalFeeRateSatPerVb = 7.0
                                    )
                                )
                            )
                        }
                    },
                    onSignAndBroadcastRbfBump = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Exact BigDecimal delta and fee
        assertTrue(composeTestRule.onAllNodesWithText("-20999999.99999999 BTC", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(composeTestRule.onAllNodesWithText("0.00012345 BTC", substring = true).fetchSemanticsNodes().isNotEmpty())

        // RBF card & custom high-fee override -> presign card -> HoldToConfirmButton
        composeTestRule.onNodeWithTag("tx_detail_rbf_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_detail_rbf_preset_custom").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("tx_detail_rbf_custom_rate_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("tx_detail_rbf_custom_rate_input").performTextInput("120")
        composeTestRule.onNodeWithTag("tx_detail_rbf_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tx_detail_rbf_high_fee_override_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_detail_rbf_confirm_high_fee_override_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(overrideInvoked)
        composeTestRule.onNodeWithTag("tx_detail_rbf_presign_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_detail_rbf_confirm_sign_btn").performScrollTo().assertIsDisplayed()
    }

    // =========================================================================
    // 3. LEGACY BTC ACTIVATION GUARDS & STAKING GLOBAL HOST RBF WIRING
    // =========================================================================

    @Test
    fun legacyVaultWithoutBtcXpubs_showsActivationButtonsAndGuardsSendReceiveAndHtlcLeg() {
        val legacyProfile = NonCustodialVaultProfile(
            walletName = "Legacy Pre-BTC",
            primaryReceiveAddress = deterministicMtc(1, 0),
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            btcSegwitZpub = "",
            btcNestedSegwitYpub = ""
        )
        var walletCardActivateClicks = 0
        var tradeCardActivateClicks = 0
        var htlcLegClicks = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NonCustodialWalletCard(
                        profile = legacyProfile,
                        snapshot = null,
                        txHistory = emptyList(),
                        spotPriceUsd = 0.05,
                        isSyncing = false,
                        statusMessage = null,
                        onOpenCreateWallet = {},
                        onOpenImportWallet = {},
                        onSyncNow = {},
                        onOpenSend = {},
                        onOpenReceive = {},
                        onOpenSecurity = {},
                        onSelectTransaction = {},
                        btcSnapshot = null,
                        onActivateBitcoinWallet = { walletCardActivateClicks++ }
                    )
                    TradeDexHtlcBridgeCard(
                        profile = legacyProfile,
                        snapshot = null,
                        bridgeFees = MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES,
                        trackedBridgeTransfers = emptyList(),
                        isSyncingBridgeFees = false,
                        onCreateDexOrder = {},
                        onConcludeDexOrder = {},
                        onInitiateHtlc = {},
                        onClaimHtlc = {},
                        onRefundHtlc = {},
                        onStartBridge = {},
                        onRefreshBridgeFees = {},
                        onRefreshBridgeTransfer = {},
                        onOpenBtcHtlcLeg = { htlcLegClicks++ },
                        onActivateBitcoinWallet = { tradeCardActivateClicks++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Wallet card shows activation notice & button and disables SEND BTC / RECEIVE BTC
        composeTestRule.onNodeWithTag("btc_activation_required_notice").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("btc_send_btn").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("btc_receive_btn").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("btc_activate_wallet_btn").performScrollTo().performClick()
        assertEquals(1, walletCardActivateClicks)

        // Trade Desk HTLC tab shows trade_btc_activate_wallet_btn & ACTIVATE BTC FOR SWAP LEG
        composeTestRule.onNodeWithTag("trade_desk_tab_1").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("trade_btc_activate_wallet_btn").performScrollTo().performClick()
        assertEquals(1, tradeCardActivateClicks)
        assertTrue(composeTestRule.onAllNodesWithText("ACTIVATE BTC FOR SWAP LEG", substring = true).fetchSemanticsNodes().isNotEmpty())
        composeTestRule.onNodeWithTag("htlc_btc_leg_btn").performScrollTo().performClick()
        assertEquals(1, htlcLegClicks)
    }

    @Test
    fun stakingAndTxGlobalDialogsHost_wiresRbfCallbacksAndP122GuardToViewModel() {
        val mlCrypto = buildFakeMlCrypto()
        val btcDerived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val btcAddr0 = btcDerived.primarySegwitAddress
        val changeAddr0 = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            btcDerived.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 0
        )

        val mockHttp = buildMockHttpClient { req ->
            val path = req.url.encodedPath
            when {
                req.url.host.contains("mintlayer", ignoreCase = true) -> when {
                    path == "/api/v2/chain/tip" -> 200 to """{"block_height":810000,"block_id":"0000"}"""
                    path == "/api/v2/feerate" -> 200 to """{"amount_per_kb":{"atoms":"100000000000"}}"""
                    path.endsWith("/delegations") || path.startsWith("/api/v2/order") -> 200 to "[]"
                    else -> 404 to "{}"
                }
                path.endsWith("/blocks/tip/height") -> 200 to "890100"
                path.endsWith("/v1/fees/recommended") -> 200 to """{"fastestFee":20,"halfHourFee":12,"hourFee":8,"economyFee":4,"minimumFee":1}"""
                path.endsWith("/v1/prices") -> 200 to """{"USD":95000.0}"""
                path == "/api/address/$btcAddr0" ->
                    200 to """{"chain_stats":{"funded_txo_sum":200000,"spent_txo_sum":0,"tx_count":1},"mempool_stats":{"funded_txo_sum":0,"spent_txo_sum":0,"tx_count":0}}"""
                path == "/api/address/$btcAddr0/utxo" ->
                    200 to """[{"txid":"${"11".repeat(32)}","vout":0,"value":200000,"status":{"confirmed":true,"block_height":890000}}]"""
                path.endsWith("/utxo") || path.endsWith("/txs") -> 200 to "[]"
                path.contains("/api/address/") -> 200 to emptyEsploraStatsJson()
                else -> 404 to "{}"
            }
        }

        val vm = createVm(mockHttp, mlCrypto = mlCrypto)
        try {
            val importDone = AtomicReference<Result<*>?>(null)
            vm.createOrImportNonCustodialWallet(mnemonicA, null, "Global Host VM", backupVerified = true) { importDone.set(it) }
            awaitCondition(failureMessage = "VM sync must populate bitcoinSnapshot") {
                importDone.get()?.isSuccess == true && vm.bitcoinSnapshot.value != null && !vm.isSyncingNonCustodialWallet.value
            }

            val rbfTx = TransactionDetailRecord(
                txId = "ef".repeat(32),
                status = WalletTxConfirmationStatus.MEMPOOL,
                timestampMs = System.currentTimeMillis(),
                actionType = WalletTxActionType.BTC_SENT,
                netMlDeltaAtoms = BigInteger.ZERO,
                feeAtoms = BigInteger.ZERO,
                counterpartyPrimary = externalRecipient2,
                assetSymbol = "BTC",
                btcNetSats = -51_000L,
                btcFeeSats = 1_000L,
                inputs = listOf(
                    DecodedTxInputItem(
                        index = 0,
                        inputType = "BTC UTXO",
                        address = btcAddr0,
                        isOwnDerivedAddress = true,
                        coinAtoms = BigInteger.valueOf(200_000L),
                        coinSymbol = "BTC",
                        coinDecimals = 8,
                        sourceTxId = "11".repeat(32),
                        sourceVout = 0,
                        sequence = BitcoinCryptoEngine.RBF_SEQUENCE
                    )
                ),
                outputs = listOf(
                    DecodedTxOutputItem(0, "V0_P2WPKH", externalRecipient2, false, coinAtoms = BigInteger.valueOf(50_000L), coinSymbol = "BTC", coinDecimals = 8),
                    DecodedTxOutputItem(1, "V0_P2WPKH", changeAddr0, true, coinAtoms = BigInteger.valueOf(149_000L), coinSymbol = "BTC", coinDecimals = 8)
                ),
                btcRbfMeta = BtcRbfMetadata(
                    isRbfSignaled = true,
                    vsizeBytes = 141L,
                    feeRateSatPerVb = 7.0,
                    allInputsOwn = true,
                    canRbfBump = true
                )
            )
            vm.inspectTransactionDetail(rbfTx)

            composeTestRule.setContent {
                MyApplicationTheme {
                    StakingAndTxGlobalDialogsHost(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()

            // Global host opens TransactionDetailBottomSheet with RBF card wired to vm.prepareBitcoinRbfBump
            composeTestRule.onNodeWithTag("tx_detail_bottom_sheet").assertIsDisplayed()
            composeTestRule.onNodeWithTag("tx_detail_rbf_card").performScrollTo().assertIsDisplayed()
            composeTestRule.onNodeWithTag("tx_detail_rbf_prepare_btn").performScrollTo().performClick()

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag("tx_detail_rbf_presign_card").fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag("tx_detail_rbf_presign_card").performScrollTo().assertIsDisplayed()

            // Closing detail sheet dismisses inspectedTxDetail cleanly
            composeTestRule.onNodeWithTag("tx_detail_close_btn").performClick()
            composeTestRule.waitForIdle()
            assertNull(vm.inspectedTxDetail.value)
        } finally {
            vm.closeForTest()
        }
    }
}
