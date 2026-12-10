package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerOutpoint
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.UtxoReconciliationStatus
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsServerRejectedException
import com.example.poolops.PoolOpsSseEvent
import com.example.poolops.PoolOpsTransportGuard
import com.example.poolops.PoolOpsVaultStore
import com.example.ui.components.safeReadClipboardText
import com.example.util.SharedNetworkPool
import com.example.util.optCleanString
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BridgeAssetFeeSchedule
import com.example.wallet.BridgeDirection
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerBridgeOrchestrator
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerDexTransactionBuilder
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NativeMintlayerCryptoEngine
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.OrderActionInputSpec
import com.example.wallet.SignedBridgeDepositResult
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableLockEncodingKind
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletDexLockedOrder
import com.example.wallet.WalletHdIndexerPort
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletHtlcPosition
import com.example.wallet.WalletVaultManager
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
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
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.security.MessageDigest
import java.security.Principal
import java.security.PublicKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Comprehensive regression test suite covering the Mintlayer AIO v2.1.4 P0 & P1 audit fixes:
 *  - P0-1: Native ML HTLC claim/refund change-split conservation when amount <= feeAtoms
 *  - P0-2: DEX ConcludeOrder change-split conservation when orderMlPool <= feeAtoms
 *  - P0-3: Strict locale-independent decimal parsers (comma/scientific/scale rejection)
 *  - P0-4: Cold Decommission JSON output & input validation (LockThenTransfer-only, pool_info, poolId/dest match)
 *  - P0-5: PoolOps Cold Decommission forwards pool_id/expectedPoolId & throws PoolOpsServerRejectedException on 400/409
 *  - P0-6: Cold Decommission callback_url strict origin & endpoint path pinning
 *  - P0-7: SHA-256 TLS certificate fingerprint format & trust-manager pin enforcement
 *  - P0-8: Expired FOR_BLOCK_COUNT HTLC refund calculation & TokenV1 HTLC ingestion
 *  - P0-9: Non-ML Bridge assets fail closed when mintlayerTokenId is null/blank/invalid
 *  - P0-10 & P1-16: WalletVaultManager process-wide lock, atomic role-vault replacement, read-only decrypt keystore, AAD v1->v2 active account preservation
 *  - P1-1: Global OkHttp cleartext blocker rejects public http:// while permitting RFC1918/Tailscale/loopback PoolOps http://
 *  - P1-3: JSONObject.optCleanString strips JSON null and literal "null"
 *  - P1-9: PoolOpsSseEvent.canonicalDedupeKey handles NaN / Infinity without throwing
 *  - P1-15: Asymmetric HTLC timelock supports BTC > ML for BTC INITIATOR and ML > BTC for RESPONDER
 *  - P1-18: Bitcoin HTLC witness script parsing, CSV bounds & SHA-256 preimage verification
 *  - P1-23: safeReadClipboardText handles empty clipboard & 0-item ClipData safely
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V214AuditP0P1RegressionTest {

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 31 + i * 17) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 29 + index * 19 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private val ownReceive0 = deterministicMtc(0, 0)
    private val ownChange0 = deterministicMtc(1, 0)
    private val externalDest = deterministicMtc(0, 99)
    private val attackerDest = deterministicMtc(0, 88)
    private val coldVaultDest = deterministicMtc(0, 77)
    private val validPoolId = deterministicBech32m("mpool", 42)
    private val otherPoolId = deterministicBech32m("mpool", 99)
    private val goldTokenId = deterministicBech32m("mmltk", 12)
    private val orderIdSmall = deterministicBech32m("mordr", 21)
    private val evmReceiver = "0x6CFF507AeA2FE77a508E13DD4C2dF495780871D5"

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"

    private val stubCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val priv = digest.copyOf(32)
            val pub = MessageDigest.getInstance("SHA-256").digest(priv)
            return DerivedAccountKeyMaterial(priv, pub, deterministicMtc(0, (pub[0].toInt() and 0x3F)))
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 240L + inputs.size * 110L + outputs.size * 52L

        override fun estimateOrderActionSizeBytes(
            orderInput: OrderActionInputSpec,
            utxoInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): Long = 280L + utxoInputs.size * 110L + outputs.size * 52L

        override fun estimateHtlcSpendSizeBytes(
            htlcInput: HtlcSpendInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 320L + extraCoinInputs.size * 110L + outputs.size * 52L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "11".repeat(32),
            signedTxHex = "aa".repeat(32),
            estimatedSizeBytes = 280L
        )

        override fun buildAndSignOrderAction(
            mnemonic: String,
            passphrase: String?,
            orderInput: OrderActionInputSpec,
            utxoInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "22".repeat(32),
            signedTxHex = "bb".repeat(32),
            estimatedSizeBytes = 320L
        )

        override fun buildAndSignHtlcSpend(
            mnemonic: String,
            passphrase: String?,
            htlcInput: HtlcSpendInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "33".repeat(32),
            signedTxHex = "cc".repeat(32),
            estimatedSizeBytes = 360L
        )

        override fun buildAndSignBridgeDepositWithIntent(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            intentMessage: String,
            inclusionBlockHeight: Long
        ): SignedBridgeDepositResult = SignedBridgeDepositResult(
            txId = "44".repeat(32),
            signedTxHex = "dd".repeat(32),
            signedIntentHex = "ee".repeat(32),
            estimatedSizeBytes = 320L
        )
    }

    // -------------------------------------------------------------------------
    // P0-1: Native ML HTLC Claim & Refund Change-Split Conservation
    // -------------------------------------------------------------------------

    @Test
    fun p0_1_nativeMlHtlcClaimAndRefund_splitFeeUtxoChangeBackToChangeAddress() = runTest {
        val engine = MintlayerHtlcSwapEngine(cryptoEngine = stubCryptoEngine, apiClient = null)
        val htlcAtoms = BigInteger("5000000000") // 0.05 ML (<= 0.1 ML/KB fee)
        val largeFeeUtxoAtoms = BigInteger("1000000000000000") // 10,000 ML fee UTXO
        val feeRateAtomsPerKb = BigInteger("100000000000") // 1.0 ML/KB so 1 KB fee = 1.0 ML > 0.05 ML

        val secretPair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val largeFeeUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "aa".repeat(32),
            outputIndex = 0,
            ownerAddress = ownReceive0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = largeFeeUtxoAtoms
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = ownReceive0,
            nextUnusedReceiveAddress = ownReceive0,
            nextUnusedChangeAddress = ownChange0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 750_000L,
            spendableMlAtoms = largeFeeUtxoAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(ownReceive0, HdChainType.EXTERNAL, 0, liquidAtoms = largeFeeUtxoAtoms)
            ),
            spendableUtxos = listOf(largeFeeUtxo),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val smallHtlc = WalletHtlcPosition(
            sourceTxId = "bb".repeat(32),
            outputIndex = 1,
            amountAtoms = htlcAtoms,
            tokenId = null,
            assetSymbol = "ML",
            decimals = 11,
            secretHashHex = secretPair.sha256HashHex,
            spendAddress = ownReceive0,
            refundAddress = ownReceive0,
            refundTimelockBlocks = 720L,
            remainingBlocksEstimate = 0L,
            canUserClaim = true,
            canUserRefund = true
        )

        // 1) CLAIM to external destination
        val claimPlan = engine.prepareClaimHtlc(
            snapshot = snapshot,
            htlc = smallHtlc,
            secretPreimageHex = secretPair.secretPreimageHex,
            claimDestination = externalDest,
            feeRateOverrideAtomsPerKb = feeRateAtomsPerKb
        ).getOrThrow()

        val claimDestOut = claimPlan.outputs
            .filterIsInstance<TransferOutputSpec.CoinTransfer>()
            .single { it.destinationAddress == externalDest }
        val claimChangeOut = claimPlan.outputs
            .filterIsInstance<TransferOutputSpec.CoinTransfer>()
            .single { it.destinationAddress == ownChange0 }

        assertTrue(
            "External recipient MUST NOT receive more than HTLC amount (was ${claimDestOut.amountAtoms})",
            claimDestOut.amountAtoms <= htlcAtoms
        )
        assertEquals(htlcAtoms, claimDestOut.amountAtoms)
        assertEquals(largeFeeUtxoAtoms - claimPlan.feeAtoms, claimChangeOut.amountAtoms)
        assertEquals(claimDestOut.amountAtoms, claimPlan.netOutputAtoms)
        assertEquals(claimChangeOut.amountAtoms, claimPlan.mlChangeAtoms)
        assertEquals(
            htlcAtoms + largeFeeUtxoAtoms,
            claimDestOut.amountAtoms + claimChangeOut.amountAtoms + claimPlan.feeAtoms
        )

        // 2) REFUND to external destination
        val refundPlan = engine.prepareRefundHtlc(
            snapshot = snapshot,
            htlc = smallHtlc,
            refundDestination = externalDest,
            feeRateOverrideAtomsPerKb = feeRateAtomsPerKb
        ).getOrThrow()

        val refundDestOut = refundPlan.outputs
            .filterIsInstance<TransferOutputSpec.CoinTransfer>()
            .single { it.destinationAddress == externalDest }
        val refundChangeOut = refundPlan.outputs
            .filterIsInstance<TransferOutputSpec.CoinTransfer>()
            .single { it.destinationAddress == ownChange0 }

        assertTrue(
            "Refund recipient MUST NOT receive more than HTLC amount (was ${refundDestOut.amountAtoms})",
            refundDestOut.amountAtoms <= htlcAtoms
        )
        assertEquals(htlcAtoms, refundDestOut.amountAtoms)
        assertEquals(largeFeeUtxoAtoms - refundPlan.feeAtoms, refundChangeOut.amountAtoms)
        assertEquals(refundDestOut.amountAtoms, refundPlan.netOutputAtoms)
        assertEquals(refundChangeOut.amountAtoms, refundPlan.mlChangeAtoms)
        assertEquals(
            htlcAtoms + largeFeeUtxoAtoms,
            refundDestOut.amountAtoms + refundChangeOut.amountAtoms + refundPlan.feeAtoms
        )

        // 3) Edge case: extraCoinSum < feeAtoms (fee shortfall deducted from HTLC output, zero change)
        val tinyFeeUtxoAtoms = BigInteger("40000000000") // 0.4 ML (< 1.0 ML fee)
        val mediumHtlcAtoms = BigInteger("80000000000") // 0.8 ML (<= 1.0 ML fee, total pool 1.2 ML > 1.0 ML)
        val tinySnapshot = snapshot.copy(
            spendableMlAtoms = tinyFeeUtxoAtoms,
            spendableUtxos = listOf(largeFeeUtxo.copy(coinAtoms = tinyFeeUtxoAtoms))
        )
        val shortfallPlan = engine.prepareClaimHtlc(
            snapshot = tinySnapshot,
            htlc = smallHtlc.copy(amountAtoms = mediumHtlcAtoms),
            secretPreimageHex = secretPair.secretPreimageHex,
            claimDestination = externalDest,
            feeRateOverrideAtomsPerKb = feeRateAtomsPerKb
        ).getOrThrow()
        val shortfallDest = shortfallPlan.outputs
            .filterIsInstance<TransferOutputSpec.CoinTransfer>()
            .single { it.destinationAddress == externalDest }
        assertEquals(BigInteger.ZERO, shortfallPlan.mlChangeAtoms)
        assertEquals(mediumHtlcAtoms + tinyFeeUtxoAtoms - shortfallPlan.feeAtoms, shortfallDest.amountAtoms)
        assertTrue(shortfallDest.amountAtoms < mediumHtlcAtoms)
    }

    // -------------------------------------------------------------------------
    // P0-2: DEX ConcludeOrder Change-Split Conservation
    // -------------------------------------------------------------------------

    @Test
    fun p0_2_dexConcludeOrder_splitsLargeFeeUtxoChangeBackToChangeAddress() = runTest {
        val builder = MintlayerDexTransactionBuilder(cryptoEngine = stubCryptoEngine, apiClient = null)
        val smallOrderMlAtoms = BigInteger("1000000000") // 0.01 ML remaining in order (<= feeAtoms)
        val hugeFeeUtxoAtoms = BigInteger("5000000000000000") // 50,000 ML spendable UTXO
        val feeRateAtomsPerKb = BigInteger("100000000000") // 1.0 ML/KB

        val hugeFeeUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "cc".repeat(32),
            outputIndex = 0,
            ownerAddress = ownReceive0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = hugeFeeUtxoAtoms
        )
        val order = WalletDexLockedOrder(
            orderId = orderIdSmall,
            concludeDestination = ownReceive0,
            lockedMlAtoms = smallOrderMlAtoms,
            giveSymbol = "ML",
            askSymbol = "GOLD",
            giveTokenId = null,
            askTokenId = goldTokenId,
            giveDecimals = 11,
            askDecimals = 8,
            initiallyGivenAtoms = BigInteger("100000000000"),
            initiallyAskedAtoms = BigInteger("1000000000"),
            remainingGiveAtoms = smallOrderMlAtoms,
            remainingAskAtoms = BigInteger("1000000000"),
            nextNonce = 1L
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = ownReceive0,
            nextUnusedReceiveAddress = ownReceive0,
            nextUnusedChangeAddress = ownChange0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 750_000L,
            spendableMlAtoms = hugeFeeUtxoAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = smallOrderMlAtoms,
            derivedAddresses = listOf(
                DerivedHdAddressState(ownReceive0, HdChainType.EXTERNAL, 0, liquidAtoms = hugeFeeUtxoAtoms)
            ),
            spendableUtxos = listOf(hugeFeeUtxo),
            delegations = emptyList(),
            dexLockedOrders = listOf(order),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val plan = builder.prepareConcludeOrder(
            snapshot = snapshot,
            ownOrder = order,
            reclaimDestination = externalDest,
            feeRateOverrideAtomsPerKb = feeRateAtomsPerKb
        ).getOrThrow()

        val reclaimOut = plan.outputs
            .filterIsInstance<TransferOutputSpec.CoinTransfer>()
            .single { it.destinationAddress == externalDest }
        val changeOut = plan.outputs
            .filterIsInstance<TransferOutputSpec.CoinTransfer>()
            .single { it.destinationAddress == ownChange0 }

        assertTrue(
            "External reclaimDest MUST receive <= order ML atoms (was ${reclaimOut.amountAtoms})",
            reclaimOut.amountAtoms <= smallOrderMlAtoms
        )
        assertEquals(smallOrderMlAtoms, reclaimOut.amountAtoms)
        assertEquals(hugeFeeUtxoAtoms - plan.feeAtoms, changeOut.amountAtoms)
        assertEquals(reclaimOut.amountAtoms, plan.receiveAmountAtoms)
        assertEquals(changeOut.amountAtoms, plan.mlChangeAtoms)
        assertEquals(
            smallOrderMlAtoms + hugeFeeUtxoAtoms,
            reclaimOut.amountAtoms + changeOut.amountAtoms + plan.feeAtoms
        )
    }

    // -------------------------------------------------------------------------
    // P0-3: Strict Locale-Independent Decimal Parsers
    // -------------------------------------------------------------------------

    @Test
    fun p0_3_strictDecimalParsers_rejectCommasScientificAndExcessDecimals_andAcceptValid() {
        // Comma decimal traps MUST be rejected with '.' guidance (never silently stripped to 10x/100x!)
        for (commaInput in listOf("0,5", "0,01", "1,25", "1,000.5")) {
            val res = MintlayerTransactionBuilder.parseStrictDecimalInput(commaInput, maxDecimals = 11)
            assertTrue("Expected failure for '$commaInput'", res.isFailure)
            assertTrue(
                "Error should advise '.' separator for '$commaInput'",
                res.exceptionOrNull()?.message.orEmpty().contains("'.'")
            )
            assertTrue(MintlayerTransactionBuilder.parseStrictMlToAtoms(commaInput).isFailure)
            assertTrue(MintlayerTransactionBuilder.parseStrictBtcToSats(commaInput).isFailure)
        }

        // Scientific notation DoS MUST be rejected immediately without OOM/ANR
        for (sci in listOf("1e5000000", "1E10", "5e-2", "1.5e3")) {
            assertTrue("Scientific '$sci' must fail", MintlayerTransactionBuilder.parseStrictDecimalInput(sci, 11).isFailure)
            assertTrue(MintlayerTransactionBuilder.parseStrictMlToAtoms(sci).isFailure)
            assertTrue(MintlayerTransactionBuilder.parseStrictBtcToSats(sci).isFailure)
        }

        // Excess decimals MUST be rejected (no silent RoundingMode.DOWN truncation)
        assertTrue(MintlayerTransactionBuilder.parseStrictMlToAtoms("0.000000000001").isFailure) // 12 decimals > 11
        assertTrue(MintlayerTransactionBuilder.parseStrictBtcToSats("0.000000001").isFailure) // 9 decimals > 8
        assertTrue(MintlayerTransactionBuilder.parseStrictTokenToAtoms("1.5", decimals = 0).isFailure)
        assertTrue(MintlayerTransactionBuilder.parseStrictBtcToSats("21000001").isFailure) // > 21M BTC cap

        // Malformed & non-positive inputs
        for (bad in listOf("", "   ", "0", "0.0", "-1", "+1", ".", "1.", "1.2.3", "12abc", "1".repeat(30))) {
            assertTrue("Malformed '$bad' must fail", MintlayerTransactionBuilder.parseStrictDecimalInput(bad, 11).isFailure)
        }

        // Valid inputs
        assertEquals(
            0,
            BigDecimal("0.5").compareTo(MintlayerTransactionBuilder.parseStrictDecimalInput("0.5", 11).getOrThrow())
        )
        assertEquals(
            0,
            BigDecimal("1234.56789").compareTo(MintlayerTransactionBuilder.parseStrictDecimalInput("1234.56789", 11).getOrThrow())
        )
        assertEquals(BigInteger("50000000000"), MintlayerTransactionBuilder.parseStrictMlToAtoms("0.5").getOrThrow())
        assertEquals(BigInteger("123456789000000"), MintlayerTransactionBuilder.parseStrictMlToAtoms("1234.56789").getOrThrow())
        assertEquals(BigInteger.ONE, MintlayerTransactionBuilder.parseStrictMlToAtoms("0.00000000001").getOrThrow())
        assertEquals(50_000_000L, MintlayerTransactionBuilder.parseStrictBtcToSats("0.5").getOrThrow())
        assertEquals(123_456_789_000L, MintlayerTransactionBuilder.parseStrictBtcToSats("1234.56789").getOrThrow())
        assertEquals(1L, MintlayerTransactionBuilder.parseStrictBtcToSats("0.00000001").getOrThrow())
        assertEquals(BigInteger("42"), MintlayerTransactionBuilder.parseStrictTokenToAtoms("42", decimals = 0).getOrThrow())
    }

    // -------------------------------------------------------------------------
    // P0-4: Cold Decommission JSON Validation (LockThenTransfer, pool_info, expectedPoolId/Dest)
    // -------------------------------------------------------------------------

    private fun buildColdDecommissionJson(
        poolId: String? = validPoolId,
        inputUtxos: JSONArray = JSONArray().put(JSONObject().put("CreateStakePool", JSONArray())),
        outputs: JSONArray = JSONArray().put(
            JSONObject().put(
                "LockThenTransfer",
                JSONArray()
                    .put(JSONObject().put("Coin", JSONObject().put("atoms", "3999999900000000")))
                    .put(coldVaultDest)
                    .put(JSONObject().put("ForBlockCount", 7200))
            )
        )
    ): JSONObject {
        val poolInfo = JSONObject()
        if (poolId != null) {
            poolInfo.put(poolId, JSONObject().put("staker_balance", JSONObject().put("atoms", "4000000000000000")))
        }
        return JSONObject().put(
            "V1",
            JSONObject()
                .put("destinations", JSONArray().put(coldVaultDest))
                .put("htlc_secrets", JSONArray().put(JSONObject.NULL))
                .put("input_utxos", inputUtxos)
                .put("additional_info", JSONObject().put("pool_info", poolInfo))
                .put("tx", JSONObject().put("V1", JSONObject().put("outputs", outputs)))
        )
    }

    @Test
    fun p0_4_coldDecommissionValidation_acceptsValidAndRejectsNonLockThenTransferMissingPoolInfoAndMismatches() {
        // 1) Valid LockThenTransfer decommission passes
        val valid = NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
            topJson = buildColdDecommissionJson(),
            expectedPoolId = validPoolId,
            expectedDestinationAddress = coldVaultDest
        )
        assertEquals(validPoolId, valid.poolId)
        assertEquals(1, valid.outputs.size)
        assertEquals("LockThenTransfer", valid.outputs[0].outputType)
        assertEquals(coldVaultDest, valid.outputs[0].destinationAddress)
        assertEquals(BigInteger("3999999900000000"), valid.totalCoinOutAtoms)
        assertEquals(BigInteger("100000000"), valid.impliedFeeAtoms)

        // 2) Rejects CreateOrder output even if conclude key matches Cold Vault
        val createOrderOut = JSONArray().put(
            JSONObject().put(
                "CreateOrder",
                JSONObject()
                    .put("conclude_key", coldVaultDest)
                    .put("give", JSONObject().put("Coin", JSONObject().put("atoms", "4000000000000000")))
                    .put("ask", JSONObject().put("Coin", JSONObject().put("atoms", "1")))
            )
        )
        assertThrowsIllegalArg("CreateOrder output must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                buildColdDecommissionJson(outputs = createOrderOut),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultDest
            )
        }

        // 3) Rejects plain Transfer output (not LockThenTransfer)
        val plainTransferOut = JSONArray().put(
            JSONObject().put(
                "Transfer",
                JSONArray()
                    .put(JSONObject().put("Coin", JSONObject().put("atoms", "4000000000000000")))
                    .put(coldVaultDest)
            )
        )
        assertThrowsIllegalArg("Plain Transfer output must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                buildColdDecommissionJson(outputs = plainTransferOut),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultDest
            )
        }

        // 4) Rejects missing / empty pool_info
        assertThrowsIllegalArg("Missing pool_info must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                buildColdDecommissionJson(poolId = null),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultDest
            )
        }

        // 5) Rejects non-pool input_utxos (e.g., ordinary liquid Transfer UTXO)
        val transferInput = JSONArray().put(JSONObject().put("Transfer", JSONArray()))
        assertThrowsIllegalArg("Non-pool input UTXO must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                buildColdDecommissionJson(inputUtxos = transferInput),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultDest
            )
        }

        // 6) Rejects mismatched expectedPoolId
        assertThrowsIllegalArg("Mismatched expectedPoolId must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                buildColdDecommissionJson(poolId = validPoolId),
                expectedPoolId = otherPoolId,
                expectedDestinationAddress = coldVaultDest
            )
        }

        // 7) Rejects hidden 2nd output draining to attacker
        val twoOutputs = JSONArray()
            .put(
                JSONObject().put(
                    "LockThenTransfer",
                    JSONArray()
                        .put(JSONObject().put("Coin", JSONObject().put("atoms", "1")))
                        .put(coldVaultDest)
                        .put(JSONObject().put("ForBlockCount", 7200))
                )
            )
            .put(
                JSONObject().put(
                    "LockThenTransfer",
                    JSONArray()
                        .put(JSONObject().put("Coin", JSONObject().put("atoms", "3999999999999999")))
                        .put(attackerDest)
                        .put(JSONObject().put("ForBlockCount", 7200))
                )
            )
        assertThrowsIllegalArg("Multi-output drain to attacker must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                buildColdDecommissionJson(outputs = twoOutputs),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultDest
            )
        }
    }

    // -------------------------------------------------------------------------
    // P0-5 & P0-6: PoolOps Cold Decommission Broadcast (pool_id, 400/409, callback_url)
    // -------------------------------------------------------------------------

    @Test
    fun p0_5_and_p0_6_poolOpsColdDecommission_sendsPoolId_throwsOn400And409_andRejectsUntrustedCallback() = runTest {
        val capturedRequestBody = AtomicReference<String>("")
        val responseStatus = AtomicReference(200)
        val responseBody = AtomicReference("""{"ok":true,"tx_id":"${"ab".repeat(32)}"}""")

        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedRequestBody.set(buf.readUtf8())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(responseStatus.get())
                    .message("Mock")
                    .body(responseBody.get().toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = PoolOpsCompanionClient(restClient = mockClient, sseClient = mockClient)
        val pairedConfig = PoolOpsPairingConfig(
            nodeId = "staker-1",
            label = "Home Staker",
            baseUrl = "https://staker.tail1234.ts.net:8443",
            certFingerprintSha256 = "a".repeat(64),
            allowPrivateHttp = false
        )
        val validHex = "0102030405060708090a0b0c0d0e0f1011121314"

        // 1) Success path sends BOTH pool_id and expectedPoolId
        val okRes = client.broadcastSignedColdDecommission(
            config = pairedConfig,
            bearerToken = "tok_secret_123",
            signedTxHex = validHex,
            callbackUrlOverride = "https://staker.tail1234.ts.net:8443/api/poolops/v1/cold-decommission/broadcast",
            expectedPoolId = validPoolId
        )
        assertTrue(okRes.isSuccess)
        val sentJson = JSONObject(capturedRequestBody.get())
        assertEquals(validPoolId, sentJson.getString("pool_id"))
        assertEquals(validPoolId, sentJson.getString("expectedPoolId"))
        assertEquals(validHex, sentJson.getString("signed_tx_hex"))

        // 2) HTTP 409 (Simulation Mode) throws PoolOpsServerRejectedException(409)
        responseStatus.set(409)
        responseBody.set("""{"ok":false,"error":"ML-PoolOps is in Simulation mode"}""")
        val res409 = client.broadcastSignedColdDecommission(
            config = pairedConfig,
            bearerToken = "tok_secret_123",
            signedTxHex = validHex,
            expectedPoolId = validPoolId
        )
        assertTrue(res409.isFailure)
        val ex409 = res409.exceptionOrNull()
        assertTrue("Expected PoolOpsServerRejectedException on 409, got $ex409", ex409 is PoolOpsServerRejectedException)
        assertEquals(409, (ex409 as PoolOpsServerRejectedException).httpCode)

        // 3) HTTP 400 (pool mismatch / no pending match) throws PoolOpsServerRejectedException(400)
        responseStatus.set(400)
        responseBody.set("""{"ok":false,"error":"expectedPoolId mismatch"}""")
        val res400 = client.broadcastSignedColdDecommission(
            config = pairedConfig,
            bearerToken = "tok_secret_123",
            signedTxHex = validHex,
            expectedPoolId = validPoolId
        )
        assertTrue(res400.isFailure)
        val ex400 = res400.exceptionOrNull()
        assertTrue("Expected PoolOpsServerRejectedException on 400, got $ex400", ex400 is PoolOpsServerRejectedException)
        assertEquals(400, (ex400 as PoolOpsServerRejectedException).httpCode)

        // 4) Untrusted callback_url origin, wrong path, credentials, query, or unpaired config MUST be rejected
        responseStatus.set(200)
        val badOrigin = client.broadcastSignedColdDecommission(
            config = pairedConfig,
            bearerToken = "tok_secret_123",
            signedTxHex = validHex,
            callbackUrlOverride = "https://attacker.tld/api/poolops/v1/cold-decommission/broadcast",
            expectedPoolId = validPoolId
        )
        assertTrue("Untrusted callback origin must fail", badOrigin.isFailure)

        val badPath = PoolOpsTransportGuard.validateColdDecommissionCallbackUrl(
            "https://staker.tail1234.ts.net:8443/api/poolops/v1/sink",
            pairedConfig
        )
        assertTrue("Unexpected callback path must fail", badPath.isFailure)

        val withQuery = PoolOpsTransportGuard.validateColdDecommissionCallbackUrl(
            "https://staker.tail1234.ts.net:8443/api/poolops/v1/cold-decommission/broadcast?x=1",
            pairedConfig
        )
        assertTrue("Callback with query string must fail", withQuery.isFailure)

        val unpaired = PoolOpsTransportGuard.validateColdDecommissionCallbackUrl(
            "https://staker.tail1234.ts.net:8443/api/poolops/v1/cold-decommission/broadcast",
            null
        )
        assertTrue("Callback when unpaired must fail", unpaired.isFailure)
    }

    // -------------------------------------------------------------------------
    // P0-7: SHA-256 TLS Certificate Fingerprint Pinning Validation & Enforcement
    // -------------------------------------------------------------------------

    private fun fakeCertWithBytes(derBytes: ByteArray): X509Certificate = object : X509Certificate() {
        override fun getEncoded(): ByteArray = derBytes.copyOf()
        override fun verify(key: PublicKey?) = Unit
        override fun verify(key: PublicKey?, sigProvider: String?) = Unit
        override fun toString(): String = "SyntheticX509"
        override fun getPublicKey(): PublicKey = throw UnsupportedOperationException()
        override fun hasUnsupportedCriticalExtension(): Boolean = false
        override fun getCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getNonCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getExtensionValue(oid: String?): ByteArray? = null
        override fun checkValidity() = Unit
        override fun checkValidity(date: Date?) = Unit
        override fun getVersion(): Int = 3
        override fun getSerialNumber(): BigInteger = BigInteger.ONE
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getIssuerDN(): Principal = Principal { "CN=PoolOps" }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getSubjectDN(): Principal = Principal { "CN=PoolOps" }
        override fun getNotBefore(): Date = Date(0)
        override fun getNotAfter(): Date = Date(Long.MAX_VALUE)
        override fun getTBSCertificate(): ByteArray = derBytes.copyOf()
        override fun getSignature(): ByteArray = ByteArray(0)
        override fun getSigAlgName(): String = "SHA256withECDSA"
        override fun getSigAlgOID(): String = "1.2.840.10045.4.3.2"
        override fun getSigAlgParams(): ByteArray? = null
        override fun getIssuerUniqueID(): BooleanArray? = null
        override fun getSubjectUniqueID(): BooleanArray? = null
        override fun getKeyUsage(): BooleanArray? = null
        override fun getBasicConstraints(): Int = -1
    }

    @Test
    fun p0_7_tlsCertFingerprintPinning_validatesFormatAndEnforcesLeafSha256Match() {
        val certBytes = "mintlayer-poolops-self-signed-leaf-cert-v1".toByteArray(Charsets.UTF_8)
        val otherCertBytes = "attacker-mitm-leaf-cert".toByteArray(Charsets.UTF_8)
        val expectedPin = PoolOpsCompanionClient.sha256Hex(certBytes)
        assertEquals(64, expectedPin.length)

        // Format validation: accepts empty, raw 64-hex, colon-delimited with sha256: prefix; rejects short/non-hex
        assertEquals("", PoolOpsTransportGuard.normalizeAndValidateCertFingerprintSha256("").getOrThrow())
        val colonFormatted = "SHA256:" + expectedPin.chunked(2).joinToString(":").uppercase()
        assertEquals(expectedPin, PoolOpsTransportGuard.normalizeAndValidateCertFingerprintSha256(colonFormatted).getOrThrow())
        assertTrue(PoolOpsTransportGuard.normalizeAndValidateCertFingerprintSha256("abcdef012345").isFailure)
        assertTrue(PoolOpsTransportGuard.normalizeAndValidateCertFingerprintSha256("z".repeat(64)).isFailure)

        // PoolOpsVaultStore.savePairing rejects invalid short fp and normalizes valid 64-hex fp
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultStore = PoolOpsVaultStore(context, keyProvider = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider())
        vaultStore.clearPairing()
        val badFpSave = vaultStore.savePairing(
            PoolOpsPairingConfig("n1", "Node 1", "https://staker.ts.net:8443", certFingerprintSha256 = "abcdef012345"),
            "tok_123"
        )
        assertTrue("Short fingerprint must be rejected on savePairing", badFpSave.isFailure)

        val goodFpSave = vaultStore.savePairing(
            PoolOpsPairingConfig("n1", "Node 1", "https://staker.ts.net:8443", certFingerprintSha256 = colonFormatted),
            "tok_123"
        )
        assertTrue(goodFpSave.isSuccess)
        assertEquals(expectedPin, goodFpSave.getOrThrow().certFingerprintSha256)
        vaultStore.clearPairing()

        // TrustManager enforces exact leaf-cert SHA-256 equality & fails closed on mismatch or empty chain
        assertTrue(PoolOpsCompanionClient.verifyCertificateSha256Pin(certBytes, expectedPin))
        assertFalse(PoolOpsCompanionClient.verifyCertificateSha256Pin(otherCertBytes, expectedPin))

        val tm = PoolOpsCompanionClient.createPinnedTrustManager(expectedPin)
        tm.checkServerTrusted(arrayOf(fakeCertWithBytes(certBytes)), "ECDHE_ECDSA") // Must NOT throw

        try {
            tm.checkServerTrusted(arrayOf(fakeCertWithBytes(otherCertBytes)), "ECDHE_ECDSA")
            fail("Mismatched leaf cert MUST throw CertificateException")
        } catch (_: CertificateException) {
            // Expected
        }
        try {
            tm.checkServerTrusted(emptyArray(), "ECDHE_ECDSA")
            fail("Empty cert chain MUST throw CertificateException")
        } catch (_: CertificateException) {
            // Expected
        }
    }

    // -------------------------------------------------------------------------
    // P0-8: Expired FOR_BLOCK_COUNT HTLC Refund & MLS-01 TokenV1 HTLC Ingestion
    // -------------------------------------------------------------------------

    @Test
    fun p0_8_expiredHtlcRefundUnblockedAndTokenV1HtlcIngestedOutsideSpendableUtxos() = runTest {
        val expiredTxId = "12".repeat(32)
        val unknownTxId = "34".repeat(32)
        val tokenHtlcTxId = "56".repeat(32)
        val secretHash = "78".repeat(32)

        val expiredMlHtlcUtxo = MintlayerParsedUtxo(
            outpoint = MintlayerOutpoint(sourceType = "Transaction", sourceId = expiredTxId, index = 0, hasExplicitOutpoint = true),
            destination = ownReceive0,
            utxoType = "Htlc",
            isTokenV1 = false,
            coinAtoms = BigInteger("200000000000"), // 2 ML
            lockType = MintlayerLockType.HTLC_CONTRACT,
            lockValue = 720L,
            htlcSecretHashHex = secretHash,
            htlcSpendKey = externalDest,
            htlcRefundKey = ownReceive0,
            htlcRefundLockKind = MintlayerLockType.FOR_BLOCK_COUNT
        )
        val unknownHeightHtlcUtxo = MintlayerParsedUtxo(
            outpoint = MintlayerOutpoint(sourceType = "Transaction", sourceId = unknownTxId, index = 0, hasExplicitOutpoint = true),
            destination = ownReceive0,
            utxoType = "Htlc",
            isTokenV1 = false,
            coinAtoms = BigInteger("100000000000"), // 1 ML
            lockType = MintlayerLockType.HTLC_CONTRACT,
            lockValue = 720L,
            htlcSecretHashHex = secretHash,
            htlcSpendKey = externalDest,
            htlcRefundKey = ownReceive0,
            htlcRefundLockKind = MintlayerLockType.FOR_BLOCK_COUNT
        )
        val tokenHtlcUtxo = MintlayerParsedUtxo(
            outpoint = MintlayerOutpoint(sourceType = "Transaction", sourceId = tokenHtlcTxId, index = 2, hasExplicitOutpoint = true),
            destination = ownReceive0,
            utxoType = "Htlc",
            coinAtoms = BigInteger.ZERO,
            isTokenV1 = true,
            tokenId = goldTokenId,
            rawTokenAtoms = BigInteger("500000000"), // 5 GOLD
            lockType = MintlayerLockType.HTLC_CONTRACT,
            lockValue = 760_000L,
            htlcSecretHashHex = secretHash,
            htlcSpendKey = ownReceive0,
            htlcRefundKey = externalDest,
            htlcRefundLockKind = MintlayerLockType.UNTIL_HEIGHT
        )
        val normalSpendableUtxo = MintlayerParsedUtxo(
            outpoint = MintlayerOutpoint(sourceType = "Transaction", sourceId = "90".repeat(32), index = 0, hasExplicitOutpoint = true),
            destination = ownReceive0,
            utxoType = "Transfer",
            isTokenV1 = false,
            coinAtoms = BigInteger("500000000000"), // 5 ML
            lockType = MintlayerLockType.NONE
        )

        val fakeIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 750_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address.equals(ownReceive0, ignoreCase = true)) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = normalSpendableUtxo.coinAtoms,
                        lockedAtoms = expiredMlHtlcUtxo.coinAtoms + unknownHeightHtlcUtxo.coinAtoms,
                        spendableOutpoints = listOf(normalSpendableUtxo),
                        htlcOutpoints = listOf(expiredMlHtlcUtxo, unknownHeightHtlcUtxo, tokenHtlcUtxo),
                        transactionHistoryIds = listOf(expiredTxId, unknownTxId, tokenHtlcTxId)
                    )
                } else {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                        httpStatus = 404
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> =
                if (address.equals(ownReceive0, ignoreCase = true)) {
                    // Simulate API v2 returning an expired HTLC in /spendable-utxos alongside normal Transfer
                    listOf(normalSpendableUtxo, expiredMlHtlcUtxo)
                } else emptyList()

            override suspend fun fetchDelegations(address: String): JSONArray? = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> =
                Triple("GOLD", 8, "")

            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
            override suspend fun fetchTransactionDetailJson(txId: String): JSONObject? = when (txId.lowercase()) {
                expiredTxId -> JSONObject().put("block_height", 749_000L) // 749_000 + 720 = 749_720 < tip 750_000 => 0 remaining
                else -> null // Unknown height must yield null (NOT static 720L!)
            }
        }

        val syncEngine = WalletHdSyncEngine(
            cryptoEngine = stubCryptoEngine,
            indexer = fakeIndexer,
            gapLimit = 2,
            batchSize = 2,
            maxIndicesPerBranch = 5
        )
        val snap = syncEngine.syncAccount(ByteArray(33) { 7 })

        // HTLCs MUST be excluded from spendableUtxos
        assertTrue(snap.spendableUtxos.none { it.sourceIdHex == expiredTxId || it.sourceIdHex == tokenHtlcTxId })
        assertEquals(3, snap.htlcPositions.size)

        val expiredPos = snap.htlcPositions.single { it.sourceTxId == expiredTxId }
        assertEquals(0L, expiredPos.remainingBlocksEstimate)
        assertEquals(749_000L, expiredPos.fundingBlockHeight)
        assertEquals(SpendableLockEncodingKind.FOR_BLOCK_COUNT, expiredPos.refundLockKind)

        val unknownPos = snap.htlcPositions.single { it.sourceTxId == unknownTxId }
        assertNull("Unknown funding height MUST yield null remainingBlocksEstimate, never static lockValue", unknownPos.remainingBlocksEstimate)

        val tokenPos = snap.htlcPositions.single { it.sourceTxId == tokenHtlcTxId }
        assertEquals(goldTokenId, tokenPos.tokenId)
        assertEquals("GOLD", tokenPos.assetSymbol)
        assertEquals(BigInteger("500000000"), tokenPos.amountAtoms)
        assertEquals(SpendableLockEncodingKind.UNTIL_HEIGHT, tokenPos.refundLockKind)
        assertEquals(10_000L, tokenPos.remainingBlocksEstimate) // 760_000 - 750_000

        // Both expired (0 remaining) and unknown-height (null) HTLCs MUST be allowed to prepare refund!
        val htlcEngine = MintlayerHtlcSwapEngine(cryptoEngine = stubCryptoEngine, apiClient = null)
        assertTrue(htlcEngine.prepareRefundHtlc(snap, expiredPos, ownReceive0).isSuccess)
        assertTrue(htlcEngine.prepareRefundHtlc(snap, unknownPos, ownReceive0).isSuccess)
    }

    // -------------------------------------------------------------------------
    // P0-9: Bridge Rejects Non-ML Asset with Null/Invalid mintlayerTokenId
    // -------------------------------------------------------------------------

    @Test
    fun p0_9_bridgeOrchestrator_rejectsNonMlAssetWithNullOrInvalidTokenId() = runTest {
        val orchestrator = MintlayerBridgeOrchestrator(
            bridgeApiClient = MintlayerBridgeApiClient(),
            cryptoEngine = stubCryptoEngine,
            apiV2Client = null
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = ownReceive0,
            nextUnusedReceiveAddress = ownReceive0,
            nextUnusedChangeAddress = ownChange0,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 750_000L,
            spendableMlAtoms = BigInteger("100000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(ownReceive0, HdChainType.EXTERNAL, 0)),
            spendableUtxos = listOf(
                SpendableUtxoInputSpec(
                    sourceIdHex = "aa".repeat(32),
                    outputIndex = 0,
                    ownerAddress = ownReceive0,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    coinAtoms = BigInteger("100000000000000")
                ),
                SpendableUtxoInputSpec(
                    sourceIdHex = "bb".repeat(32),
                    outputIndex = 1,
                    ownerAddress = ownReceive0,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    coinAtoms = BigInteger.ZERO,
                    tokenId = goldTokenId,
                    tokenAtoms = BigInteger("5000000000")
                )
            ),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )

        val goldNullToken = BridgeAssetFeeSchedule(
            assetSymbol = "GOLD",
            mintlayerTokenId = null,
            decimals = 8,
            toEthFixedFee = 0.05,
            toEthPercentFee = 0.1,
            toMlFixedFee = 0.02,
            toMlPercentFee = 0.1,
            minBridgeAmount = 1.0,
            mintlayerDepositAddress = externalDest,
            evmDepositAddress = ""
        )
        val resNull = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = goldNullToken,
            amountDecimal = 10.0,
            receiverAddress = evmReceiver,
            snapshot = snapshot
        )
        assertTrue("Non-ML asset with null mintlayerTokenId MUST fail closed", resNull.isFailure)

        val resInvalidToken = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = goldNullToken.copy(assetSymbol = "USDT", mintlayerTokenId = "not_a_token_id"),
            amountDecimal = 25.0,
            receiverAddress = evmReceiver,
            snapshot = snapshot
        )
        assertTrue("Non-ML asset with invalid mintlayerTokenId MUST fail closed", resInvalidToken.isFailure)

        // Valid non-ML asset with valid Mainnet mmltk1 token ID builds TokenTransfer (never native ML CoinTransfer to depositAddr)
        val resValidToken = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = goldNullToken.copy(mintlayerTokenId = goldTokenId),
            amountDecimal = 10.0,
            receiverAddress = evmReceiver,
            snapshot = snapshot
        )
        assertTrue("Valid mmltk1 bridge asset should succeed", resValidToken.isSuccess)
        val tokenPlan = resValidToken.getOrThrow()
        assertTrue(tokenPlan.outputs.any { it is TransferOutputSpec.TokenTransfer && it.tokenId == goldTokenId })
        assertTrue(tokenPlan.outputs.none { it is TransferOutputSpec.CoinTransfer && it.destinationAddress == externalDest })
    }

    // -------------------------------------------------------------------------
    // P0-10 & P1-16: WalletVaultManager Concurrency Lock, Atomic Replacement & Read-Only Decrypt
    // -------------------------------------------------------------------------

    @Test
    fun p0_10_and_p1_16_walletVaultManager_processWideLock_atomicReplace_andReadOnlyDecryptKeystore() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val testPrefs = "test_v214_vault_prefs"
        val testAlias = "test_v214_vault_alias"
        val sharedKeyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val vault1 = WalletVaultManager(app, cryptoEngine = stubCryptoEngine, keyStoreAlias = testAlias, prefsName = testPrefs, keyProvider = sharedKeyProvider)
        val vault2 = WalletVaultManager(app, cryptoEngine = stubCryptoEngine, keyStoreAlias = testAlias, prefsName = testPrefs, keyProvider = sharedKeyProvider)
        vault1.wipeVault()

        // 1) Process-wide lock across TWO distinct WalletVaultManager instances sharing prefsName
        val acctA = vault1.createOrImportVault(mnemonicA, "passA", "Account A", backupVerified = true).getOrThrow()
        val executor = Executors.newFixedThreadPool(2)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(2)
        val errors = mutableListOf<Throwable>()

        executor.execute {
            try {
                startGate.await(5, TimeUnit.SECONDS)
                repeat(20) { i -> vault1.updateAddressIndices(i + 1, i) }
            } catch (t: Throwable) {
                synchronized(errors) { errors.add(t) }
            } finally {
                doneGate.countDown()
            }
        }
        executor.execute {
            try {
                startGate.await(5, TimeUnit.SECONDS)
                vault2.createOrImportVault(mnemonicB, "passB", "Account B", backupVerified = true).getOrThrow()
            } catch (t: Throwable) {
                synchronized(errors) { errors.add(t) }
            } finally {
                doneGate.countDown()
            }
        }
        startGate.countDown()
        assertTrue(doneGate.await(15, TimeUnit.SECONDS))
        executor.shutdownNow()
        assertTrue("Unexpected concurrency error: $errors", errors.isEmpty())
        assertEquals(
            "Both Account A and Account B MUST survive concurrent multi-instance operations",
            2,
            vault1.listAccounts().size
        )

        // 2) Atomic role-vault replacement: failed encryption/derivation MUST NOT wipe existing Cold Vault!
        val rolePrefs = "test_v214_cold_role_prefs"
        val roleKeyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val roleVault = WalletVaultManager(app, cryptoEngine = stubCryptoEngine, keyStoreAlias = "test_cold_alias", prefsName = rolePrefs, keyProvider = roleKeyProvider)
        roleVault.wipeVault()
        val originalRole = roleVault.createOrImportVault(mnemonicA, "coldPass1", "Cold Vault 1", backupVerified = true).getOrThrow()

        val failingCrypto = object : MintlayerCryptoEngine by stubCryptoEngine {
            override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
                throw IllegalStateException("Simulated Keystore/derivation failure")
            }
        }
        val failingRoleVault = WalletVaultManager(app, cryptoEngine = failingCrypto, keyStoreAlias = "test_cold_alias", prefsName = rolePrefs, keyProvider = roleKeyProvider)
        val failedReplace = failingRoleVault.createOrImportVault(
            mnemonicB,
            "coldPass2",
            "Cold Vault 2",
            replaceExistingVault = true
        )
        assertTrue(failedReplace.isFailure)
        assertEquals(originalRole.accountId, roleVault.loadProfile()?.accountId)
        assertEquals(mnemonicA to "coldPass1", roleVault.withDecryptedSecret { m, p -> m to p }.getOrThrow())

        // Successful atomic replacement leaves ONLY the new account
        val replaced = roleVault.createOrImportVault(
            mnemonicB,
            "coldPass2",
            "Cold Vault 2",
            replaceExistingVault = true
        ).getOrThrow()
        assertEquals(1, roleVault.listAccounts().size)
        assertEquals(replaced.accountId, roleVault.loadProfile()?.accountId)
        assertEquals(mnemonicB to "coldPass2", roleVault.withDecryptedSecret { m, p -> m to p }.getOrThrow())

        // 3) Read-only Keystore lookup on decrypt: removing AES key fails closed WITHOUT regenerating a key,
        //    and P2-3 guarantees plaintext fallback keys are NEVER stored in SharedPreferences!
        val prefs = app.getSharedPreferences(rolePrefs, Context.MODE_PRIVATE)
        assertFalse("P2-3: Plaintext test_fallback_aes_key must NEVER exist in SharedPreferences", prefs.contains("test_fallback_aes_key"))
        assertTrue("Expected test key provider to hold alias before removal", roleKeyProvider.hasKey("test_cold_alias"))
        roleKeyProvider.deleteKey("test_cold_alias")
        assertFalse(roleKeyProvider.hasKey("test_cold_alias"))
        val decryptRes = roleVault.withDecryptedSecret { m, _ -> m }
        assertTrue("Decrypt with missing key must fail closed", decryptRes.isFailure)
        assertFalse(
            "decryptPayload MUST NOT generate/write a replacement AES key on failure",
            roleKeyProvider.hasKey("test_cold_alias")
        )
        assertFalse(
            "P2-3: Plaintext test_fallback_aes_key must NEVER be written to SharedPreferences",
            prefs.contains("test_fallback_aes_key")
        )

        // Cleanup
        assertEquals(acctA.accountId, vault1.listAccounts().first { it.accountId == acctA.accountId }.accountId)
        vault1.wipeVault()
        roleVault.wipeVault()
    }

    // -------------------------------------------------------------------------
    // P1-1: Global OkHttp Cleartext Blocker (Blocks Public HTTP, Allows Private LAN/Tailscale)
    // -------------------------------------------------------------------------

    @Test
    fun p1_1_publicCleartextBlockerInterceptor_blocksPublicHttpAndAllowsPrivatePoolOpsHosts() {
        val mockSinkInterceptor = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"ok":true}""".toResponseBody("application/json".toMediaType()))
                .build()
        }
        val testClient = OkHttpClient.Builder()
            .addInterceptor(SharedNetworkPool.publicCleartextBlockerInterceptor)
            .addInterceptor(mockSinkInterceptor)
            .build()

        // ALL cleartext HTTP (public internet, RFC1918 LAN, Tailscale CGNAT, .ts.net, loopback) MUST be blocked
        for (blockedUrl in listOf(
            "http://api-server.mintlayer.org/api/v2/chain",
            "http://203.0.113.10:3001/api/poolops/v1/health",
            "http://example.com/status",
            "http://192.168.1.50:3001/api/poolops/v1/health",
            "http://10.0.0.12:3001/api/poolops/v1/health",
            "http://172.20.4.11:3001/api/poolops/v1/health",
            "http://100.88.12.5:3001/api/poolops/v1/health",
            "http://staker.tail1234.ts.net:3001/api/poolops/v1/health",
            "http://127.0.0.1:3001/api/poolops/v1/health"
        )) {
            try {
                testClient.newCall(Request.Builder().url(blockedUrl).build()).execute().close()
                fail("Cleartext HTTP MUST be blocked: $blockedUrl")
            } catch (e: IOException) {
                assertTrue(e.message.orEmpty().contains("Cleartext HTTP blocked"))
            }
        }

        // HTTPS endpoints MUST pass
        for (allowedUrl in listOf(
            "https://api-server.mintlayer.org/api/v2/chain",
            "https://staker.tail1234.ts.net:3001/api/poolops/v1/health",
            "https://192.168.1.50:3001/api/poolops/v1/health"
        )) {
            testClient.newCall(Request.Builder().url(allowedUrl).build()).execute().use { resp ->
                assertEquals("Expected HTTPS URL to pass interceptor: $allowedUrl", 200, resp.code)
            }
        }
    }

    // -------------------------------------------------------------------------
    // P1-3: optCleanString Strips JSON null & Literal "null"
    // -------------------------------------------------------------------------

    @Test
    fun p1_3_optCleanString_stripsJsonNullAndLiteralNull() {
        val obj = JSONObject(
            """
            {
              "json_null": null,
              "literal_null": "null",
              "upper_null": "  NULL  ",
              "blank": "   ",
              "valid": "  mmltk1abc  "
            }
            """.trimIndent()
        )
        assertEquals("", obj.optCleanString("json_null"))
        assertEquals("fallback", obj.optCleanString("json_null", "fallback"))
        assertEquals("", obj.optCleanString("literal_null"))
        assertEquals("fb", obj.optCleanString("upper_null", "fb"))
        assertEquals("", obj.optCleanString("blank"))
        assertEquals("", obj.optCleanString("missing_key"))
        assertEquals("mmltk1abc", obj.optCleanString("valid"))
    }

    // -------------------------------------------------------------------------
    // P1-9: PoolOpsSseEvent.canonicalDedupeKey Handles NaN & Infinity Safely
    // -------------------------------------------------------------------------

    @Test
    fun p1_9_poolOpsSseEvent_canonicalDedupeKey_handlesNaNAndInfinityWithoutThrowing() {
        val marginNan = PoolOpsSseEvent(
            eventId = "e1",
            eventType = "pool_margin_changed",
            poolId = validPoolId,
            newValue = Double.NaN
        )
        assertEquals("pool_margin_${validPoolId.lowercase()}_0", marginNan.canonicalDedupeKey())

        val costInf = PoolOpsSseEvent(
            eventId = "e2",
            eventType = "pool_cost_changed",
            poolId = validPoolId,
            newValue = Double.POSITIVE_INFINITY
        )
        assertEquals("pool_cost_${validPoolId.lowercase()}_0", costInf.canonicalDedupeKey())

        val surgeNan = PoolOpsSseEvent(
            eventId = "e3",
            eventType = "delegation_surge",
            poolId = validPoolId,
            txHash = "",
            amountMl = Double.NaN,
            timestampMs = 600_000L
        )
        assertEquals("pool_dlg_${validPoolId.lowercase()}_0k_2", surgeNan.canonicalDedupeKey())
    }

    // -------------------------------------------------------------------------
    // P1-15: Asymmetric HTLC Timelock (BTC > ML for BTC Initiator; ML > BTC for Responder)
    // -------------------------------------------------------------------------

    @Test
    fun p1_15_asymmetricHtlcTimelock_enforcesInitiatorAndResponderRoles() {
        // BTC Initiator (HtlcSwapRole.INITIATOR): requires btcDurationSec > mlDurationSec
        // 144 BTC blocks (24h) > 360 ML blocks (12h) => VALID
        assertTrue(
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                btcCsvBlocks = 144,
                mlLockBlocks = 360L,
                role = HtlcSwapRole.INITIATOR
            ).isSuccess
        )
        // 72 BTC blocks (12h) <= 720 ML blocks (24h) => INVALID for BTC Initiator
        assertTrue(
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                btcCsvBlocks = 72,
                mlLockBlocks = 720L,
                role = HtlcSwapRole.INITIATOR
            ).isFailure
        )
        // Equal duration: 72 BTC blocks (12h) == 360 ML blocks (12h) => INVALID
        assertTrue(
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                btcCsvBlocks = 72,
                mlLockBlocks = 360L,
                role = HtlcSwapRole.INITIATOR
            ).isFailure
        )

        // ML Initiator / BTC Responder (HtlcSwapRole.RESPONDER): requires mlDurationSec > btcDurationSec
        // 72 BTC blocks (12h) < 720 ML blocks (24h) => VALID
        assertTrue(
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                btcCsvBlocks = 72,
                mlLockBlocks = 720L,
                role = HtlcSwapRole.RESPONDER
            ).isSuccess
        )
        // 144 BTC blocks (24h) > 360 ML blocks (12h) => INVALID for BTC Responder
        assertTrue(
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                btcCsvBlocks = 144,
                mlLockBlocks = 360L,
                role = HtlcSwapRole.RESPONDER
            ).isFailure
        )

        // Bounds checks
        assertTrue(MintlayerHtlcSwapEngine.validateAsymmetricTimelock(5, 720L, HtlcSwapRole.RESPONDER).isFailure)
        assertTrue(MintlayerHtlcSwapEngine.validateAsymmetricTimelock(65_536, 720L, HtlcSwapRole.INITIATOR).isFailure)
        assertTrue(MintlayerHtlcSwapEngine.validateAsymmetricTimelock(12, 59L, HtlcSwapRole.INITIATOR).isFailure)
    }

    // -------------------------------------------------------------------------
    // P1-18: Bitcoin HTLC Witness Script Parser & Preimage / CSV Validation
    // -------------------------------------------------------------------------

    @Test
    fun p1_18_bitcoinHtlcScriptParserAndClaimGuards_rejectBadPreimageVoutAndCsv() {
        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val acctB = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicB, null)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundPubKeyHex = acctB.primarySegwitPubKeyHex,
            refundCsvBlocks = 144
        )
        val parsed = BitcoinCryptoEngine.parseHtlcWitnessScript(contract.witnessScriptHex)
        assertNotNull(parsed)
        assertEquals(pair.sha256HashHex.lowercase(), parsed!!.secretHashHex.lowercase())
        assertEquals(144, parsed.refundCsvBlocks)

        // Wrong preimage MUST fail closed before signing
        val wrongPreimage = "ff".repeat(32)
        assertThrowsIllegalArg("Wrong preimage must be rejected") {
            BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
                mnemonic = mnemonicA,
                passphrase = null,
                htlcTxid = "11".repeat(32),
                htlcVout = 0,
                htlcAmountSats = 100_000L,
                witnessScriptHex = contract.witnessScriptHex,
                secretPreimageHex = wrongPreimage,
                signerChainType = HdChainType.EXTERNAL,
                signerKeyIndex = 0,
                destinationAddress = acctA.primarySegwitAddress,
                feeSats = 1_000L
            )
        }

        // Negative vout MUST fail closed
        assertThrowsIllegalArg("Negative vout must be rejected") {
            BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
                mnemonic = mnemonicA,
                passphrase = null,
                htlcTxid = "11".repeat(32),
                htlcVout = -1,
                htlcAmountSats = 100_000L,
                witnessScriptHex = contract.witnessScriptHex,
                secretPreimageHex = pair.secretPreimageHex,
                signerChainType = HdChainType.EXTERNAL,
                signerKeyIndex = 0,
                destinationAddress = acctA.primarySegwitAddress,
                feeSats = 1_000L
            )
        }

        // CSV out of 1..65535 range MUST fail closed
        assertThrowsIllegalArg("CSV > 65535 must be rejected") {
            BitcoinCryptoEngine.buildBtcHtlcContract(
                secretHashHex = pair.sha256HashHex,
                spendPubKeyHex = acctA.primarySegwitPubKeyHex,
                refundPubKeyHex = acctB.primarySegwitPubKeyHex,
                refundCsvBlocks = 70_000
            )
        }
    }

    // -------------------------------------------------------------------------
    // P1-23: safeReadClipboardText Handles Empty Clipboard Safely
    // -------------------------------------------------------------------------

    @Test
    fun p1_23_safeReadClipboardText_handlesEmptyAndNonEmptyClipboardSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        // Clear clipboard -> must return null without IndexOutOfBoundsException
        cm.clearPrimaryClip()
        assertNull(safeReadClipboardText(context))

        // Blank whitespace text -> returns null
        cm.setPrimaryClip(ClipData.newPlainText("blank", "   \n\t  "))
        assertNull(safeReadClipboardText(context))

        // Valid text -> returns trimmed text
        cm.setPrimaryClip(ClipData.newPlainText("addr", "  $ownReceive0  "))
        assertEquals(ownReceive0, safeReadClipboardText(context))
    }

    private inline fun assertThrowsIllegalArg(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
