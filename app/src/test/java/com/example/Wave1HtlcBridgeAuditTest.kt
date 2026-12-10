package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.remote.MintlayerApiV2Client
import com.example.ui.components.TradeDexHtlcBridgeCard
import com.example.ui.dialogs.ActiveTradeSheetRequest
import com.example.ui.dialogs.TradeActionBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinEsploraPort
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.BridgeAssetFeeSchedule
import com.example.wallet.BridgeDirection
import com.example.wallet.BridgeLiveEvent
import com.example.wallet.BridgeSettlementStage
import com.example.wallet.BridgeTransferPersistenceStore
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.EsploraAddressStats
import com.example.wallet.EsploraUtxoItem
import com.example.wallet.EvmAddressChecksumStatus
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.HtlcSwapChainLeg
import com.example.wallet.HtlcSwapLifecycleStatus
import com.example.wallet.HtlcSwapPersistenceStore
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerBridgeOrchestrator
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.OrderActionInputSpec
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.SignedBridgeDepositResult
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TrackedBridgeTransfer
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletVaultManager
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.spec.SecretKeySpec

/**
 * Wave 1 P0/P1 Audit Regression Suite for Mintlayer AIO:
 *  - P0-2: Durable encrypted HTLC persistence BEFORE broadcast (ML + BTC P2WSH) & Recovery Vault UI
 *  - P0-3: Hard asymmetric timelock safety margin `initiator >= max(2 * responder, responder + 12h)`
 *          + asymmetric defaults (1440 ML / 72 BTC) + mandatory companion timelock/role in UI
 *  - P1-3: Fail-closed Bitcoin P2WSH witness script parser & Esplora outpoint scriptPubKey/value verification
 *  - P0-4 & P1-8: Mintlayer Bridge API v1 real schema (`bridge_request_uuid` fail-closed, `fixed_fee` +
 *                 `%`-stripped `percentage_fee`, exact `BigDecimal` sequential formula, `"MANUAL"` -> FAILED,
 *                 Keccak-256 EIP-55 checksum validation, unverified deposit override rejection,
 *                 and durable `BridgeTransferPersistenceStore`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class Wave1HtlcBridgeAuditTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 29 + index * 19 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 31 + i * 17) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private val receiveAddr0 = deterministicMtc(0, 0)
    private val changeAddr0 = deterministicMtc(1, 0)
    private val counterpartyAddr = deterministicMtc(0, 99)
    private val bridgeVaultAddr = deterministicMtc(0, 88)
    private val attackerVaultAddr = deterministicMtc(0, 77)
    private val validEip55Addr = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
    private val usdtEip55Addr = "0xdAC17F958D2ee523a2206206994597C13D831ec7"

    private val fakeCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(32) { 1 }, ByteArray(33) { 2 }, receiveAddr0)

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String = deterministicMtc(0, index)
        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String = deterministicMtc(1, index)
        override fun predictOrderId(inputs: List<SpendableUtxoInputSpec>): String = deterministicBech32m("mordr", 1)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 260L + inputs.size * 110L + outputs.size * 52L

        override fun estimateOrderActionSizeBytes(
            orderInput: OrderActionInputSpec,
            utxoInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): Long = 300L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "1a".repeat(32),
            signedTxHex = "cafe".repeat(32),
            estimatedSizeBytes = 320L
        )

        override fun buildAndSignOrderAction(
            mnemonic: String,
            passphrase: String?,
            orderInput: OrderActionInputSpec,
            utxoInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("2b".repeat(32), "beef".repeat(32), 320L)

        override fun buildAndSignHtlcSpend(
            mnemonic: String,
            passphrase: String?,
            htlcInput: HtlcSpendInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("3c".repeat(32), "f00d".repeat(32), 340L)

        override fun buildAndSignBridgeDepositWithIntent(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            intentMessage: String,
            inclusionBlockHeight: Long
        ): SignedBridgeDepositResult = SignedBridgeDepositResult(
            txId = "4d".repeat(32),
            signedTxHex = "1234".repeat(32),
            signedIntentHex = "5678".repeat(32),
            estimatedSizeBytes = 360L
        )
    }

    private fun buildMlSnapshot(spendableMlAtoms: BigInteger = BigInteger("2000000000000000000")): NonCustodialWalletSnapshot {
        val utxo = SpendableUtxoInputSpec(
            sourceIdHex = "aa".repeat(32),
            outputIndex = 0,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = spendableMlAtoms
        )
        return NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr0,
            nextUnusedReceiveIndex = 0,
            nextUnusedChangeAddress = changeAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 760_000L,
            spendableMlAtoms = spendableMlAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0, liquidAtoms = spendableMlAtoms)),
            spendableUtxos = listOf(utxo),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
    }

    private fun buildBtcSnapshot(): BitcoinWalletSnapshot {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        return BitcoinWalletSnapshot(
            primarySegwitAddress = derived.primarySegwitAddress,
            primaryNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = derived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = derived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 0,
            nextUnusedNestedSegwitReceiveAddress = derived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 0,
            nextUnusedSegwitChangeAddress = derived.primarySegwitAddress,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = 500_000L,
            unconfirmedDeltaSats = 0L,
            chainTipHeight = 890_000L,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = BitcoinFeeRecommendations(fastestFeeSatPerVb = 20, halfHourFeeSatPerVb = 12, hourFeeSatPerVb = 6, economyFeeSatPerVb = 3),
            derivedAddresses = emptyList(),
            spendableUtxos = listOf(
                BitcoinUtxoInputSpec(
                    txid = "bb".repeat(32),
                    vout = 0,
                    valueSats = 500_000L,
                    address = derived.primarySegwitAddress,
                    addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    confirmed = true
                )
            ),
            transactions = emptyList()
        )
    }

    // =========================================================================
    // P0-2: DURABLE ENCRYPTED HTLC PERSISTENCE BEFORE BROADCAST & RECOVERY UI
    // =========================================================================

    @Test
    fun p0_2_htlcSwapPersistenceStore_encryptsPersistsReconcilesAndBlocksPrematureDeletion() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefsName = "test_wave1_htlc_store_1"
        val testKey = SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")
        val store1 = HtlcSwapPersistenceStore(app, prefsName = prefsName, testSecretKey = testKey)
        store1.clearAll()

        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val acctB = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicB, null)
        val btcContract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundPubKeyHex = acctB.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )

        val record = PersistedHtlcSwapRecord(
            swapId = "bitcoin_${pair.sha256HashHex.take(16)}_fund1",
            chainLeg = HtlcSwapChainLeg.BITCOIN,
            role = HtlcSwapRole.RESPONDER,
            status = HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST,
            secretPreimageHex = pair.secretPreimageHex,
            secretHashHex = pair.sha256HashHex,
            assetSymbol = "BTC",
            amountDisplay = "0.0025 BTC",
            amountBaseUnits = "250000",
            p2wshAddress = btcContract.p2wshAddress,
            witnessScriptHex = btcContract.witnessScriptHex,
            spendPubKeyHex = btcContract.spendPubKeyHex,
            refundPubKeyHex = btcContract.refundPubKeyHex,
            refundCsvBlocks = 72,
            fundingTxId = "cc".repeat(32),
            fundingVout = 0
        )
        assertTrue(store1.upsertBeforeBroadcast(record).isSuccess)

        // Raw SharedPreferences must NOT contain plaintext secret preimage or witnessScriptHex
        val rawPrefs = app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).all.values.joinToString("|")
        assertFalse("Preimage must never be stored in plaintext", rawPrefs.contains(pair.secretPreimageHex))
        assertFalse("Witness script must never be stored in plaintext", rawPrefs.contains(btcContract.witnessScriptHex))

        // Reload via fresh store instance (simulates process death / restart)
        val store2 = HtlcSwapPersistenceStore(app, prefsName = prefsName, testSecretKey = testKey)
        val reloaded = store2.getById(record.swapId)
        assertNotNull(reloaded)
        assertEquals(pair.secretPreimageHex, reloaded!!.secretPreimageHex)
        assertEquals(btcContract.witnessScriptHex, reloaded.witnessScriptHex)
        assertEquals(btcContract.p2wshAddress, reloaded.p2wshAddress)

        // Must refuse deletion while swap is still active (even after claim is only in mempool)
        assertFalse(store2.removeIfConfirmedTerminal(record.swapId))
        store2.markBroadcasted(record.swapId, "cc".repeat(32), 0)
        assertFalse(store2.removeIfConfirmedTerminal(record.swapId))
        store2.markSettlementBroadcasted(record.swapId, isClaim = true, settlementTxId = "dd".repeat(32))
        assertFalse(store2.removeIfConfirmedTerminal(record.swapId))
        assertEquals(1, store2.listActive().size)

        // Once settlement tx confirms on-chain, status advances to CLAIMED_CONFIRMED and dismissal is allowed
        val reconciled = store2.reconcileWithConfirmedTxs(setOf("dd".repeat(32)))
        assertEquals(HtlcSwapLifecycleStatus.CLAIMED_CONFIRMED, reconciled.first().status)
        assertTrue(store2.listActive().isEmpty())
        assertTrue(store2.removeIfConfirmedTerminal(record.swapId))
        assertTrue(store2.listAll().isEmpty())
    }

    @Test
    fun p0_2_mintlayerHtlcSignAndBroadcast_persistsBeforeBroadcastAndRetainsOnFailure() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val testKey = SecretKeySpec(ByteArray(32) { (it + 11).toByte() }, "AES")
        val htlcStore = HtlcSwapPersistenceStore(app, prefsName = "test_wave1_ml_htlc_broadcast", testSecretKey = testKey)
        htlcStore.clearAll()

        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCryptoEngine,
            keyStoreAlias = "test_wave1_ml_vault",
            prefsName = "test_wave1_ml_vault_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(mnemonicA, null, "Test ML", backupVerified = true).getOrThrow()

        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val persistedBeforeNetworkCall = AtomicBoolean(false)
        val failBroadcast = AtomicBoolean(true)

        val mockOkHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                // Assert record is ALREADY persisted BEFORE HTTP broadcast completes!
                val found = htlcStore.findBySecretHash(pair.sha256HashHex)
                if (found.any { it.secretPreimageHex == pair.secretPreimageHex && it.status == HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST }) {
                    persistedBeforeNetworkCall.set(true)
                }
                val code = if (failBroadcast.get()) 500 else 200
                val body = if (failBroadcast.get()) """{"error":"mempool timeout"}""" else """{"tx_id":"${"1a".repeat(32)}"}"""
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val apiClient = MintlayerApiV2Client(httpClient = mockOkHttp)
        val engine = MintlayerHtlcSwapEngine(cryptoEngine = fakeCryptoEngine, apiClient = apiClient)

        val plan = engine.prepareInitiateHtlc(
            snapshot = buildMlSnapshot(),
            amountAtoms = BigInteger("50000000000000"),
            secretHashHex = pair.sha256HashHex,
            spendAddress = counterpartyAddr,
            refundAddress = receiveAddr0,
            refundTimelockBlocks = 1440L,
            btcCounterpartyTimelockBlocks = 72,
            generatedSecretPreimageHex = pair.secretPreimageHex,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000"),
            btcSwapRole = HtlcSwapRole.RESPONDER,
            accountId = profile.accountId
        ).getOrThrow()

        // 1) Broadcast fails -> preimage MUST already have been persisted and MUST remain retained!
        val failedRes = engine.signAndBroadcast(vault, plan, persistenceStore = htlcStore)
        assertTrue(failedRes.isFailure)
        assertTrue("Secret MUST be persisted BEFORE HTTP broadcast", persistedBeforeNetworkCall.get())
        val afterFail = htlcStore.findBySecretHash(pair.sha256HashHex)
        assertEquals(1, afterFail.size)
        assertEquals(HtlcSwapLifecycleStatus.BROADCAST_FAILED, afterFail.first().status)
        assertEquals(pair.secretPreimageHex, afterFail.first().secretPreimageHex)

        // 2) Retry broadcast succeeds -> status advances to BROADCAST_MEMPOOL with funding txid
        failBroadcast.set(false)
        val okRes = engine.signAndBroadcast(vault, plan, persistenceStore = htlcStore)
        assertTrue("Broadcast should succeed: ${okRes.exceptionOrNull()}", okRes.isSuccess)
        val afterOk = htlcStore.findBySecretHash(pair.sha256HashHex)
        assertEquals(HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL, afterOk.first().status)
        assertEquals("1a".repeat(32), afterOk.first().fundingTxId)
        assertEquals(pair.secretPreimageHex, afterOk.first().secretPreimageHex)
    }

    @Test
    fun p0_2_bitcoinHtlcFunding_persistsWitnessScriptBeforeBroadcastAndRetainsOnFailure() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val testKey = SecretKeySpec(ByteArray(32) { (it + 19).toByte() }, "AES")
        val htlcStore = HtlcSwapPersistenceStore(app, prefsName = "test_wave1_btc_htlc_broadcast", testSecretKey = testKey)
        htlcStore.clearAll()

        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCryptoEngine,
            keyStoreAlias = "test_wave1_btc_vault",
            prefsName = "test_wave1_btc_vault_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(mnemonicA, null, "Test BTC", backupVerified = true).getOrThrow()

        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val acctB = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicB, null)
        val persistedBeforeBroadcast = AtomicBoolean(false)
        val shouldFail = AtomicBoolean(true)

        val fakeEsplora = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats? = null
            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> = emptyList()
            override suspend fun fetchAddressTxsJson(address: String): JSONArray = JSONArray()
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
            override suspend fun fetchChainTipHeight(): Long = 890_000L
            override suspend fun fetchBtcSpotPriceUsd(): Double = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> {
                val active = htlcStore.findBySecretHash(pair.sha256HashHex)
                if (active.any { it.chainLeg == HtlcSwapChainLeg.BITCOIN && it.witnessScriptHex.isNotBlank() && it.status == HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST }) {
                    persistedBeforeBroadcast.set(true)
                }
                return if (shouldFail.get()) Result.failure(IOException("Esplora timeout"))
                else Result.success("ee".repeat(32))
            }
        }

        val btcEngine = BitcoinWalletSyncAndTxEngine(esplora = fakeEsplora)
        val plan = btcEngine.prepareBtcHtlcFunding(
            snapshot = buildBtcSnapshot(),
            secretHashHex = pair.sha256HashHex,
            counterpartySpendPubKeyHex = acctB.primarySegwitPubKeyHex,
            amountSats = 100_000L,
            refundCsvBlocks = 72,
            feeRateSatPerVb = 10,
            mlCounterpartyTimelockBlocks = 1440L,
            role = HtlcSwapRole.RESPONDER,
            accountId = profile.accountId
        ).getOrThrow()

        val failRes = btcEngine.signAndBroadcastBtcSend(vault, plan, persistenceStore = htlcStore)
        assertTrue(failRes.isFailure)
        assertTrue("BTC P2WSH witnessScriptHex MUST be persisted BEFORE broadcast", persistedBeforeBroadcast.get())
        val savedAfterFail = htlcStore.findBySecretHash(pair.sha256HashHex).first()
        assertEquals(HtlcSwapLifecycleStatus.BROADCAST_FAILED, savedAfterFail.status)
        assertEquals(plan.htlcContractSpec!!.witnessScriptHex, savedAfterFail.witnessScriptHex)

        shouldFail.set(false)
        val okRes = btcEngine.signAndBroadcastBtcSend(vault, plan, persistenceStore = htlcStore)
        assertTrue("BTC HTLC broadcast should succeed: ${okRes.exceptionOrNull()}", okRes.isSuccess)
        val savedAfterOk = htlcStore.findBySecretHash(pair.sha256HashHex).first()
        assertEquals(HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL, savedAfterOk.status)
        assertEquals("ee".repeat(32), savedAfterOk.fundingTxId)
    }

    @Test
    fun p0_2_tradeDexHtlcBridgeCard_rendersRecoveryVaultWithCopyControls() {
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val rec = PersistedHtlcSwapRecord(
            swapId = "btc_recovery_demo_1",
            chainLeg = HtlcSwapChainLeg.BITCOIN,
            role = HtlcSwapRole.RESPONDER,
            status = HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL,
            secretPreimageHex = pair.secretPreimageHex,
            secretHashHex = pair.sha256HashHex,
            assetSymbol = "BTC",
            amountDisplay = "0.005 BTC",
            amountBaseUnits = "500000",
            p2wshAddress = "bc1qtestp2wshaddress000000000000000000000000000000000000000000",
            witnessScriptHex = "63a820${pair.sha256HashHex}88",
            fundingTxId = "ab".repeat(32),
            fundingVout = 0
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TradeDexHtlcBridgeCard(
                        profile = null,
                        snapshot = buildMlSnapshot(),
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
                        persistedHtlcSwaps = listOf(rec)
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("trade_desk_tab_1").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("htlc_recovery_vault_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("htlc_recovery_item_btc_recovery_demo_1").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("htlc_recovery_copy_secret_btc_recovery_demo_1").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("htlc_recovery_copy_script_btc_recovery_demo_1").performScrollTo().assertIsDisplayed()
    }

    // =========================================================================
    // P0-3: HARD ASYMMETRIC TIMELOCK SAFETY MARGIN & MANDATORY UI GUARD
    // =========================================================================

    @Test
    fun p0_3_asymmetricTimelock_enforcesMaxDoubleOrPlus12HoursMarginAndAsymmetricDefaults() {
        // Asymmetric defaults: ML 1440 blocks (~48h) vs BTC 72 blocks (~12h)
        assertEquals(1440L, MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS)
        assertEquals(72, MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS)
        assertTrue(
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                btcCsvBlocks = MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS,
                mlLockBlocks = MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS,
                role = HtlcSwapRole.RESPONDER
            ).isSuccess
        )

        // Previously accepted 10-minute margin MUST now be REJECTED (btc=143 [23.83h] vs ml=720 [24h])
        assertTrue(
            "10-minute safety margin (143 BTC vs 720 ML) MUST be rejected",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(143, 720L, HtlcSwapRole.RESPONDER).isFailure
        )
        assertTrue(
            "10-minute margin for BTC initiator (73 BTC vs 360 ML) MUST be rejected",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(73, 360L, HtlcSwapRole.INITIATOR).isFailure
        )

        // Must satisfy BOTH >= 2*responder AND >= responder + 12h
        // Case A: responder = 24h (144 BTC), 2*24h = 48h (1440 ML) > 24h + 12h = 36h (1080 ML)
        assertTrue(
            "ML=1080 (36h) < 2*BTC(24h)=48h MUST be rejected",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(144, 1080L, HtlcSwapRole.RESPONDER).isFailure
        )
        assertTrue(
            "ML=1440 (48h) == 2*BTC(24h) MUST succeed",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(144, 1440L, HtlcSwapRole.RESPONDER).isSuccess
        )

        // Case B: responder = 1h (6 BTC), 1h + 12h = 13h (390 ML) > 2*1h = 2h (60 ML)
        assertTrue(
            "ML=60 (2h) < BTC(1h)+12h=13h MUST be rejected",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(6, 60L, HtlcSwapRole.RESPONDER).isFailure
        )
        assertTrue(
            "ML=390 (13h) == BTC(1h)+12h MUST succeed",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(6, 390L, HtlcSwapRole.RESPONDER).isSuccess
        )

        // BTC Initiator role boundary checks
        assertTrue(
            "BTC=144 (24h) == max(2*12h, 12h+12h) for ML=360 (12h) MUST succeed",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(144, 360L, HtlcSwapRole.INITIATOR).isSuccess
        )
        assertTrue(
            "BTC=216 (36h) < 2*ML(24h)=48h MUST fail for BTC initiator",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(216, 720L, HtlcSwapRole.INITIATOR).isFailure
        )
        assertTrue(
            "BTC=288 (48h) == 2*ML(24h) MUST succeed for BTC initiator",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(288, 720L, HtlcSwapRole.INITIATOR).isSuccess
        )
    }

    @Test
    fun p0_3_tradeActionBottomSheet_requiresCompanionBtcTimelockAndRejectsUnsafeMargin() {
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val preparedCalled = AtomicBoolean(false)

        composeTestRule.setContent {
            MyApplicationTheme {
                TradeActionBottomSheet(
                    request = ActiveTradeSheetRequest.InitiateHtlcSwap,
                    snapshot = buildMlSnapshot(),
                    bridgeFees = MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES,
                    spotPriceUsd = 0.05,
                    onDismiss = {},
                    onPrepareCreateOrder = { _, _, _, _, _, _ -> },
                    onPrepareFillOrder = { _, _, _, _ -> },
                    onPrepareConcludeOrder = { _, _, _ -> },
                    onSignAndBroadcastDex = { _, _ -> },
                    onPrepareInitiateHtlc = { _, _, _, _, _, _, _ -> preparedCalled.set(true) },
                    onPrepareClaimHtlc = { _, _, _, _ -> },
                    onPrepareRefundHtlc = { _, _, _ -> },
                    onSignAndBroadcastHtlc = { _, _ -> },
                    onPrepareBridge = { _, _, _, _, _, _, _ -> },
                    onExecuteBridge = { _, _ -> },
                    onInspectBroadcastTx = {},
                    onPrepareInitiateHtlcWithTimelock = { _, _, _, _, _, _, _, _, _ -> preparedCalled.set(true) }
                )
            }
        }

        composeTestRule.onNodeWithTag("htlc_amount_input").performScrollTo().performTextInput("100")
        composeTestRule.onNodeWithTag("htlc_secret_hash_input").performScrollTo().performTextInput(pair.sha256HashHex)
        composeTestRule.onNodeWithTag("htlc_spend_addr_input").performScrollTo().performTextInput(counterpartyAddr)

        // Clearing companion BTC CSV MUST block submission
        composeTestRule.onNodeWithTag("htlc_companion_btc_csv_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("trade_prepare_btn").performScrollTo().performClick()
        assertFalse("Blank companion BTC CSV must block HTLC initiation", preparedCalled.get())

        // Unsafe companion BTC CSV (200 BTC = 33.3h vs 1440 ML = 48h < 2*33.3h) MUST block submission
        composeTestRule.onNodeWithTag("htlc_companion_btc_csv_input").performScrollTo().performTextInput("200")
        composeTestRule.onNodeWithTag("trade_prepare_btn").performScrollTo().performClick()
        assertFalse("Unsafe BTC CSV margin must block HTLC initiation", preparedCalled.get())

        // Safe companion BTC CSV (72 BTC = 12h vs 1440 ML = 48h) MUST invoke callback
        composeTestRule.onNodeWithTag("htlc_companion_btc_csv_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("htlc_companion_btc_csv_input").performScrollTo().performTextInput("72")
        composeTestRule.onNodeWithTag("trade_prepare_btn").performScrollTo().performClick()
        assertTrue("Safe asymmetric companion BTC CSV should allow HTLC initiation", preparedCalled.get())
    }

    // =========================================================================
    // P1-3: FAIL-CLOSED BTC WITNESS SCRIPT & ESPLORA OUTPOINT CROSS-VERIFICATION
    // =========================================================================

    @Test
    fun p1_3_bitcoinCryptoEngine_failsClosedOnMalformedWitnessScriptForClaimAndRefund() {
        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val malformedScriptHex = "51" // OP_TRUE — definitely not a valid HTLC witness script!

        try {
            BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
                mnemonic = mnemonicA,
                passphrase = null,
                htlcTxid = "11".repeat(32),
                htlcVout = 0,
                htlcAmountSats = 100_000L,
                witnessScriptHex = malformedScriptHex,
                secretPreimageHex = pair.secretPreimageHex,
                signerChainType = HdChainType.EXTERNAL,
                signerKeyIndex = 0,
                destinationAddress = acctA.primarySegwitAddress,
                feeSats = 1_500L
            )
            fail("Claim on malformed witness script MUST fail closed")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Malformed", ignoreCase = true))
        }

        try {
            BitcoinCryptoEngine.buildAndSignBtcHtlcRefund(
                mnemonic = mnemonicA,
                passphrase = null,
                htlcTxid = "11".repeat(32),
                htlcVout = 0,
                htlcAmountSats = 100_000L,
                witnessScriptHex = malformedScriptHex,
                refundCsvBlocks = 72,
                signerChainType = HdChainType.EXTERNAL,
                signerKeyIndex = 0,
                destinationAddress = acctA.primarySegwitAddress,
                feeSats = 1_500L
            )
            fail("Refund on malformed witness script MUST fail closed")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Malformed", ignoreCase = true))
        }
    }

    @Test
    fun p1_3_bitcoinWalletEngine_crossVerifiesOutpointScriptPubKeyAndValueViaEsplora() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCryptoEngine,
            keyStoreAlias = "test_wave1_p1_3_vault",
            prefsName = "test_wave1_p1_3_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(mnemonicA, null, "P1-3 BTC", backupVerified = true).getOrThrow()

        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )
        val expectedSpk = BitcoinCryptoEngine.p2wshScriptPubKeyHex(contract.witnessScriptHex)
        val fundingTxid = "ab".repeat(32)
        val broadcastCalls = AtomicInteger(0)

        var returnedSpk = "0020" + "ff".repeat(32) // Wrong scriptPubKey initially
        var returnedValueSats = 250_000L

        val fakeEsplora = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats? = null
            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> = emptyList()
            override suspend fun fetchAddressTxsJson(address: String): JSONArray {
                val tx = JSONObject().apply {
                    put("txid", fundingTxid)
                    put("vin", JSONArray())
                    put(
                        "vout",
                        JSONArray().put(
                            JSONObject().apply {
                                put("scriptpubkey", returnedSpk)
                                put("scriptpubkey_type", "v0_p2wsh")
                                put("scriptpubkey_address", contract.p2wshAddress)
                                put("value", returnedValueSats)
                            }
                        )
                    )
                }
                return JSONArray().put(tx)
            }
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
            override suspend fun fetchChainTipHeight(): Long = 890_000L
            override suspend fun fetchBtcSpotPriceUsd(): Double = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> {
                broadcastCalls.incrementAndGet()
                return Result.success("f1".repeat(32))
            }
        }

        val btcEngine = BitcoinWalletSyncAndTxEngine(esplora = fakeEsplora)

        // 1) Mismatched scriptPubKey MUST fail closed BEFORE signing or broadcasting preimage
        val badSpkRes = btcEngine.signAndBroadcastBtcHtlcClaim(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            secretPreimageHex = pair.secretPreimageHex,
            destinationAddress = acctA.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue("Mismatched scriptPubKey must fail closed", badSpkRes.isFailure)
        assertEquals(0, broadcastCalls.get())

        // 2) Matching scriptPubKey but mismatched value MUST fail closed
        returnedSpk = expectedSpk
        returnedValueSats = 199_999L
        val badValRes = btcEngine.signAndBroadcastBtcHtlcRefund(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            refundCsvBlocks = 72,
            destinationAddress = acctA.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue("Mismatched outpoint value must fail closed", badValRes.isFailure)
        assertEquals(0, broadcastCalls.get())

        // 3) Matching scriptPubKey AND matching value succeeds and broadcasts cleanly
        returnedValueSats = 250_000L
        val okClaimRes = btcEngine.signAndBroadcastBtcHtlcClaim(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            secretPreimageHex = pair.secretPreimageHex,
            destinationAddress = acctA.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue("Verified outpoint claim must succeed: ${okClaimRes.exceptionOrNull()}", okClaimRes.isSuccess)
        assertEquals(1, broadcastCalls.get())
    }

    // =========================================================================
    // P0-4 & P1-8: BRIDGE API v1, BIGDECIMAL, KECCAK-256 EIP-55 & PERSISTENCE
    // =========================================================================

    @Test
    fun p0_4_bridgeApiClient_parsesRealV1FeesFailClosesMissingUuidAndMapsManualToFailed() {
        val client = MintlayerBridgeApiClient()

        // 1) Official Bridge API v1 schema: fixed_fee & %-suffixed percentage_fee
        val liveFeesJson = """
            {
              "fees": {
                "ML": {
                  "decimals": 11,
                  "min_amount": "100",
                  "mintlayer_to_ethereum": { "fixed_fee": "25", "percentage_fee": "0.1%" },
                  "ethereum_to_mintlayer": { "fixed_fee": "5", "percentage_fee": "0.15%" },
                  "mintlayer_deposit_address": "$bridgeVaultAddr"
                }
              }
            }
        """.trimIndent()
        val parsed = client.parseFeesJson(liveFeesJson)
        assertEquals(1, parsed.size)
        val ml = parsed.first()
        assertTrue("Parsed real v1 fees must set isLiveFromBridgeApi = true", ml.isLiveFromBridgeApi)
        assertEquals(BigDecimal("25"), ml.toEthFixedFeeDecimal)
        assertEquals(BigDecimal("0.1"), ml.toEthPercentFeeDecimal)
        assertEquals(BigDecimal("0.15"), ml.toMlPercentFeeDecimal)

        // Exact sequential formula: (1000 - 25) * (1 - 0.1 / 100) = 975 * 0.999 = 974.025
        val net = ml.computeNetReceivedDecimal(BridgeDirection.MINTLAYER_TO_EVM, BigDecimal("1000"))
        val fee = ml.computeBridgeFeeDecimal(BridgeDirection.MINTLAYER_TO_EVM, BigDecimal("1000"))
        assertEquals(0, net.compareTo(BigDecimal("974.025")))
        assertEquals(0, fee.compareTo(BigDecimal("25.975")))

        // 2) Fallback entry without live fee fields MUST NOT set isLiveFromBridgeApi = true
        val emptyFeesJson = """{"fees": {"ML": {"mintlayer_deposit_address": "$bridgeVaultAddr"}}}"""
        val emptyParsed = client.parseFeesJson(emptyFeesJson)
        assertFalse("Missing live fee fields must leave isLiveFromBridgeApi = false", emptyParsed.first().isLiveFromBridgeApi)

        // 3) bridge_request_uuid parsed cleanly; missing UUID MUST FAIL CLOSED (never fabricate UUID.randomUUID)
        val validReq = client.parseBridgeRequestJson(
            JSONObject(
                """
                {
                  "bridge_request_uuid": "br-987654321",
                  "source_chain": "Mintlayer",
                  "asset": "ML",
                  "amount": "1234.56789012345",
                  "amount_after_fees": "1208.35832223332",
                  "receiver_address": "$validEip55Addr",
                  "status": "MANUAL"
                }
                """.trimIndent()
            )
        )
        assertEquals("br-987654321", validReq.requestUuid)
        assertEquals(BridgeSettlementStage.FAILED, validReq.stage)
        assertEquals(0, validReq.amountBigDecimal.compareTo(BigDecimal("1234.56789012345")))

        try {
            client.parseBridgeRequestJson(JSONObject("""{"status":"PendingDeposit","asset":"ML","amount":"100"}"""))
            fail("Missing bridge_request_uuid MUST fail closed instead of fabricating a random UUID")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("bridge_request_uuid"))
        }

        // 4) MANUAL stage maps directly to FAILED / Attention
        assertEquals(BridgeSettlementStage.FAILED, BridgeSettlementStage.fromRawApiState("MANUAL"))
        assertEquals(BridgeSettlementStage.FAILED, BridgeSettlementStage.fromRawApiState("ManualIntervention"))
    }

    @Test
    fun p1_8_keccak256Eip55Validation_andBigDecimalEndToEndAndManualDepositRejection() = runTest {
        // 1) Official Ethereum EIP-55 test vectors via pure-Kotlin Keccak-256
        assertEquals(validEip55Addr, MintlayerBridgeOrchestrator.toEip55ChecksumAddress(validEip55Addr.lowercase()))
        assertEquals(usdtEip55Addr, MintlayerBridgeOrchestrator.toEip55ChecksumAddress(usdtEip55Addr.lowercase()))
        assertEquals(EvmAddressChecksumStatus.VALID_CHECKSUM, MintlayerBridgeOrchestrator.evaluateEvmAddress(validEip55Addr))
        assertEquals(EvmAddressChecksumStatus.ALL_LOWERCASE_UNCHECKSUMMED, MintlayerBridgeOrchestrator.evaluateEvmAddress(validEip55Addr.lowercase()))

        // Flip last character case -> MUST be INVALID_CHECKSUM
        val badChecksum = validEip55Addr.dropLast(1) + "D"
        assertEquals(EvmAddressChecksumStatus.INVALID_CHECKSUM, MintlayerBridgeOrchestrator.evaluateEvmAddress(badChecksum))
        assertFalse(MintlayerBridgeOrchestrator.isValidEvmAddress(badChecksum))

        val orchestrator = MintlayerBridgeOrchestrator(MintlayerBridgeApiClient(), fakeCryptoEngine, null)
        val snap = buildMlSnapshot()
        val liveSchedule = BridgeAssetFeeSchedule(
            assetSymbol = "ML",
            mintlayerTokenId = null,
            decimals = 11,
            toEthFixedFee = 25.0,
            toEthPercentFee = 0.1,
            toMlFixedFee = 5.0,
            toMlPercentFee = 0.1,
            minBridgeAmount = 100.0,
            mintlayerDepositAddress = bridgeVaultAddr,
            evmDepositAddress = usdtEip55Addr,
            isLiveFromBridgeApi = true,
            toEthFixedFeeDecimal = BigDecimal("25"),
            toEthPercentFeeDecimal = BigDecimal("0.1"),
            toMlFixedFeeDecimal = BigDecimal("5"),
            toMlPercentFeeDecimal = BigDecimal("0.1"),
            minBridgeAmountDecimal = BigDecimal("100")
        )

        // 2) Bad EIP-55 checksum MUST fail closed
        val badEvmRes = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = liveSchedule,
            amountDecimal = BigDecimal("1000"),
            receiverAddress = badChecksum,
            snapshot = snap,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Invalid EIP-55 mixed-case address MUST fail closed", badEvmRes.isFailure)

        // 3) Unverified manual deposit address override MUST fail closed
        val overrideRes = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = liveSchedule,
            amountDecimal = BigDecimal("1000"),
            receiverAddress = validEip55Addr,
            depositAddressOverride = attackerVaultAddr,
            snapshot = snap,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Unverified arbitrary manual deposit override MUST fail closed", overrideRes.isFailure)

        // 4) Exact 11-decimal BigDecimal preserves every atom without Double precision loss
        val exactAmount = BigDecimal("12345678.12345678901")
        val exactRes = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = liveSchedule,
            amountDecimal = exactAmount,
            receiverAddress = validEip55Addr,
            snapshot = snap,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000"),
            requireLiveSchedule = true
        )
        assertTrue("Exact BigDecimal bridge plan should succeed: ${exactRes.exceptionOrNull()}", exactRes.isSuccess)
        val plan = exactRes.getOrThrow()
        assertEquals(BigInteger("1234567812345678901"), plan.amountAtoms)
        assertEquals(0, plan.amountBigDecimal.compareTo(exactAmount))
    }

    @Test
    fun p1_8_bridgeTransferPersistenceStore_roundTripsAcrossRestartsAndUpdatesFromLiveEvent() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefsName = "test_wave1_bridge_store_1"
        val testKey = SecretKeySpec(ByteArray(32) { (it + 23).toByte() }, "AES")
        val store1 = BridgeTransferPersistenceStore(app, prefsName = prefsName, testSecretKey = testKey)
        store1.clearAll()

        val exactAmt = BigDecimal("12345678.12345678901")
        val exactNet = BigDecimal("12333307.47033333222")
        val transfer = TrackedBridgeTransfer(
            requestUuid = "bridge-uuid-persist-1",
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            assetSymbol = "ML",
            amountDecimal = exactAmt.toDouble(),
            amountAfterFeesDecimal = exactNet.toDouble(),
            receiverAddress = validEip55Addr,
            depositAddress = bridgeVaultAddr,
            sourceTxId = "4d".repeat(32),
            signedIntentHex = "deadbeef".repeat(16),
            stage = BridgeSettlementStage.CONFIRMING,
            rawApiState = "Confirming",
            amountBigDecimal = exactAmt,
            amountAfterFeesBigDecimal = exactNet
        )
        assertTrue(store1.upsert(transfer).isSuccess)

        // Verify encrypted at rest
        val rawPrefs = app.getSharedPreferences(prefsName, Context.MODE_PRIVATE).all.values.joinToString("|")
        assertFalse("Signed intent must be encrypted at rest", rawPrefs.contains("deadbeef"))

        // Reload in second store instance (simulates process restart)
        val store2 = BridgeTransferPersistenceStore(app, prefsName = prefsName, testSecretKey = testKey)
        val loaded = store2.getByUuid("bridge-uuid-persist-1")
        assertNotNull(loaded)
        assertEquals(0, loaded!!.amountBigDecimal.compareTo(exactAmt))
        assertEquals(0, loaded.amountAfterFeesBigDecimal.compareTo(exactNet))
        assertEquals("deadbeef".repeat(16), loaded.signedIntentHex)

        // Live event transitioning to MANUAL -> FAILED persists cleanly
        store2.updateFromLiveEvent(
            BridgeLiveEvent(
                eventType = "BridgeRequestNewState",
                uuid = "bridge-uuid-persist-1",
                rawState = "MANUAL",
                stage = BridgeSettlementStage.fromRawApiState("MANUAL")
            )
        )
        val afterEvent = store2.getByUuid("bridge-uuid-persist-1")
        assertEquals(BridgeSettlementStage.FAILED, afterEvent?.stage)
        assertEquals("MANUAL", afterEvent?.rawApiState)
    }
}
