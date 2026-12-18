package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.BackgroundAlertCheckpoints
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRule
import com.example.data.model.AlertTransactionType
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.ExchangeType
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.NetworkType
import com.example.data.model.NotificationPreferences
import com.example.data.model.SurveillanceAlert
import com.example.data.model.WalletLabelType
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.UtxoReconciliationStatus
import com.example.data.repository.MintlayerRepository
import com.example.ui.notifications.MintlayerNotificationHelper
import com.example.ui.screens.isNativeOnChainAlertVisible
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.BridgeDirection
import com.example.wallet.BridgeSettlementStage
import com.example.wallet.BridgeTransferPersistenceStore
import com.example.wallet.BtcRbfMetadata
import com.example.wallet.DecodedDexTxMeta
import com.example.wallet.DecodedStakingTxMeta
import com.example.wallet.DecodedTxInputItem
import com.example.wallet.DecodedTxOutputItem
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedBtcAddressState
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerBridgeOrchestrator
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerDexTransactionBuilder
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.OrderActionInputSpec
import com.example.wallet.PendingSpentUtxoTracker
import com.example.wallet.SendAssetRequest
import com.example.wallet.SignedBridgeDepositResult
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletDexLockedOrder
import com.example.wallet.WalletHdIndexerPort
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletTransactionHistoryEngine
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import com.example.wallet.WalletTxTokenDelta
import com.example.wallet.WalletVaultManager
import com.example.widget.MintlayerAioWidgetStore
import com.example.widget.MintlayerWidgetSnapshot
import com.example.worker.BgChainSnapshot
import com.example.worker.OnChainAlertEvaluator
import com.example.worker.OnChainBackgroundAlertWorker
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Comprehensive regression suite covering P0, P1, P2, and P3 fixes introduced in Mintlayer AIO v2.1.10.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V2110BugAuditRegressionTest {

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val validEip55Addr = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 31 + index * 17 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 37 + i * 19) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private val receiveAddr0 = deterministicMtc(0, 0)
    private val receiveAddr1 = deterministicMtc(0, 1)
    private val changeAddr0 = deterministicMtc(1, 0)
    private val counterpartyAddr = deterministicMtc(0, 88)
    private val bridgeVaultAddr = deterministicMtc(0, 77)
    private val orderId1 = deterministicBech32m("mordr", 101)
    private val tokenA = deterministicBech32m("mmltk", 11)
    private val tokenB = deterministicBech32m("mmltk", 22)

    private fun buildBoundaryCryptoEngine(): MintlayerCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(32) { 1 }, ByteArray(33) { 2 }, receiveAddr0)

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        // 2 outputs cross 1 KB boundary -> 1020 bytes (ceil 2 KB = 2x feeRate); 1 output -> 980 bytes (ceil 1 KB = 1x feeRate)
        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = if (outputs.size >= 2) 1_020L else 980L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "aa".repeat(32),
            signedTxHex = "cafe".repeat(32),
            estimatedSizeBytes = estimateTransferSizeBytes(inputs, outputs)
        )

        override fun buildAndSignBridgeDepositWithIntent(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            intentMessage: String,
            inclusionBlockHeight: Long
        ): SignedBridgeDepositResult = SignedBridgeDepositResult(
            txId = "bb".repeat(32),
            signedTxHex = "1234".repeat(32),
            signedIntentHex = "5678".repeat(32),
            estimatedSizeBytes = estimateTransferSizeBytes(inputs, outputs)
        )
    }

    private fun buildMlSnapshot(
        spendableMlAtoms: BigInteger,
        chainTipHeight: Long = 810_000L,
        dexOrders: List<WalletDexLockedOrder> = emptyList()
    ): NonCustodialWalletSnapshot {
        val utxo = SpendableUtxoInputSpec(
            sourceIdHex = "11".repeat(32),
            outputIndex = 0,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = spendableMlAtoms
        )
        return NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr1,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = changeAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = chainTipHeight,
            spendableMlAtoms = spendableMlAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = dexOrders.fold(BigInteger.ZERO) { acc, o -> acc + o.lockedMlAtoms },
            derivedAddresses = listOf(
                DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0, liquidAtoms = spendableMlAtoms)
            ),
            spendableUtxos = listOf(utxo),
            delegations = emptyList(),
            dexLockedOrders = dexOrders,
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
    }

    // =========================================================================
    // P0-1: 20-BYTE HASH160 HTLC PARITY + LEGACY 32-BYTE SHA-256 BTC SUPPORT
    // =========================================================================

    @Test
    fun p0_1_htlcUses20ByteHash160AndSupportsLegacySha256BtcHtlc() = runTest {
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        assertEquals(64, pair.secretPreimageHex.length)
        assertEquals(40, pair.sha256HashHex.length)
        assertEquals(pair.sha256HashHex, pair.hash160HashHex)

        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val acctB = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicB, null)

        // Canonical 20-byte OP_HASH160 BTC contract
        val h160Contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundPubKeyHex = acctB.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )
        assertTrue("Expected OP_HASH160 + PUSH20 (63a914...)", h160Contract.witnessScriptHex.startsWith("63a914${pair.sha256HashHex}88"))
        val parsedH160 = BitcoinCryptoEngine.parseHtlcWitnessScript(h160Contract.witnessScriptHex)
        assertNotNull(parsedH160)
        assertEquals(pair.sha256HashHex, parsedH160!!.secretHashHex)
        assertTrue(MintlayerHtlcSwapEngine.preimageMatchesSecretHash(pair.secretPreimageHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), pair.sha256HashHex))
        assertFalse(MintlayerHtlcSwapEngine.preimageMatchesSecretHash(ByteArray(32), pair.sha256HashHex))

        val claimedH160 = BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
            mnemonic = mnemonicA,
            passphrase = null,
            htlcTxid = "22".repeat(32),
            htlcVout = 0,
            htlcAmountSats = 100_000L,
            witnessScriptHex = h160Contract.witnessScriptHex,
            secretPreimageHex = pair.secretPreimageHex,
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0,
            destinationAddress = acctA.primarySegwitAddress,
            feeSats = 1_500L
        )
        assertEquals(64, claimedH160.txid.length)

        // Legacy 32-byte OP_SHA256 BTC contract must still parse and claim cleanly for pre-v2.1.10 recovery
        val legacySha256Hex = MessageDigest.getInstance("SHA-256")
            .digest(pair.secretPreimageHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(64, legacySha256Hex.length)

        val shaContract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = legacySha256Hex,
            spendPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundPubKeyHex = acctB.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )
        assertTrue("Expected legacy OP_SHA256 + PUSH32 (63a820...)", shaContract.witnessScriptHex.startsWith("63a820${legacySha256Hex}88"))
        val parsedSha = BitcoinCryptoEngine.parseHtlcWitnessScript(shaContract.witnessScriptHex)
        assertNotNull(parsedSha)
        assertEquals(legacySha256Hex, parsedSha!!.secretHashHex)
        assertTrue(MintlayerHtlcSwapEngine.preimageMatchesSecretHash(pair.secretPreimageHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), legacySha256Hex))

        val claimedSha = BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
            mnemonic = mnemonicA,
            passphrase = null,
            htlcTxid = "33".repeat(32),
            htlcVout = 0,
            htlcAmountSats = 100_000L,
            witnessScriptHex = shaContract.witnessScriptHex,
            secretPreimageHex = pair.secretPreimageHex,
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0,
            destinationAddress = acctA.primarySegwitAddress,
            feeSats = 1_500L
        )
        assertEquals(64, claimedSha.txid.length)

        // Mintlayer Initiate HTLC must accept 40-hex HASH160 and reject 64-hex SHA-256
        val htlcEngine = MintlayerHtlcSwapEngine(cryptoEngine = buildBoundaryCryptoEngine(), apiClient = null)
        val snap = buildMlSnapshot(BigInteger("100000000000000"))
        val rejectSha = htlcEngine.prepareInitiateHtlc(
            snapshot = snap,
            amountAtoms = BigInteger("10000000000000"),
            secretHashHex = legacySha256Hex,
            spendAddress = counterpartyAddr,
            refundAddress = receiveAddr0,
            refundTimelockBlocks = 1_440L,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Mintlayer HTLC initiate must reject 64-hex SHA-256 hash", rejectSha.isFailure)

        val acceptH160 = htlcEngine.prepareInitiateHtlc(
            snapshot = snap,
            amountAtoms = BigInteger("10000000000000"),
            secretHashHex = pair.sha256HashHex,
            spendAddress = counterpartyAddr,
            refundAddress = receiveAddr0,
            refundTimelockBlocks = 1_440L,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Mintlayer HTLC initiate must accept 40-hex HASH160 hash: ${acceptH160.exceptionOrNull()}", acceptH160.isSuccess)
    }

    // =========================================================================
    // P0-2 & P1-1: BTC RBF FEE INVARIANT & EXCLUDING REPLACED TX CHANGE OUTPUTS
    // =========================================================================

    @Test
    fun p0_2_and_p1_1_btcRbfBumpMaintainsExactFeeInvariantAndExcludesReplacedTxChange() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val changeAddr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.segwitZpub,
            BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            HdChainType.CHANGE,
            0
        )
        val externalRecipient = "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"
        val origTxId = "99".repeat(32)
        val origInputTxId = "44".repeat(32)
        val extraConfirmedTxId = "55".repeat(32)

        // Original tx spent 100,000 sats -> paid 94,000 external + 5,000 change (1,000 sat fee).
        // Snapshot includes:
        //  1) An unconfirmed change UTXO created by origTxId itself (MUST be excluded by P1-1!)
        //  2) An extra confirmed UTXO (only 10,000 sats)
        // Bump rate to 30 sat/vB: origInputs alone has 6,000 sats headroom for ~110 vB = 3,300 sats no-change
        // (leftover 2,700 sats >= 546 dust with no-change burn fallback on origInputs).
        val replacedTxChangeUtxo = BitcoinUtxoInputSpec(
            txid = origTxId,
            vout = 1,
            valueSats = 5_000L,
            address = changeAddr,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.CHANGE,
            keyIndex = 0,
            confirmed = false
        )
        val extraConfirmedUtxo = BitcoinUtxoInputSpec(
            txid = extraConfirmedTxId,
            vout = 0,
            valueSats = 1_200L, // deliberately too small to leave change after adding input vsize at high rate
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            confirmed = true
        )

        val snapshot = BitcoinWalletSnapshot(
            primarySegwitAddress = derived.primarySegwitAddress,
            primaryNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = derived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = derived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 1,
            nextUnusedNestedSegwitReceiveAddress = derived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 1,
            nextUnusedSegwitChangeAddress = changeAddr,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = 1_200L,
            unconfirmedDeltaSats = 5_000L,
            chainTipHeight = 890_000L,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = BitcoinFeeRecommendations(25, 15, 10, 5),
            derivedAddresses = listOf(
                DerivedBtcAddressState(
                    address = derived.primarySegwitAddress,
                    addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                    chainType = HdChainType.EXTERNAL,
                    index = 0,
                    confirmedSats = 1_200L,
                    txCount = 1
                ),
                DerivedBtcAddressState(
                    address = changeAddr,
                    addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                    chainType = HdChainType.CHANGE,
                    index = 0,
                    unconfirmedDeltaSats = 5_000L,
                    txCount = 1
                )
            ),
            spendableUtxos = listOf(replacedTxChangeUtxo, extraConfirmedUtxo),
            transactions = emptyList()
        )

        val originalTx = TransactionDetailRecord(
            txId = origTxId,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            blockHeight = null,
            blockId = null,
            timestampMs = 1_735_000_000_000L,
            actionType = WalletTxActionType.SENT,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = externalRecipient,
            assetSymbol = "BTC",
            btcNetSats = -95_000L,
            btcFeeSats = 1_000L,
            inputs = listOf(
                DecodedTxInputItem(
                    index = 0,
                    inputType = "BTC UTXO",
                    sourceOutpoint = "${origInputTxId.take(10)}:0",
                    address = derived.primarySegwitAddress,
                    isOwnDerivedAddress = true,
                    derivedPathLabel = "m/84'/0'/0'/0/0",
                    coinAtoms = BigInteger.valueOf(100_000L),
                    coinSymbol = "BTC",
                    coinDecimals = 8,
                    sourceTxId = origInputTxId,
                    sourceVout = 0,
                    sequence = BitcoinCryptoEngine.RBF_SEQUENCE
                )
            ),
            outputs = listOf(
                DecodedTxOutputItem(
                    index = 0,
                    outputType = "External BTC",
                    address = externalRecipient,
                    isOwnDerivedAddress = false,
                    coinAtoms = BigInteger.valueOf(94_000L),
                    coinSymbol = "BTC",
                    coinDecimals = 8
                ),
                DecodedTxOutputItem(
                    index = 1,
                    outputType = "Change",
                    address = changeAddr,
                    isOwnDerivedAddress = true,
                    derivedPathLabel = "m/84'/0'/0'/1/0",
                    coinAtoms = BigInteger.valueOf(5_000L),
                    coinSymbol = "BTC",
                    coinDecimals = 8
                )
            ),
            btcRbfMeta = BtcRbfMetadata(
                isRbfSignaled = true,
                vsizeBytes = 141L,
                feeRateSatPerVb = 7.1,
                allInputsOwn = true,
                canRbfBump = true
            )
        )

        val engine = BitcoinWalletSyncAndTxEngine()
        val planRes = engine.prepareBtcRbfBump(
            snapshot = snapshot,
            originalTx = originalTx,
            newFeeRateSatPerVb = 40,
            allowHighFeeOverride = true
        )
        assertTrue("RBF bump should succeed: ${planRes.exceptionOrNull()}", planRes.isSuccess)
        val plan = planRes.getOrThrow()

        // P1-1: Never spend an output from the transaction being replaced!
        assertTrue(
            "RBF replacement MUST NEVER select an output created by the replaced tx itself",
            plan.selectedInputs.none { it.txid.equals(origTxId, ignoreCase = true) }
        )
        // P0-2: Exact conservation invariant (inputsSum - outputsSum == feeSats)
        val inputSum = plan.selectedInputs.sumOf { it.valueSats }
        val outputSum = plan.outputs.sumOf { it.amountSats }
        assertEquals("RBF input-output delta must equal planned feeSats exactly", plan.feeSats, inputSum - outputSum)
        assertTrue("Replacement fee must strictly exceed original fee", plan.feeSats > 1_000L)
    }

    // =========================================================================
    // P0-3: ORDERS V1 MAINNET ACTIVATION CONSTANT & NULL NONCE COMPATIBILITY
    // =========================================================================

    @Test
    fun p0_3_dexOrdersV1AllowsNullNonceAtMainnetHeight411800Plus() = runTest {
        assertEquals(411_800L, MintlayerDexTransactionBuilder.ORDERS_V1_MAINNET_ACTIVATION_HEIGHT)
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val body = """
                    {
                      "conclude_destination": "$receiveAddr0",
                      "give_currency": { "type": "Coin" },
                      "ask_currency": { "type": "Token", "token_id": "$tokenA" },
                      "initially_given": { "atoms": "100000000000000" },
                      "give_balance": { "atoms": "100000000000000" },
                      "initially_asked": { "atoms": "100000000" },
                      "ask_balance": { "atoms": "100000000" },
                      "nonce": null,
                      "is_frozen": false
                    }
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val api = MintlayerApiV2Client(httpClient = mockHttp)
        val builder = MintlayerDexTransactionBuilder(cryptoEngine = buildBoundaryCryptoEngine(), apiClient = api)
        val ownOrder = WalletDexLockedOrder(
            orderId = orderId1,
            concludeDestination = receiveAddr0,
            lockedMlAtoms = BigInteger("100000000000000"),
            giveSymbol = "ML",
            askSymbol = "GOLD",
            giveTokenId = null,
            askTokenId = tokenA,
            giveDecimals = 11,
            askDecimals = 8,
            initiallyGivenAtoms = BigInteger("100000000000000"),
            initiallyAskedAtoms = BigInteger("100000000"),
            remainingGiveAtoms = BigInteger("100000000000000"),
            remainingAskAtoms = BigInteger("100000000"),
            nextNonce = 0L
        )
        // Exact activation boundary: chainTipHeight = 411,799 -> inclusionHeight = 411,800 (Orders V1 active!)
        val v1Snap = buildMlSnapshot(BigInteger("50000000000000"), chainTipHeight = 411_799L, dexOrders = listOf(ownOrder))
        val okV1 = builder.prepareConcludeOrder(
            snapshot = v1Snap,
            ownOrder = ownOrder,
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Orders V1 ConcludeOrder must accept JSON nonce: null at inclusionHeight >= 411,800: ${okV1.exceptionOrNull()}", okV1.isSuccess)
        assertEquals(0L, (okV1.getOrThrow().orderInput as OrderActionInputSpec.ConcludeOrder).nonce)

        // Pre-V1 boundary: chainTipHeight = 411,798 -> inclusionHeight = 411,799 (< 411,800 -> must fail closed on null nonce)
        val preV1Snap = v1Snap.copy(chainTipHeight = 411_798L)
        val failPreV1 = builder.prepareConcludeOrder(
            snapshot = preV1Snap,
            ownOrder = ownOrder,
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Pre-V1 ConcludeOrder must still fail closed on null nonce", failPreV1.isFailure)
    }

    // =========================================================================
    // P1-2 & P3-2: 1-OUTPUT NO-ML-CHANGE SWEEP FALLBACK NEAR 1 KB BOUNDARY
    // =========================================================================

    @Test
    fun p1_2_and_p3_2_singleOutputSweepNear1KbBoundaryZeroesChangeInSendHtlcAndBridge() = runTest {
        val boundaryCrypto = buildBoundaryCryptoEngine()
        val feeRate = BigInteger("100000000000") // 1 ML/KB
        // Available = 101.5 ML, send = 100 ML:
        //  - 2 outputs (1020 bytes -> 2 KB) needs 2.0 ML fee -> 102 ML > 101.5 ML (insufficient!)
        //  - 1 output  (980 bytes  -> 1 KB) needs 1.0 ML fee -> 101 ML <= 101.5 ML (fits! absorbs 1.5 ML as fee, 0 change!)
        val available = BigInteger("10150000000000") // 101.5 ML
        val sendAmt = BigInteger("10000000000000")   // 100.0 ML
        val snap = buildMlSnapshot(spendableMlAtoms = available)

        // 1) MintlayerTransactionBuilder
        val txBuilder = MintlayerTransactionBuilder(cryptoEngine = boundaryCrypto, apiClient = null)
        val sendPlan = txBuilder.prepareSendPlan(
            snapshot = snap,
            recipientAddress = counterpartyAddr,
            assetRequest = SendAssetRequest.NativeMl(sendAmt),
            feeRateOverrideAtomsPerKb = feeRate
        ).getOrThrow()
        assertEquals(BigInteger.ZERO, sendPlan.mlChangeAtoms)
        assertEquals(1, sendPlan.outputs.size)
        assertEquals(available - sendAmt, sendPlan.feeAtoms)

        // 2) MintlayerHtlcSwapEngine
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val htlcEngine = MintlayerHtlcSwapEngine(cryptoEngine = boundaryCrypto, apiClient = null)
        val htlcPlan = htlcEngine.prepareInitiateHtlc(
            snapshot = snap,
            amountAtoms = sendAmt,
            secretHashHex = pair.sha256HashHex,
            spendAddress = counterpartyAddr,
            refundAddress = receiveAddr0,
            refundTimelockBlocks = 1_440L,
            feeRateOverrideAtomsPerKb = feeRate
        ).getOrThrow()
        assertEquals(BigInteger.ZERO, htlcPlan.mlChangeAtoms)
        assertEquals(1, htlcPlan.outputs.size)
        assertEquals(available - sendAmt, htlcPlan.feeAtoms)

        // 3) MintlayerBridgeOrchestrator
        val mlBridgeAsset = MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES.first().copy(
            mintlayerDepositAddress = bridgeVaultAddr,
            isLiveFromBridgeApi = true,
            minBridgeAmount = 10.0,
            minBridgeAmountDecimal = java.math.BigDecimal("10.0")
        )
        val bridgeOrch = MintlayerBridgeOrchestrator(MintlayerBridgeApiClient(), boundaryCrypto, null)
        val bridgePlan = bridgeOrch.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = mlBridgeAsset,
            amountDecimal = 100.0,
            receiverAddress = validEip55Addr,
            snapshot = snap,
            feeRateOverrideAtomsPerKb = feeRate
        ).getOrThrow()
        assertEquals(BigInteger.ZERO, bridgePlan.mlChangeAtoms)
        assertEquals(1, bridgePlan.outputs.size)
        assertEquals(available - sendAmt, bridgePlan.networkFeeAtoms)
    }

    // =========================================================================
    // P1-3: RETAIN 100%-FILLED UNCONCLUDED DEX ORDERS IN WALLET HD SYNC
    // =========================================================================

    @Test
    fun p1_3_walletHdSyncRetains100PercentFilledUnconcludedDexOrder() = runTest {
        val prevOrder = WalletDexLockedOrder(
            orderId = orderId1,
            concludeDestination = receiveAddr0,
            lockedMlAtoms = BigInteger("100000000000000"),
            giveSymbol = "ML",
            askSymbol = "USDC",
            giveTokenId = null,
            askTokenId = tokenA,
            giveDecimals = 11,
            askDecimals = 6,
            initiallyGivenAtoms = BigInteger("100000000000000"),
            initiallyAskedAtoms = BigInteger("50000000"),
            remainingGiveAtoms = BigInteger("100000000000000"),
            remainingAskAtoms = BigInteger("50000000")
        )
        val prevSnap = buildMlSnapshot(BigInteger("10000000000000"), dexOrders = listOf(prevOrder))

        val mockIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 810_100L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
                AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.UTXO_AUTHORITATIVE_RESOLVED,
                    httpStatus = 200,
                    liquidAtoms = if (address == receiveAddr0) BigInteger("10000000000000") else BigInteger.ZERO,
                    lockedAtoms = BigInteger.ZERO
                )
            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray = JSONArray()
            override suspend fun fetchOrderDetail(orderId: String): JSONObject = JSONObject(
                """
                {
                  "order_id": "$orderId1",
                  "conclude_destination": "$receiveAddr0",
                  "give_currency": { "type": "Coin" },
                  "ask_currency": { "type": "Token", "token_id": "$tokenA" },
                  "initially_given": { "atoms": "100000000000000" },
                  "give_balance": { "atoms": "0" },
                  "initially_asked": { "atoms": "50000000" },
                  "ask_balance": { "atoms": "0" },
                  "concluded": false
                }
                """.trimIndent()
            )
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> =
                Triple("USDC", 6, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val syncEngine = WalletHdSyncEngine(cryptoEngine = buildBoundaryCryptoEngine(), indexer = mockIndexer)
        val refreshed = syncEngine.refreshFastPath(ByteArray(33) { 2 }, prevSnap)!!
        assertEquals(
            "100%-filled unconcluded DEX order MUST remain visible so maker can conclude & claim proceeds",
            1,
            refreshed.dexLockedOrders.size
        )
        assertEquals(orderId1, refreshed.dexLockedOrders.single().orderId)
        assertEquals(BigInteger.ZERO, refreshed.dexLockedOrders.single().remainingGiveAtoms)
        assertEquals(BigInteger.ZERO, refreshed.dexLockedOrders.single().remainingAskAtoms)
    }

    // =========================================================================
    // P1-4 & P2-24: BLOCK SILENT HARDWARE-AUTH DOWNGRADE ON RE-IMPORT
    // =========================================================================

    @Test
    fun p1_4_and_p2_24_vaultBlocksSilentHardwareAuthDowngrade() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = buildBoundaryCryptoEngine(),
            keyStoreAlias = "test_v2110_hw_downgrade_alias",
            prefsName = "test_v2110_hw_downgrade_prefs",
            keyProvider = keyProvider
        )
        vault.wipeVault()

        val encryptCipher = vault.prepareEncryptCipherForHardwareAuth().getOrThrow()
        val hwProfile = vault.createOrImportVault(
            rawMnemonic = mnemonicA,
            passphrase = null,
            walletName = "HW Vault",
            backupVerified = true,
            requireHardwareUserAuth = true,
            unlockedEncryptCipher = encryptCipher
        ).getOrThrow()
        assertTrue(hwProfile.hardwareAuthBound)

        // Attempting software re-import without allowHardwareAuthDowngrade=true MUST fail closed
        val downgradeAttempt = vault.createOrImportVault(
            rawMnemonic = mnemonicA,
            passphrase = null,
            walletName = "HW Vault",
            backupVerified = true,
            requireHardwareUserAuth = false
        )
        assertTrue("Silent hardware-auth downgrade MUST be rejected", downgradeAttempt.isFailure)
        assertTrue(downgradeAttempt.exceptionOrNull() is SecurityException)
        assertTrue("Existing account must remain hardwareAuthBound=true", vault.loadProfile()!!.hardwareAuthBound)

        // Explicit opt-in downgrade succeeds when caller intentionally requests it
        val explicitDowngrade = vault.createOrImportVault(
            rawMnemonic = mnemonicA,
            passphrase = null,
            walletName = "HW Vault",
            backupVerified = true,
            requireHardwareUserAuth = false,
            allowHardwareAuthDowngrade = true
        )
        assertTrue(explicitDowngrade.isSuccess)
        assertFalse(explicitDowngrade.getOrThrow().hardwareAuthBound)
    }

    // =========================================================================
    // P1-5 & P1-6: BRIDGE HTTP 4xx REJECT, IO PENDING SPENT, PER-DIRECTION LIVE
    // =========================================================================

    @Test
    fun p1_5_and_p1_6_bridgeErrorHandlingAndPerDirectionLiveFlags() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val bridgeStore = BridgeTransferPersistenceStore(
            app,
            prefsName = "test_v2110_bridge_store",
            testSecretKey = TestVaultKeyProviders.generateTestAes256Key()
        )
        bridgeStore.clearAll()

        // AMBIGUOUS maps to FAILED (never CONFIRMING)
        assertEquals(BridgeSettlementStage.FAILED, BridgeSettlementStage.fromRawApiState("SubmitStatusAmbiguous"))
        assertEquals(BridgeSettlementStage.FAILED, BridgeSettlementStage.fromRawApiState("SubmitRejected"))

        // Partial-direction /api/v1/fees only unlocks the live direction
        val partialJson = """
            {
              "fees": {
                "ML": {
                  "decimals": 11,
                  "min_amount": "100.0",
                  "to_eth": { "fixed": "25.0", "percentage": "0.1" },
                  "mintlayer_deposit_address": "$bridgeVaultAddr"
                }
              }
            }
        """.trimIndent()
        val parsedPartial = MintlayerBridgeApiClient().parseFeesJson(partialJson).single()
        assertTrue(parsedPartial.isLiveForDirection(BridgeDirection.MINTLAYER_TO_EVM))
        assertFalse("Missing to_ml object MUST NOT mark EVM -> ML as live", parsedPartial.isLiveForDirection(BridgeDirection.EVM_TO_MINTLAYER))

        // Invalid evmDepositAddress fails closed on EVM -> ML prepare
        val badEvmDepositAsset = parsedPartial.copy(
            isLiveToMlFromBridgeApi = true,
            evmDepositAddress = "not-an-evm-address"
        )
        val badDepositRes = MintlayerBridgeOrchestrator(MintlayerBridgeApiClient(), buildBoundaryCryptoEngine(), null)
            .prepareBridgeTransfer(
                direction = BridgeDirection.EVM_TO_MINTLAYER,
                asset = badEvmDepositAsset,
                amountDecimal = 200.0,
                receiverAddress = receiveAddr0,
                snapshot = buildMlSnapshot(BigInteger("100000000000000"))
            )
        assertTrue("Invalid EVM deposit address must fail closed", badDepositRes.isFailure)

        // Vault setup for ML -> EVM execute tests
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = buildBoundaryCryptoEngine(),
            keyStoreAlias = "test_v2110_bridge_vault",
            prefsName = "test_v2110_bridge_vault_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(mnemonicA, null, "Bridge Vault", backupVerified = true).getOrThrow()
        val snap = buildMlSnapshot(BigInteger("500000000000000"))

        // Case A: HTTP 400 -> SubmitRejected, ML UTXOs NOT marked spent
        val http400Client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(400)
                    .message("Bad Request")
                    .body("""{"error":"invalid intent"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val tracker400 = PendingSpentUtxoTracker()
        val orch400 = MintlayerBridgeOrchestrator(
            bridgeApiClient = MintlayerBridgeApiClient(httpClient = http400Client),
            cryptoEngine = buildBoundaryCryptoEngine(),
            apiV2Client = null,
            pendingSpentTracker = tracker400
        )
        val plan400 = orch400.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = parsedPartial,
            amountDecimal = 200.0,
            receiverAddress = validEip55Addr,
            snapshot = snap,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000"),
            accountId = profile.accountId
        ).getOrThrow()
        val res400 = orch400.executeBridgeTransfer(vault, plan400, persistenceStore = bridgeStore)
        assertTrue(res400.isFailure)
        assertEquals(1, tracker400.filterUnspentMl(profile.accountId, snap.spendableUtxos).size)
        assertTrue(bridgeStore.listAll().any { it.rawApiState == "SubmitRejected" && it.stage == BridgeSettlementStage.FAILED })

        // Case B: IOException -> SubmitStatusAmbiguous (FAILED) AND ML UTXOs ARE marked pending spent!
        bridgeStore.clearAll()
        val ioErrClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw IOException("socket reset after submit") })
            .build()
        val trackerIo = PendingSpentUtxoTracker()
        val orchIo = MintlayerBridgeOrchestrator(
            bridgeApiClient = MintlayerBridgeApiClient(httpClient = ioErrClient),
            cryptoEngine = buildBoundaryCryptoEngine(),
            apiV2Client = null,
            pendingSpentTracker = trackerIo
        )
        val planIo = orchIo.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = parsedPartial,
            amountDecimal = 200.0,
            receiverAddress = validEip55Addr,
            snapshot = snap,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000"),
            accountId = profile.accountId
        ).getOrThrow()
        val resIo = orchIo.executeBridgeTransfer(vault, planIo, persistenceStore = bridgeStore)
        assertTrue(resIo.isFailure)
        assertTrue(
            "Bridge IOException MUST mark ML inputs pending-spent to prevent double-spend",
            trackerIo.filterUnspentMl(profile.accountId, snap.spendableUtxos).isEmpty()
        )
        assertTrue(
            bridgeStore.listAll().any { it.rawApiState == "SubmitStatusAmbiguous" && it.stage == BridgeSettlementStage.FAILED }
        )
    }

    // =========================================================================
    // P1-12: PRICE_TARGET ALERT PASSES MAINNET & NOTIFICATION FILTERS
    // =========================================================================

    @Test
    fun p1_12_priceTargetAlertPassesMainnetAndNotificationFilters() {
        val priceAlert = SurveillanceAlert(
            id = "price_alert_high_1",
            timestamp = 1_735_000_000_000L,
            title = "ML Price Target Reached (Above)",
            message = "ML hit $0.0800 (target >= $0.0750)",
            walletAddress = "ML/USD Spot",
            walletLabel = WalletLabelType.RETAIL,
            transactionType = AlertTransactionType.PRICE_TARGET,
            amountMl = 0.0,
            totalUsd = 0.08,
            isWithdrawal = false,
            isSavedWallet = false,
            isSearchedWallet = false,
            network = NetworkType.MAINNET
        )
        assertTrue("PRICE_TARGET alert must be treated as valid Mainnet alert", MintlayerNetwork.isMainnetAlert(priceAlert))

        val strictPrefsEnabled = NotificationPreferences(
            phoneNotificationsEnabled = true,
            trackedWalletsOnly = true,
            minAmountMlThreshold = 100_000.0,
            enabledTransactionTypes = emptySet(),
            priceAlertEnabled = true
        )
        assertTrue(
            "PRICE_TARGET alert must bypass watchlist/volume filters when priceAlertEnabled=true",
            MintlayerNotificationHelper.shouldSendPhoneNotification(priceAlert, strictPrefsEnabled)
        )

        val strictPrefsDisabled = strictPrefsEnabled.copy(priceAlertEnabled = false)
        assertFalse(
            "PRICE_TARGET alert must not fire when priceAlertEnabled=false",
            MintlayerNotificationHelper.shouldSendPhoneNotification(priceAlert, strictPrefsDisabled)
        )
    }

    // =========================================================================
    // P2-1: CAMERA CAPTURE TTL BOUND & RESUME CLEANUP
    // =========================================================================

    @Test
    fun p2_1_cameraCaptureGuardEnforces120sMonotonicTtlAndResumeCleanup() {
        MainActivity.setAwaitingCameraCapture(false)
        MainActivity.setAwaitingCameraCapture(true, nowElapsedMs = 10_000L)
        assertTrue(MainActivity.isAwaitingCameraCapture(nowElapsedMs = 10_000L + 119_000L))
        assertFalse(
            "Camera capture grace must auto-expire after 120s TTL",
            MainActivity.isAwaitingCameraCapture(nowElapsedMs = 10_000L + 120_001L)
        )

        MainActivity.setAwaitingCameraCapture(true, nowElapsedMs = 50_000L)
        assertTrue(MainActivity.consumeStaleCameraCaptureOnResume())
        assertFalse(MainActivity.isAwaitingCameraCapture(nowElapsedMs = 50_001L))
        assertFalse(MainActivity.consumeStaleCameraCaptureOnResume())
    }

    // =========================================================================
    // P2-3 & P2-4: TX CACHE STRUCTURED METADATA + MERGE EQUAL-STATUS SUPERSEDE
    // =========================================================================

    @Test
    fun p2_3_and_p2_4_txHistoryCachePreservesRichMetadataAndMergeSupersedesEqualStatus() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val richRecord = TransactionDetailRecord(
            txId = "cc".repeat(32),
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            blockHeight = null,
            blockId = null,
            timestampMs = 1_735_000_000_000L,
            actionType = WalletTxActionType.SENT,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = "bc1qrecipient",
            assetSymbol = "BTC",
            btcNetSats = -50_000L,
            btcFeeSats = 1_200L,
            tokenDeltas = listOf(WalletTxTokenDelta(tokenA, "GOLD", 8, BigInteger("-100000000"))),
            inputs = listOf(
                DecodedTxInputItem(
                    index = 0,
                    inputType = "BTC UTXO",
                    sourceOutpoint = "1111111111:0",
                    address = "bc1qown",
                    isOwnDerivedAddress = true,
                    derivedPathLabel = "m/84'/0'/0'/0/0",
                    coinAtoms = BigInteger.valueOf(51_200L),
                    coinSymbol = "BTC",
                    coinDecimals = 8,
                    sourceTxId = "11".repeat(32),
                    sourceVout = 0,
                    sequence = BitcoinCryptoEngine.RBF_SEQUENCE
                )
            ),
            outputs = listOf(
                DecodedTxOutputItem(
                    index = 0,
                    outputType = "External BTC",
                    address = "bc1qrecipient",
                    isOwnDerivedAddress = false,
                    coinAtoms = BigInteger.valueOf(50_000L),
                    coinSymbol = "BTC",
                    coinDecimals = 8
                )
            ),
            stakingMeta = DecodedStakingTxMeta("mpool1x", "mdelg1x", "Delegate", "7200 blocks"),
            dexMeta = DecodedDexTxMeta(orderId1, "FillOrder", "10 ML", "1 GOLD"),
            btcRbfMeta = BtcRbfMetadata(true, 141L, 8.5, true, true)
        )

        NonCustodialSnapshotCacheStore.saveTxHistory(app, "acct_v2110_cache", listOf(richRecord))
        val reloaded = NonCustodialSnapshotCacheStore.loadTxHistory(app, "acct_v2110_cache").single()
        assertEquals(1, reloaded.inputs.size)
        assertEquals("11".repeat(32), reloaded.inputs.single().sourceTxId)
        assertEquals(1, reloaded.outputs.size)
        assertEquals(1, reloaded.tokenDeltas.size)
        assertEquals("mpool1x", reloaded.stakingMeta?.poolId)
        assertEquals(orderId1, reloaded.dexMeta?.orderId)
        assertEquals(true, reloaded.btcRbfMeta?.canRbfBump)

        // P2-4: Primary sparse MEMPOOL update supersedes secondary fields while preserving rich inputs/rbf metadata
        val sparsePrimary = richRecord.copy(
            memoOrNote = "Updated live mempool note",
            btcFeeSats = 2_400L,
            inputs = emptyList(),
            outputs = emptyList(),
            btcRbfMeta = null
        )
        val merged = WalletTransactionHistoryEngine.mergeAndSortRecords(
            primary = listOf(sparsePrimary),
            secondary = listOf(richRecord)
        ).single()
        assertEquals("Updated live mempool note", merged.memoOrNote)
        assertEquals(2_400L, merged.btcFeeSats)
        assertEquals(1, merged.inputs.size)
        assertEquals(true, merged.btcRbfMeta?.canRbfBump)
    }

    // =========================================================================
    // P2-6: SIGNED NET BTC DELTA IN BACKGROUND WORKER & EVALUATOR
    // =========================================================================

    @Test
    fun p2_6_btcBackgroundAlertComputesSignedNegativeNetDeltaForOutgoingSpend() {
        val ownAddr = "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu"
        val json = """
            [
              {
                "txid": "btc_out_sweep_1",
                "status": { "confirmed": true },
                "vin": [
                  { "prevout": { "scriptpubkey_address": "$ownAddr", "value": 2000000 } }
                ],
                "vout": [
                  { "scriptpubkey_address": "$ownAddr", "value": 500000 },
                  { "scriptpubkey_address": "bc1qexternaldest00000000000000000000000000", "value": 1495000 }
                ]
              }
            ]
        """.trimIndent()
        val parsed = OnChainBackgroundAlertWorker.parseBitcoinAddressTxsJson(ownAddr, json)
        assertEquals(1, parsed.size)
        assertEquals(-0.015, parsed.single().amountBtc, 1e-8)

        val rules = listOf(
            OnChainAlertRule(id = "r_btc", title = "BTC", category = OnChainAlertCategory.WALLET_TX, enabled = true)
        )
        val baseline = BackgroundAlertCheckpoints(initializedBaseline = true, lastTipHeight = 890_000L)
        val eval = OnChainAlertEvaluator.evaluate(
            rules = rules,
            previous = baseline,
            snapshot = BgChainSnapshot(currentTipHeight = 890_001L, bitcoinTxs = parsed),
            nowMs = 1_735_000_000_000L
        )
        assertEquals(1, eval.triggeredAlerts.size)
        assertTrue(
            "Expected signed outgoing BTC summary, got: ${eval.triggeredAlerts.single().summary}",
            eval.triggeredAlerts.single().summary.contains("-0.015000 BTC sent")
        )
    }

    // =========================================================================
    // P2-11: WIDGET STORE SANITIZES NaN / INFINITY SAFELY
    // =========================================================================

    @Test
    fun p2_11_widgetStoreSanitizesNaNAndInfinitySafely() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val corrupt = MintlayerWidgetSnapshot(
            mlPriceUsd = Double.NaN,
            mlChange24hPct = Double.NEGATIVE_INFINITY,
            btcPriceUsd = Double.POSITIVE_INFINITY,
            syncProgressPct = Double.NaN,
            walletLiquidMl = Double.POSITIVE_INFINITY,
            pcSafetyRamUsedPct = Double.NaN
        )
        MintlayerAioWidgetStore.save(app, corrupt)
        val loaded = MintlayerAioWidgetStore.load(app)
        assertEquals(0.0, loaded.mlPriceUsd, 0.0)
        assertEquals(0.0, loaded.mlChange24hPct, 0.0)
        assertEquals(0.0, loaded.btcPriceUsd, 0.0)
        assertEquals(0.0, loaded.syncProgressPct, 0.0)
        assertEquals(0.0, loaded.walletLiquidMl, 0.0)
        assertEquals(0.0, loaded.pcSafetyRamUsedPct, 0.0)
    }

    // =========================================================================
    // P2-14 & P2-17: ALERTS SHOW DYNAMIC_LISTING & DEX FILLS DROP $0.04 FALLBACK
    // =========================================================================

    @Test
    fun p2_14_and_p2_17_alertsShowDynamicListingAndDexFillsDropFourCentFallback() {
        val listingAlert = SurveillanceAlert(
            id = "dyn_1",
            timestamp = 1_735_000_000_000L,
            title = "New Venue",
            message = "Discovered",
            walletAddress = receiveAddr0,
            walletLabel = WalletLabelType.RETAIL,
            transactionType = AlertTransactionType.NEW_EXCHANGE_LISTING,
            amountMl = 0.0,
            totalUsd = 0.0,
            isWithdrawal = false,
            exchange = ExchangeType.DYNAMIC_LISTING
        )
        assertTrue("DYNAMIC_LISTING alerts must remain visible", isNativeOnChainAlertVisible(listingAlert))
        assertFalse(
            "Deprecated CEX SENDING_TO_EXCHANGE alerts remain filtered",
            isNativeOnChainAlertVisible(listingAlert.copy(transactionType = AlertTransactionType.SENDING_TO_EXCHANGE))
        )

        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = MintlayerRepository(db.trackedWalletDao(), scope, autoStartSimulation = false)
            // 1) ML-involved FillOrder when spotPriceUsd = 0.0 -> must NOT fabricate $0.04!
            val mlSwapJson = """
                [
                  {
                    "id": "tx_ml_fill_1",
                    "timestamp": 1735000000,
                    "fee": { "decimal": "0.5" },
                    "inputs": [
                      { "input": { "input_type": "AccountCommand", "command": "FillOrder", "order_id": "$orderId1" } },
                      { "utxo": { "destination": "$receiveAddr0", "value": { "type": "Coin", "amount": { "decimal": "500.5" } } } }
                    ],
                    "outputs": [
                      { "type": "Transfer", "destination": "$receiveAddr0", "value": { "type": "TokenV1", "token_id": "$tokenA", "amount": { "decimal": "10.0" } } }
                    ]
                  }
                ]
            """.trimIndent()
            val (_, mlFills) = repo.extractExecutedMainnetSwapFills(mlSwapJson, spotPriceUsd = 0.0)
            assertEquals(1, mlFills.size)
            assertEquals("Must not fall back to stale $0.04 price when spot is unknown", 0.0, mlFills.single().price, 0.0)
            assertEquals("Tx fee (0.5 ML) must be subtracted from swapped ML amount", 500.0, mlFills.single().amount, 0.01)

            // 2) Pure Token-for-Token FillOrder paying only 0.5 ML gas fee -> must NOT emit bogus 0.5 ML swap fill!
            val tokenTokenJson = """
                [
                  {
                    "id": "tx_tok_tok_fill_1",
                    "timestamp": 1735000010,
                    "fee": { "decimal": "0.5" },
                    "inputs": [
                      { "input": { "input_type": "AccountCommand", "command": "FillOrder", "order_id": "$orderId1" } },
                      { "utxo": { "destination": "$receiveAddr0", "value": { "type": "Coin", "amount": { "decimal": "10.0" } } } },
                      { "utxo": { "destination": "$receiveAddr0", "value": { "type": "TokenV1", "token_id": "$tokenA", "amount": { "decimal": "10.0" } } } }
                    ],
                    "outputs": [
                      { "type": "Transfer", "destination": "$receiveAddr0", "value": { "type": "Coin", "amount": { "decimal": "9.5" } } },
                      { "type": "Transfer", "destination": "$receiveAddr0", "value": { "type": "TokenV1", "token_id": "$tokenB", "amount": { "decimal": "20.0" } } }
                    ]
                  }
                ]
            """.trimIndent()
            val (_, tokTokFills) = repo.extractExecutedMainnetSwapFills(tokenTokenJson, spotPriceUsd = 0.05)
            assertTrue("Token-for-Token FillOrder paying only ML gas fee must not emit bogus ML swap fill", tokTokFills.isEmpty())
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
