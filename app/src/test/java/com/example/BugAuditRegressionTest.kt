package com.example

import com.example.data.model.MintlayerBech32mCodec
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.UtxoReconciliationStatus
import com.example.util.compactMintlayerTransactionJson
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.DecodedTxInputItem
import com.example.wallet.DecodedTxOutputItem
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerDexTransactionBuilder
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.OrderActionInputSpec
import com.example.wallet.SignedBridgeDepositResult
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletAssetHolding
import com.example.wallet.WalletDexLockedOrder
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BugAuditRegressionTest {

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

    private val receiveAddr0 = deterministicMtc(0, 0)
    private val receiveAddr1 = deterministicMtc(0, 1)
    private val changeAddr0 = deterministicMtc(1, 0)
    private val goldTokenId = deterministicBech32m("mmltk", 12)
    private val orderIdPartial = deterministicBech32m("mordr", 33)
    private val orderIdFull = deterministicBech32m("mordr", 44)

    private val stubCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(32) { 1 }, ByteArray(33) { 2 }, receiveAddr0)

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun predictOrderId(inputs: List<SpendableUtxoInputSpec>): String = orderIdPartial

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
        ): Long = 300L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "11".repeat(32),
            signedTxHex = "00",
            estimatedSizeBytes = 250L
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
            signedTxHex = "00",
            estimatedSizeBytes = 280L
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
            signedTxHex = "00",
            estimatedSizeBytes = 300L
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
            signedTxHex = "00",
            signedIntentHex = "aa",
            estimatedSizeBytes = 320L
        )
    }

    @Test
    fun `ConcludeOrder claims filled ask proceeds alongside remaining give balance`() = runTest {
        val builder = MintlayerDexTransactionBuilder(cryptoEngine = stubCryptoEngine, apiClient = null)
        val feeUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "aa".repeat(32),
            outputIndex = 0,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = BigInteger("10000000000000") // 100 ML for fee if needed
        )
        val partialOrder = WalletDexLockedOrder(
            orderId = orderIdPartial,
            concludeDestination = receiveAddr0,
            lockedMlAtoms = BigInteger("75000000000000"), // 750 ML remaining out of 2,000 ML
            giveSymbol = "ML",
            askSymbol = "GOLD",
            giveTokenId = null,
            askTokenId = goldTokenId,
            giveDecimals = 11,
            askDecimals = 8,
            initiallyGivenAtoms = BigInteger("200000000000000"),
            initiallyAskedAtoms = BigInteger("400000000"), // 4.0 GOLD
            remainingGiveAtoms = BigInteger("75000000000000"),
            remainingAskAtoms = BigInteger("150000000"), // 1.5 GOLD remaining -> 2.5 GOLD filled!
            nextNonce = 3L
        )
        val fullFilledOrder = WalletDexLockedOrder(
            orderId = orderIdFull,
            concludeDestination = receiveAddr0,
            lockedMlAtoms = BigInteger.ZERO,
            giveSymbol = "GOLD",
            askSymbol = "ML",
            giveTokenId = goldTokenId,
            askTokenId = null,
            giveDecimals = 8,
            askDecimals = 11,
            initiallyGivenAtoms = BigInteger("100000000"), // 1.0 GOLD given, 100% filled
            initiallyAskedAtoms = BigInteger("50000000000000"), // 500 ML asked, 100% filled!
            remainingGiveAtoms = BigInteger.ZERO,
            remainingAskAtoms = BigInteger.ZERO,
            nextNonce = 4L
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr1,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = changeAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 460_000L,
            spendableMlAtoms = feeUtxo.coinAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = partialOrder.lockedMlAtoms,
            derivedAddresses = listOf(DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0, liquidAtoms = feeUtxo.coinAtoms)),
            spendableUtxos = listOf(feeUtxo),
            delegations = emptyList(),
            unbondingLocks = emptyList(),
            dexLockedOrders = listOf(partialOrder, fullFilledOrder),
            htlcPositions = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )

        // 1. Partially filled ML -> GOLD order must output BOTH remaining ML (less fee) AND 2.5 GOLD filled proceeds
        val partialPlan = builder.prepareConcludeOrder(
            snapshot = snapshot,
            ownOrder = partialOrder,
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        ).getOrThrow()

        val tokenOut = partialPlan.outputs.filterIsInstance<TransferOutputSpec.TokenTransfer>().single()
        assertEquals(goldTokenId, tokenOut.tokenId)
        assertEquals(BigInteger("250000000"), tokenOut.amountAtoms)
        assertEquals(receiveAddr1, tokenOut.destinationAddress)
        assertEquals(BigInteger("250000000"), partialPlan.filledAskProceedsAtoms)
        assertEquals(BigInteger("75000000000000") - partialPlan.feeAtoms, partialPlan.receiveAmountAtoms)
        assertTrue(partialPlan.outputs.filterIsInstance<TransferOutputSpec.CoinTransfer>().any { it.destinationAddress == receiveAddr1 })

        // 2. 100%-filled GOLD -> ML order must sweep all 500 ML proceeds (less network fee)
        val fullPlan = builder.prepareConcludeOrder(
            snapshot = snapshot,
            ownOrder = fullFilledOrder,
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        ).getOrThrow()

        val coinOut = fullPlan.outputs.filterIsInstance<TransferOutputSpec.CoinTransfer>().single { it.destinationAddress == receiveAddr1 }
        assertEquals(BigInteger("50000000000000") - fullPlan.feeAtoms, coinOut.amountAtoms)
    }

    @Test
    fun `BitcoinCryptoEngine buildBtcHtlcContract uses BIP-62 minimal small integer opcodes for CSV 1 to 16`() {
        val secretHash = "ab".repeat(32)
        // Valid secp256k1 compressed generator points (G and 2*G)
        val pubA = "0279be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
        val pubB = "02c6047f9441ed7d6d3045406e95c07cd85c778e4b8cef3ca7abac09b95c709ee5"

        val spec6 = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = secretHash,
            spendPubKeyHex = pubA,
            refundPubKeyHex = pubB,
            refundCsvBlocks = 6
        )
        // Minimal OP_6 (0x56) followed immediately by OP_CHECKSEQUENCEVERIFY (0xb2), never 0x0106b2
        assertTrue("Expected minimal OP_6 (56b2) in witnessScript: ${spec6.witnessScriptHex}", spec6.witnessScriptHex.contains("56b2"))
        assertFalse("Must not contain non-minimal 0106b2 push", spec6.witnessScriptHex.contains("0106b2"))

        val spec16 = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = secretHash,
            spendPubKeyHex = pubA,
            refundPubKeyHex = pubB,
            refundCsvBlocks = 16
        )
        assertTrue("Expected minimal OP_16 (60b2) in witnessScript: ${spec16.witnessScriptHex}", spec16.witnessScriptHex.contains("60b2"))
    }

    @Test
    fun `compactMintlayerTransactionJson preserves protocol-critical tx fields`() {
        val rawJson = """
            {
              "id": "${"ef".repeat(32)}",
              "block_id": "${"cd".repeat(32)}",
              "block_height": 465123,
              "timestamp": { "timestamp": 1735000000 },
              "fee": { "atoms": "25000000000" },
              "inputs": [
                {
                  "input": { "source_id": "${"12".repeat(32)}", "source_type": "Transaction", "index": 2 },
                  "utxo": { "type": "Transfer", "destination": "$receiveAddr0", "value": { "type": "Coin", "amount": { "atoms": "500000000000" } } }
                },
                {
                  "input": {
                    "input_type": "AccountCommand",
                    "command": "ConcludeOrder",
                    "order_id": "$orderIdPartial",
                    "account": { "delegation_id": "${deterministicBech32m("mdelg", 7)}" }
                  }
                }
              ],
              "outputs": [
                {
                  "type": "CreateOrder",
                  "conclude_destination": "$receiveAddr1",
                  "give_value": { "type": "Coin", "amount": { "atoms": "100000000000" } },
                  "ask": { "type": "TokenV1", "token_id": "$goldTokenId", "amount": { "atoms": "200000000" } }
                },
                {
                  "type": "DataDeposit",
                  "data": "0x6cff507aea2fe77a508e13dd4c2df495780871d5"
                }
              ]
            }
        """.trimIndent()

        val compacted = compactMintlayerTransactionJson(JSONObject(rawJson))
        assertEquals(465123L, compacted.getLong("block_height"))
        assertEquals("cd".repeat(32), compacted.getString("block_id"))

        val inputs = compacted.getJSONArray("inputs")
        assertEquals(2, inputs.length())
        assertEquals(2, inputs.getJSONObject(0).getJSONObject("input").getInt("index"))
        val acctCmd = inputs.getJSONObject(1).getJSONObject("input")
        assertEquals(orderIdPartial, acctCmd.getString("order_id"))
        assertTrue(acctCmd.getJSONObject("account").getString("delegation_id").startsWith("mdelg1"))

        val outputs = compacted.getJSONArray("outputs")
        assertEquals(receiveAddr1, outputs.getJSONObject(0).getString("conclude_destination"))
        assertEquals("0x6cff507aea2fe77a508e13dd4c2df495780871d5", outputs.getJSONObject(1).getString("data"))
    }

    @Test
    fun `UtxoReconciliationReport succeeded is false for transient indexer and malformed status`() {
        val transientReport = AddressUtxoReconciliationReport(
            address = receiveAddr0,
            status = UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
            httpStatus = 200
        )
        val rejectedReport = AddressUtxoReconciliationReport(
            address = "tb1qinvalid",
            status = UtxoReconciliationStatus.REJECTED_NON_MAINNET_OR_MALFORMED,
            httpStatus = 200
        )
        assertFalse(transientReport.succeeded)
        assertFalse(rejectedReport.succeeded)
    }

    @Test
    fun `Decimal atom parsing and formatting preserve 0-decimal NFTs, 18-decimal tokens, and BTC sats`() {
        // 0-decimal NFT must reject fractional input instead of silently truncating to 0
        assertNull(MintlayerTransactionBuilder.parseDecimalToAtoms("0.5", 0))
        assertEquals(BigInteger.ONE, MintlayerTransactionBuilder.parseDecimalToAtoms("1", 0))

        // 18-decimal token formatting must retain exact precision
        val onePointFiveEth = BigInteger("1500000000000000000")
        assertEquals("1.5", WalletAssetHolding.formatAtomsWithDecimals(onePointFiveEth, 18))

        // Decoded BTC inputs/outputs render in 8-decimal BTC, never 11-decimal ML
        val btcIn = DecodedTxInputItem(
            index = 0,
            inputType = "P2WPKH",
            sourceOutpoint = "abcd:0",
            address = "bc1qtest",
            coinAtoms = BigInteger.valueOf(100_000_000L),
            isOwnDerivedAddress = true,
            coinSymbol = "BTC",
            coinDecimals = 8
        )
        val btcOut = DecodedTxOutputItem(
            index = 0,
            outputType = "P2WPKH",
            address = "bc1qdest",
            coinAtoms = BigInteger.valueOf(25_500_000L),
            isOwnDerivedAddress = false,
            coinSymbol = "BTC",
            coinDecimals = 8
        )
        assertEquals("1.00000000 BTC", btcIn.formattedCoinAmount())
        assertEquals("0.25500000 BTC", btcOut.formattedCoinAmount())
    }
}
