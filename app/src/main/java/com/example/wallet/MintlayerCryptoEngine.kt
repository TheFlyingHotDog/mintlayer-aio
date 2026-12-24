package com.example.wallet

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONObject
import org.mintlayer.wallet.bindings.Network
import org.mintlayer.wallet.bindings.OrderAdditionalInfoEntry
import org.mintlayer.wallet.bindings.PoolAdditionalInfoEntry
import org.mintlayer.wallet.bindings.SignatureHashType
import org.mintlayer.wallet.bindings.SimpleCurrencyAmount
import org.mintlayer.wallet.bindings.SourceId
import org.mintlayer.wallet.bindings.TxAdditionalInfo
import org.mintlayer.wallet.bindings.decodePartiallySignedTransactionToJson
import org.mintlayer.wallet.bindings.decodeSignedTransactionToJson
import org.mintlayer.wallet.bindings.encodeCreateOrderOutput
import org.mintlayer.wallet.bindings.encodeDestination
import org.mintlayer.wallet.bindings.encodeInputForConcludeOrder
import org.mintlayer.wallet.bindings.encodeInputForFillOrder
import org.mintlayer.wallet.bindings.encodeInputForUtxo
import org.mintlayer.wallet.bindings.encodeInputForWithdrawFromDelegation
import org.mintlayer.wallet.bindings.encodeLockForBlockCount
import org.mintlayer.wallet.bindings.encodeLockForSeconds
import org.mintlayer.wallet.bindings.encodeLockUntilHeight
import org.mintlayer.wallet.bindings.encodeLockUntilTime
import org.mintlayer.wallet.bindings.encodeOutpointSourceId
import org.mintlayer.wallet.bindings.encodeOutputCreateDelegation
import org.mintlayer.wallet.bindings.encodeOutputDelegateStaking
import org.mintlayer.wallet.bindings.encodeOutputHtlc
import org.mintlayer.wallet.bindings.encodeOutputLockThenTransfer
import org.mintlayer.wallet.bindings.encodeOutputTokenLockThenTransfer
import org.mintlayer.wallet.bindings.encodeOutputTokenTransfer
import org.mintlayer.wallet.bindings.encodeOutputTransfer
import org.mintlayer.wallet.bindings.encodePartiallySignedTransaction
import org.mintlayer.wallet.bindings.encodeSignedTransaction
import org.mintlayer.wallet.bindings.encodeTransaction
import org.mintlayer.wallet.bindings.encodeWitness
import org.mintlayer.wallet.bindings.encodeWitnessHtlcRefundSingleSig
import org.mintlayer.wallet.bindings.encodeWitnessHtlcSpend
import org.mintlayer.wallet.bindings.encodeWitnessNoSignature
import org.mintlayer.wallet.bindings.estimateTransactionSize
import org.mintlayer.wallet.bindings.extendedPublicKeyFromExtendedPrivateKey
import org.mintlayer.wallet.bindings.extractHtlcSecret
import org.mintlayer.wallet.bindings.getDelegationId
import org.mintlayer.wallet.bindings.getOrderId
import org.mintlayer.wallet.bindings.getTransactionId
import org.mintlayer.wallet.bindings.makeChangeAddress
import org.mintlayer.wallet.bindings.makeChangeAddressPublicKey
import org.mintlayer.wallet.bindings.makeDefaultAccountPrivkey
import org.mintlayer.wallet.bindings.makeReceivingAddress
import org.mintlayer.wallet.bindings.makeReceivingAddressPublicKey
import org.mintlayer.wallet.bindings.pubkeyToPubkeyhashAddress
import org.mintlayer.wallet.bindings.signTransactionIntent
import org.mintlayer.wallet.bindings.stakingPoolSpendMaturityBlockCount

enum class HdChainType(val pathBranch: Int, val label: String) {
    EXTERNAL(0, "Receive"),
    CHANGE(1, "Change")
}

data class DerivedAccountKeyMaterial(
    val accountPrivKeyBlob: ByteArray,
    val accountPubKeyBlob: ByteArray,
    val primaryReceiveAddress: String
) {
    fun wipePrivateMaterial() {
        accountPrivKeyBlob.fill(0)
    }

    override fun toString(): String {
        return "DerivedAccountKeyMaterial(accountPrivKeyBlob=<REDACTED>, primaryReceiveAddress=$primaryReceiveAddress)"
    }
}

enum class SpendableLockEncodingKind {
    NONE,
    FOR_BLOCK_COUNT,
    UNTIL_HEIGHT,
    FOR_SECONDS,
    UNTIL_TIME
}

data class SpendableUtxoInputSpec(
    val sourceIdHex: String,
    val outputIndex: Int,
    val isBlockReward: Boolean = false,
    val ownerAddress: String,
    val chainType: HdChainType,
    val keyIndex: Int,
    val coinAtoms: BigInteger = BigInteger.ZERO,
    val tokenId: String? = null,
    val tokenAtoms: BigInteger = BigInteger.ZERO,
    val lockKind: SpendableLockEncodingKind = SpendableLockEncodingKind.NONE,
    val lockValue: Long = 0L,
    val isUntransferredIssueNft: Boolean = false
)

sealed class TransferOutputSpec {
    data class CoinTransfer(
        val destinationAddress: String,
        val amountAtoms: BigInteger
    ) : TransferOutputSpec()

    data class TokenTransfer(
        val destinationAddress: String,
        val tokenId: String,
        val amountAtoms: BigInteger
    ) : TransferOutputSpec()

    data class CreateDelegation(
        val poolId: String,
        val ownerAddress: String
    ) : TransferOutputSpec()

    data class DelegateStaking(
        val delegationId: String,
        val amountAtoms: BigInteger
    ) : TransferOutputSpec()

    data class LockThenTransferCoins(
        val destinationAddress: String,
        val amountAtoms: BigInteger,
        val lockBlockCount: Long
    ) : TransferOutputSpec()

    data class CreateOrder(
        val askAmountAtoms: BigInteger,
        val askTokenId: String?, // null = native ML Coin
        val giveAmountAtoms: BigInteger,
        val giveTokenId: String?, // null = native ML Coin
        val concludeAddress: String
    ) : TransferOutputSpec()

    data class HtlcLock(
        val amountAtoms: BigInteger,
        val tokenId: String?, // null = native ML Coin
        val secretHashHex: String,
        val spendAddress: String,
        val refundAddress: String,
        val refundTimelockBlocks: Long
    ) : TransferOutputSpec()
}

data class DelegationWithdrawInputSpec(
    val delegationId: String,
    val amountAtoms: BigInteger,
    val nonce: Long,
    val ownerAddress: String,
    val chainType: HdChainType,
    val keyIndex: Int
)

data class OrderAdditionalInfoSpec(
    val orderId: String,
    val initiallyAskedAtoms: BigInteger,
    val initiallyAskedTokenId: String?,
    val initiallyGivenAtoms: BigInteger,
    val initiallyGivenTokenId: String?,
    val askBalanceAtoms: BigInteger,
    val giveBalanceAtoms: BigInteger
)

sealed class OrderActionInputSpec {
    data class FillOrder(
        val orderId: String,
        val fillAmountInAskAtoms: BigInteger,
        val destinationAddress: String,
        val nonce: Long,
        val orderInfo: OrderAdditionalInfoSpec
    ) : OrderActionInputSpec()

    data class ConcludeOrder(
        val orderId: String,
        val nonce: Long,
        val concludeAddress: String,
        val chainType: HdChainType,
        val keyIndex: Int,
        val orderInfo: OrderAdditionalInfoSpec
    ) : OrderActionInputSpec()
}

data class HtlcSpendInputSpec(
    val sourceIdHex: String,
    val outputIndex: Int,
    val isBlockReward: Boolean = false,
    val amountAtoms: BigInteger,
    val tokenId: String? = null,
    val secretHashHex: String,
    val spendAddress: String,
    val refundAddress: String,
    val refundTimelockBlocks: Long? = null,
    val refundLockKind: SpendableLockEncodingKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT,
    val signerAddress: String,
    val signerChainType: HdChainType,
    val signerKeyIndex: Int,
    val secretPreimageHex: String? = null, // non-null -> Claim (Spend), null -> Refund after timelock
    val lockValue: Long? = refundTimelockBlocks
) {
    val resolvedLockValue: Long?
        get() = lockValue ?: refundTimelockBlocks

    override fun toString(): String {
        return "HtlcSpendInputSpec(sourceIdHex=${sourceIdHex.take(16)}…, outputIndex=$outputIndex, " +
            "hasPreimage=${secretPreimageHex != null}, secretPreimageHex=<REDACTED>)"
    }
}

data class SignedTransferTransactionResult(
    val txId: String,
    val signedTxHex: String,
    val estimatedSizeBytes: Long,
    val predictedDelegationId: String? = null,
    val predictedOrderId: String? = null
)

data class SignedBridgeDepositResult(
    val txId: String,
    val signedTxHex: String,
    val signedIntentHex: String,
    val estimatedSizeBytes: Long
)

data class DecodedColdDecommissionOutput(
    val destinationAddress: String,
    val amountAtoms: BigInteger,
    val lockBlockCount: Long?,
    val lockSummary: String,
    val outputType: String
)

data class DecodedColdDecommissionRequest(
    val txId: String,
    val numInputs: Int,
    val poolId: String,
    val stakerBalanceAtoms: BigInteger?,
    val requiredSignerAddresses: List<String>,
    val outputs: List<DecodedColdDecommissionOutput>,
    val totalCoinOutAtoms: BigInteger,
    val impliedFeeAtoms: BigInteger? = stakerBalanceAtoms?.subtract(totalCoinOutAtoms)
)

data class SignedColdDecommissionResult(
    val txId: String,
    val signedTxHex: String,
    val matchedSignerAddresses: List<String>,
    val decodedSummary: DecodedColdDecommissionRequest
)

/**
 * Abstraction over Mintlayer's native UniFFI Rust SDK (`org.mintlayer.wallet.bindings`)
 * so Android runs exact bit-for-bit Mojito/mintlayer-core cryptography while JVM unit tests
 * can inject deterministic fakes without loading Android `.so` binaries.
 */
interface MintlayerCryptoEngine {
    fun deriveMainnetAccount(mnemonic: String, passphrase: String? = null): DerivedAccountKeyMaterial
    fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String
    fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String
    fun stakingMaturityBlockCount(blockHeight: Long): Long = 7_200L
    fun predictDelegationId(inputs: List<SpendableUtxoInputSpec>): String = ""
    fun predictOrderId(inputs: List<SpendableUtxoInputSpec>): String = ""
    fun estimateTransferSizeBytes(
        inputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>
    ): Long
    fun estimateStakingWithdrawSizeBytes(
        withdrawInput: DelegationWithdrawInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>
    ): Long = 280L + extraCoinInputs.size * 110L + outputs.size * 52L
    fun estimateOrderActionSizeBytes(
        orderInput: OrderActionInputSpec,
        utxoInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): Long = 260L + utxoInputs.size * 115L + outputs.size * 56L
    fun estimateHtlcSpendSizeBytes(
        htlcInput: HtlcSpendInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>
    ): Long = 320L + extraCoinInputs.size * 110L + outputs.size * 52L
    fun buildAndSignTransfer(
        mnemonic: String,
        passphrase: String?,
        inputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult
    fun buildAndSignDelegationWithdraw(
        mnemonic: String,
        passphrase: String?,
        withdrawInput: DelegationWithdrawInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult = throw UnsupportedOperationException("Withdraw signing not implemented in stub")
    fun buildAndSignOrderAction(
        mnemonic: String,
        passphrase: String?,
        orderInput: OrderActionInputSpec,
        utxoInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult = throw UnsupportedOperationException("Order signing not implemented in stub")
    fun buildAndSignHtlcSpend(
        mnemonic: String,
        passphrase: String?,
        htlcInput: HtlcSpendInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult = throw UnsupportedOperationException("HTLC signing not implemented in stub")
    fun buildAndSignBridgeDepositWithIntent(
        mnemonic: String,
        passphrase: String?,
        inputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        intentMessage: String,
        inclusionBlockHeight: Long
    ): SignedBridgeDepositResult = throw UnsupportedOperationException("Bridge intent signing not implemented in stub")
    fun extractHtlcSecretHex(
        signedTxHex: String,
        htlcOutpointSourceIdHex: String,
        htlcOutputIndex: Int,
        isBlockReward: Boolean = false
    ): String? = null
    fun inspectColdDecommissionRequest(
        unsignedPtxHex: String
    ): DecodedColdDecommissionRequest =
        throw UnsupportedOperationException("Cold decommission inspection not implemented in stub")
    fun signColdDecommissionRequest(
        mnemonic: String,
        passphrase: String?,
        unsignedPtxHex: String,
        currentBlockHeight: Long,
        addressScanGap: Int = 64,
        expectedPoolId: String = "",
        expectedDestinationAddress: String = ""
    ): SignedColdDecommissionResult =
        throw UnsupportedOperationException("Cold decommission signing not implemented in stub")
}

object NativeMintlayerCryptoEngine : MintlayerCryptoEngine {

    private val MAINNET = Network.MAINNET

    override fun deriveMainnetAccount(
        mnemonic: String,
        passphrase: String?
    ): DerivedAccountKeyMaterial {
        val cleanPassphrase = passphrase?.takeIf { it.isNotEmpty() }
        val accountPriv = makeDefaultAccountPrivkey(mnemonic, MAINNET, cleanPassphrase)
        var handedOff = false
        try {
            val accountPub = extendedPublicKeyFromExtendedPrivateKey(accountPriv)
            val receive0Pub = makeReceivingAddressPublicKey(accountPub, 0u)
            val primaryAddr = pubkeyToPubkeyhashAddress(receive0Pub, MAINNET)
            val material = DerivedAccountKeyMaterial(
                accountPrivKeyBlob = accountPriv,
                accountPubKeyBlob = accountPub,
                primaryReceiveAddress = primaryAddr
            )
            handedOff = true
            return material
        } finally {
            if (!handedOff) {
                accountPriv.fill(0)
            }
        }
    }

    internal fun verifyDerivedAddressMatchesOwner(
        derivedAddress: String,
        expectedOwnerAddress: String,
        chainType: HdChainType,
        keyIndex: Int
    ) {
        require(keyIndex >= 0) { "HD keyIndex must be non-negative (got $keyIndex)." }
        val cleanExpected = expectedOwnerAddress.trim()
        require(cleanExpected.isNotEmpty()) {
            "Input owner address cannot be blank for HD path ${chainType.pathBranch}/$keyIndex."
        }
        require(derivedAddress.equals(cleanExpected, ignoreCase = true)) {
            "Derived HD address ($derivedAddress at ${chainType.pathBranch}/$keyIndex) does not match input owner address ($cleanExpected)."
        }
    }

    private fun verifyKeyPathOwnsAddress(
        accountPub: ByteArray,
        chainType: HdChainType,
        keyIndex: Int,
        expectedOwnerAddress: String
    ) {
        require(keyIndex >= 0) { "HD keyIndex must be non-negative (got $keyIndex)." }
        val derived = when (chainType) {
            HdChainType.EXTERNAL -> deriveReceivingAddress(accountPub, keyIndex)
            HdChainType.CHANGE -> deriveChangeAddress(accountPub, keyIndex)
        }
        verifyDerivedAddressMatchesOwner(derived, expectedOwnerAddress, chainType, keyIndex)
    }

    override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String {
        require(index >= 0) { "HD index must be non-negative" }
        val pub = makeReceivingAddressPublicKey(accountPubKeyBlob, index.toUInt())
        return pubkeyToPubkeyhashAddress(pub, MAINNET)
    }

    override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String {
        require(index >= 0) { "HD index must be non-negative" }
        val pub = makeChangeAddressPublicKey(accountPubKeyBlob, index.toUInt())
        return pubkeyToPubkeyhashAddress(pub, MAINNET)
    }

    override fun stakingMaturityBlockCount(blockHeight: Long): Long {
        return stakingPoolSpendMaturityBlockCount(blockHeight.coerceAtLeast(1L).toULong(), MAINNET).toLong()
    }

    override fun predictDelegationId(inputs: List<SpendableUtxoInputSpec>): String {
        val encodedInputs = inputs.map { encodeSpendableInput(it) }
        return getDelegationId(encodedInputs, MAINNET)
    }

    override fun predictOrderId(inputs: List<SpendableUtxoInputSpec>): String {
        val encodedInputs = inputs.map { encodeSpendableInput(it) }
        return getOrderId(encodedInputs, MAINNET)
    }

    override fun estimateTransferSizeBytes(
        inputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>
    ): Long {
        validateOutputsForConsensusV150(outputs)
        val encodedInputs = inputs.map { encodeSpendableInput(it) }
        val destinations = inputs.map { it.ownerAddress }
        val encodedOutputs = outputs.map { encodeTransferOutput(it) }
        return estimateTransactionSize(encodedInputs, destinations, encodedOutputs, MAINNET).toLong()
    }

    override fun estimateStakingWithdrawSizeBytes(
        withdrawInput: DelegationWithdrawInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>
    ): Long {
        validateOutputsForConsensusV150(outputs)
        val encodedWithdraw = encodeInputForWithdrawFromDelegation(
            delegationId = withdrawInput.delegationId,
            amount = withdrawInput.amountAtoms.toString(),
            nonce = withdrawInput.nonce.coerceAtLeast(0L).toULong(),
            network = MAINNET
        )
        val encodedInputs = listOf(encodedWithdraw) + extraCoinInputs.map { encodeSpendableInput(it) }
        val destinations = listOf(withdrawInput.ownerAddress) + extraCoinInputs.map { it.ownerAddress }
        val encodedOutputs = outputs.map { encodeTransferOutput(it) }
        return estimateTransactionSize(encodedInputs, destinations, encodedOutputs, MAINNET).toLong()
    }

    override fun buildAndSignTransfer(
        mnemonic: String,
        passphrase: String?,
        inputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult {
        require(inputs.isNotEmpty()) { "Transaction requires at least one UTXO input" }
        require(outputs.isNotEmpty()) { "Transaction requires at least one output" }
        validateOutputsForConsensusV150(outputs)
        inputs.forEach { spec ->
            require(spec.keyIndex >= 0) { "Input keyIndex must be non-negative (got ${spec.keyIndex})." }
        }

        val cleanPassphrase = passphrase?.takeIf { it.isNotEmpty() }
        val accountPriv = makeDefaultAccountPrivkey(mnemonic, MAINNET, cleanPassphrase)
        val derivedPrivKeys = ArrayList<ByteArray>(inputs.size)
        try {
            val accountPub = extendedPublicKeyFromExtendedPrivateKey(accountPriv)
            val encodedInputs = inputs.map { encodeSpendableInput(it) }
            val encodedOutputs = outputs.map { encodeTransferOutput(it) }
            val inputDestinations = inputs.map { it.ownerAddress }
            val estimatedSize = estimateTransactionSize(
                encodedInputs,
                inputDestinations,
                encodedOutputs,
                MAINNET
            ).toLong()

            val unsignedTx = encodeTransaction(encodedInputs, encodedOutputs, 0uL)
            val txId = getTransactionId(unsignedTx, true)
            val spentInputUtxoBlobs: List<ByteArray?> = inputs.map { encodePreviousSpentOutput(it) }
            val additionalInfo = TxAdditionalInfo(poolInfo = emptyList(), orderInfo = emptyList())

            val witnesses = inputs.mapIndexed { idx, spec ->
                verifyKeyPathOwnsAddress(accountPub, spec.chainType, spec.keyIndex, spec.ownerAddress)
                val privKey = when (spec.chainType) {
                    HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, spec.keyIndex.toUInt())
                    HdChainType.CHANGE -> makeChangeAddress(accountPriv, spec.keyIndex.toUInt())
                }
                derivedPrivKeys.add(privKey)
                encodeWitness(
                    sighashType = SignatureHashType.ALL,
                    privateKey = privKey,
                    inputOwnerDestination = spec.ownerAddress,
                    transaction = unsignedTx,
                    inputUtxos = spentInputUtxoBlobs,
                    inputIndex = idx.toUInt(),
                    additionalInfo = additionalInfo,
                    currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                    network = MAINNET
                )
            }

            val signedTx = encodeSignedTransaction(unsignedTx, witnesses)
            val predictedDlgId = if (outputs.any { it is TransferOutputSpec.CreateDelegation }) {
                runCatching { getDelegationId(encodedInputs, MAINNET) }.getOrNull()
            } else null
            val predictedOrderId = if (outputs.any { it is TransferOutputSpec.CreateOrder }) {
                runCatching { getOrderId(encodedInputs, MAINNET) }.getOrNull()
            } else null
            return SignedTransferTransactionResult(
                txId = txId,
                signedTxHex = signedTx.toHexStringLower(),
                estimatedSizeBytes = estimatedSize,
                predictedDelegationId = predictedDlgId,
                predictedOrderId = predictedOrderId
            )
        } finally {
            accountPriv.fill(0)
            derivedPrivKeys.forEach { it.fill(0) }
        }
    }

    override fun buildAndSignDelegationWithdraw(
        mnemonic: String,
        passphrase: String?,
        withdrawInput: DelegationWithdrawInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult {
        require(outputs.isNotEmpty()) { "Withdraw transaction requires at least one LockThenTransfer output" }
        validateOutputsForConsensusV150(outputs)
        require(withdrawInput.keyIndex >= 0) { "Delegation withdraw keyIndex must be non-negative (got ${withdrawInput.keyIndex})." }
        extraCoinInputs.forEach { spec ->
            require(spec.keyIndex >= 0) { "Input keyIndex must be non-negative (got ${spec.keyIndex})." }
        }

        val cleanPassphrase = passphrase?.takeIf { it.isNotEmpty() }
        val accountPriv = makeDefaultAccountPrivkey(mnemonic, MAINNET, cleanPassphrase)
        val derivedPrivKeys = ArrayList<ByteArray>(1 + extraCoinInputs.size)
        try {
            val accountPub = extendedPublicKeyFromExtendedPrivateKey(accountPriv)
            val encodedWithdraw = encodeInputForWithdrawFromDelegation(
                delegationId = withdrawInput.delegationId,
                amount = withdrawInput.amountAtoms.toString(),
                nonce = withdrawInput.nonce.coerceAtLeast(0L).toULong(),
                network = MAINNET
            )
            val encodedInputs = listOf(encodedWithdraw) + extraCoinInputs.map { encodeSpendableInput(it) }
            val encodedOutputs = outputs.map { encodeTransferOutput(it) }
            val inputDestinations = listOf(withdrawInput.ownerAddress) + extraCoinInputs.map { it.ownerAddress }
            val estimatedSize = estimateTransactionSize(
                encodedInputs,
                inputDestinations,
                encodedOutputs,
                MAINNET
            ).toLong()

            val unsignedTx = encodeTransaction(encodedInputs, encodedOutputs, 0uL)
            val txId = getTransactionId(unsignedTx, true)
            // Account inputs (WithdrawFromDelegation) pass null in inputUtxos; UTXO inputs pass their encoded spent output
            val spentInputUtxoBlobs: List<ByteArray?> = listOf<ByteArray?>(null) + extraCoinInputs.map { encodePreviousSpentOutput(it) }
            val additionalInfo = TxAdditionalInfo(poolInfo = emptyList(), orderInfo = emptyList())

            val witnesses = ArrayList<ByteArray>(encodedInputs.size)
            verifyKeyPathOwnsAddress(accountPub, withdrawInput.chainType, withdrawInput.keyIndex, withdrawInput.ownerAddress)
            val ownerPrivKey = when (withdrawInput.chainType) {
                HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, withdrawInput.keyIndex.toUInt())
                HdChainType.CHANGE -> makeChangeAddress(accountPriv, withdrawInput.keyIndex.toUInt())
            }
            derivedPrivKeys.add(ownerPrivKey)
            witnesses.add(
                encodeWitness(
                    sighashType = SignatureHashType.ALL,
                    privateKey = ownerPrivKey,
                    inputOwnerDestination = withdrawInput.ownerAddress,
                    transaction = unsignedTx,
                    inputUtxos = spentInputUtxoBlobs,
                    inputIndex = 0u,
                    additionalInfo = additionalInfo,
                    currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                    network = MAINNET
                )
            )

            extraCoinInputs.forEachIndexed { idx, spec ->
                verifyKeyPathOwnsAddress(accountPub, spec.chainType, spec.keyIndex, spec.ownerAddress)
                val privKey = when (spec.chainType) {
                    HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, spec.keyIndex.toUInt())
                    HdChainType.CHANGE -> makeChangeAddress(accountPriv, spec.keyIndex.toUInt())
                }
                derivedPrivKeys.add(privKey)
                witnesses.add(
                    encodeWitness(
                        sighashType = SignatureHashType.ALL,
                        privateKey = privKey,
                        inputOwnerDestination = spec.ownerAddress,
                        transaction = unsignedTx,
                        inputUtxos = spentInputUtxoBlobs,
                        inputIndex = (idx + 1).toUInt(),
                        additionalInfo = additionalInfo,
                        currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                        network = MAINNET
                    )
                )
            }

            val signedTx = encodeSignedTransaction(unsignedTx, witnesses)
            return SignedTransferTransactionResult(
                txId = txId,
                signedTxHex = signedTx.toHexStringLower(),
                estimatedSizeBytes = estimatedSize
            )
        } finally {
            accountPriv.fill(0)
            derivedPrivKeys.forEach { it.fill(0) }
        }
    }

    override fun estimateOrderActionSizeBytes(
        orderInput: OrderActionInputSpec,
        utxoInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): Long {
        validateOutputsForConsensusV150(outputs)
        val (encodedOrderIn, orderDest) = encodeOrderInput(orderInput, inclusionBlockHeight)
        val encodedInputs = listOf(encodedOrderIn) + utxoInputs.map { encodeSpendableInput(it) }
        val destinations = listOf(orderDest) + utxoInputs.map { it.ownerAddress }
        val encodedOutputs = outputs.map { encodeTransferOutput(it) }
        return estimateTransactionSize(encodedInputs, destinations, encodedOutputs, MAINNET).toLong()
    }

    override fun buildAndSignOrderAction(
        mnemonic: String,
        passphrase: String?,
        orderInput: OrderActionInputSpec,
        utxoInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult {
        validateOutputsForConsensusV150(outputs)
        if (orderInput is OrderActionInputSpec.FillOrder) {
            require(orderInput.fillAmountInAskAtoms > BigInteger.ZERO) {
                "DEX FillOrder amount must be greater than 0."
            }
        }
        if (orderInput is OrderActionInputSpec.ConcludeOrder) {
            require(orderInput.keyIndex >= 0) { "Order conclude keyIndex must be non-negative (got ${orderInput.keyIndex})." }
        }
        utxoInputs.forEach { spec ->
            require(spec.keyIndex >= 0) { "Input keyIndex must be non-negative (got ${spec.keyIndex})." }
        }
        val cleanPassphrase = passphrase?.takeIf { it.isNotEmpty() }
        val accountPriv = makeDefaultAccountPrivkey(mnemonic, MAINNET, cleanPassphrase)
        val derivedPrivKeys = ArrayList<ByteArray>(1 + utxoInputs.size)
        try {
            val accountPub = extendedPublicKeyFromExtendedPrivateKey(accountPriv)
            val (encodedOrderIn, orderDest) = encodeOrderInput(orderInput, inclusionBlockHeight)
            val encodedInputs = listOf(encodedOrderIn) + utxoInputs.map { encodeSpendableInput(it) }
            val encodedOutputs = outputs.map { encodeTransferOutput(it) }
            val inputDestinations = listOf(orderDest) + utxoInputs.map { it.ownerAddress }
            val estimatedSize = estimateTransactionSize(
                encodedInputs,
                inputDestinations,
                encodedOutputs,
                MAINNET
            ).toLong()

            val unsignedTx = encodeTransaction(encodedInputs, encodedOutputs, 0uL)
            val txId = getTransactionId(unsignedTx, true)
            val spentInputUtxoBlobs: List<ByteArray?> = listOf<ByteArray?>(null) + utxoInputs.map { encodePreviousSpentOutput(it) }
            val orderInfoSpec = when (orderInput) {
                is OrderActionInputSpec.FillOrder -> orderInput.orderInfo
                is OrderActionInputSpec.ConcludeOrder -> orderInput.orderInfo
            }
            val additionalInfo = TxAdditionalInfo(
                poolInfo = emptyList(),
                orderInfo = listOf(toBindingsOrderInfo(orderInfoSpec))
            )

            val witnesses = ArrayList<ByteArray>(encodedInputs.size)
            when (orderInput) {
                is OrderActionInputSpec.FillOrder -> {
                    // Mintlayer FillOrder account input requires NoSignature witness
                    witnesses.add(encodeWitnessNoSignature())
                }
                is OrderActionInputSpec.ConcludeOrder -> {
                    verifyKeyPathOwnsAddress(accountPub, orderInput.chainType, orderInput.keyIndex, orderInput.concludeAddress)
                    val concludePrivKey = when (orderInput.chainType) {
                        HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, orderInput.keyIndex.toUInt())
                        HdChainType.CHANGE -> makeChangeAddress(accountPriv, orderInput.keyIndex.toUInt())
                    }
                    derivedPrivKeys.add(concludePrivKey)
                    witnesses.add(
                        encodeWitness(
                            sighashType = SignatureHashType.ALL,
                            privateKey = concludePrivKey,
                            inputOwnerDestination = orderInput.concludeAddress,
                            transaction = unsignedTx,
                            inputUtxos = spentInputUtxoBlobs,
                            inputIndex = 0u,
                            additionalInfo = additionalInfo,
                            currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                            network = MAINNET
                        )
                    )
                }
            }

            utxoInputs.forEachIndexed { idx, spec ->
                verifyKeyPathOwnsAddress(accountPub, spec.chainType, spec.keyIndex, spec.ownerAddress)
                val privKey = when (spec.chainType) {
                    HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, spec.keyIndex.toUInt())
                    HdChainType.CHANGE -> makeChangeAddress(accountPriv, spec.keyIndex.toUInt())
                }
                derivedPrivKeys.add(privKey)
                witnesses.add(
                    encodeWitness(
                        sighashType = SignatureHashType.ALL,
                        privateKey = privKey,
                        inputOwnerDestination = spec.ownerAddress,
                        transaction = unsignedTx,
                        inputUtxos = spentInputUtxoBlobs,
                        inputIndex = (idx + 1).toUInt(),
                        additionalInfo = additionalInfo,
                        currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                        network = MAINNET
                    )
                )
            }

            val signedTx = encodeSignedTransaction(unsignedTx, witnesses)
            return SignedTransferTransactionResult(
                txId = txId,
                signedTxHex = signedTx.toHexStringLower(),
                estimatedSizeBytes = estimatedSize
            )
        } finally {
            accountPriv.fill(0)
            derivedPrivKeys.forEach { it.fill(0) }
        }
    }

    override fun estimateHtlcSpendSizeBytes(
        htlcInput: HtlcSpendInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>
    ): Long {
        require(htlcInput.amountAtoms > BigInteger.ZERO) {
            "HTLC input amount must be strictly positive (ZeroTokenTransferForbidden)."
        }
        validateOutputsForConsensusV150(outputs)
        requireHtlcLockValue(htlcInput.refundLockKind, htlcInput.resolvedLockValue)
        val htlcIn = encodeHtlcOutpointInput(htlcInput)
        val encodedInputs = listOf(htlcIn) + extraCoinInputs.map { encodeSpendableInput(it) }
        val destinations = listOf(htlcInput.signerAddress) + extraCoinInputs.map { it.ownerAddress }
        val encodedOutputs = outputs.map { encodeTransferOutput(it) }
        return estimateTransactionSize(encodedInputs, destinations, encodedOutputs, MAINNET).toLong() + 48L
    }

    override fun buildAndSignHtlcSpend(
        mnemonic: String,
        passphrase: String?,
        htlcInput: HtlcSpendInputSpec,
        extraCoinInputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        inclusionBlockHeight: Long
    ): SignedTransferTransactionResult {
        require(outputs.isNotEmpty()) { "HTLC spend/refund requires at least one output" }
        require(htlcInput.amountAtoms > BigInteger.ZERO) {
            "HTLC input amount must be strictly positive (ZeroTokenTransferForbidden)."
        }
        validateOutputsForConsensusV150(outputs)
        val resolvedLockValue = requireHtlcLockValue(htlcInput.refundLockKind, htlcInput.resolvedLockValue)
        require(htlcInput.signerKeyIndex >= 0) { "HTLC signerKeyIndex must be non-negative (got ${htlcInput.signerKeyIndex})." }
        extraCoinInputs.forEach { spec ->
            require(spec.keyIndex >= 0) { "Input keyIndex must be non-negative (got ${spec.keyIndex})." }
        }
        val normalizedSecretHash = normalizeHex40(htlcInput.secretHashHex, "HTLC secret hash (20-byte HASH160)")

        val cleanPassphrase = passphrase?.takeIf { it.isNotEmpty() }
        val accountPriv = makeDefaultAccountPrivkey(mnemonic, MAINNET, cleanPassphrase)
        val derivedPrivKeys = ArrayList<ByteArray>(1 + extraCoinInputs.size)
        try {
            val accountPub = extendedPublicKeyFromExtendedPrivateKey(accountPriv)
            val htlcIn = encodeHtlcOutpointInput(htlcInput)
            val encodedInputs = listOf(htlcIn) + extraCoinInputs.map { encodeSpendableInput(it) }
            val encodedOutputs = outputs.map { encodeTransferOutput(it) }
            val destinations = listOf(htlcInput.signerAddress) + extraCoinInputs.map { it.ownerAddress }
            val estimatedSize = estimateTransactionSize(encodedInputs, destinations, encodedOutputs, MAINNET).toLong() + 48L

            val unsignedTx = encodeTransaction(encodedInputs, encodedOutputs, 0uL)
            val txId = getTransactionId(unsignedTx, true)
            val prevHtlcOut = encodeOutputHtlc(
                amount = htlcInput.amountAtoms.toString(),
                tokenId = htlcInput.tokenId?.takeIf { it.isNotBlank() },
                secretHash = normalizedSecretHash,
                spendAddress = htlcInput.spendAddress,
                refundAddress = htlcInput.refundAddress,
                refundTimelock = encodeHtlcRefundTimelock(
                    lockKind = htlcInput.refundLockKind,
                    lockValue = resolvedLockValue
                ),
                network = MAINNET
            )
            val spentInputUtxoBlobs: List<ByteArray?> = listOf<ByteArray?>(prevHtlcOut) + extraCoinInputs.map { encodePreviousSpentOutput(it) }
            val additionalInfo = TxAdditionalInfo(poolInfo = emptyList(), orderInfo = emptyList())

            val witnesses = ArrayList<ByteArray>(encodedInputs.size)
            val preimageHex = htlcInput.secretPreimageHex?.trim()?.takeIf { it.isNotEmpty() }
            val expectedHtlcOwner = if (preimageHex != null) htlcInput.spendAddress else htlcInput.refundAddress
            verifyKeyPathOwnsAddress(accountPub, htlcInput.signerChainType, htlcInput.signerKeyIndex, expectedHtlcOwner)
            val htlcPriv = when (htlcInput.signerChainType) {
                HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, htlcInput.signerKeyIndex.toUInt())
                HdChainType.CHANGE -> makeChangeAddress(accountPriv, htlcInput.signerKeyIndex.toUInt())
            }
            derivedPrivKeys.add(htlcPriv)
            if (preimageHex != null) {
                val normalizedPreimage = normalizeHex64(preimageHex, "HTLC secret preimage (32-byte)")
                val secretBytes = hexToBytes(normalizedPreimage)
                try {
                    witnesses.add(
                        encodeWitnessHtlcSpend(
                            sighashType = SignatureHashType.ALL,
                            privateKey = htlcPriv,
                            inputOwnerDestination = htlcInput.spendAddress,
                            transaction = unsignedTx,
                            inputUtxos = spentInputUtxoBlobs,
                            inputIndex = 0u,
                            secret = secretBytes,
                            additionalInfo = additionalInfo,
                            currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                            network = MAINNET
                        )
                    )
                } finally {
                    secretBytes.fill(0)
                }
            } else {
                witnesses.add(
                    encodeWitnessHtlcRefundSingleSig(
                        sighashType = SignatureHashType.ALL,
                        privateKey = htlcPriv,
                        inputOwnerDestination = htlcInput.refundAddress,
                        transaction = unsignedTx,
                        inputUtxos = spentInputUtxoBlobs,
                        inputIndex = 0u,
                        additionalInfo = additionalInfo,
                        currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                        network = MAINNET
                    )
                )
            }

            extraCoinInputs.forEachIndexed { idx, spec ->
                verifyKeyPathOwnsAddress(accountPub, spec.chainType, spec.keyIndex, spec.ownerAddress)
                val privKey = when (spec.chainType) {
                    HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, spec.keyIndex.toUInt())
                    HdChainType.CHANGE -> makeChangeAddress(accountPriv, spec.keyIndex.toUInt())
                }
                derivedPrivKeys.add(privKey)
                witnesses.add(
                    encodeWitness(
                        sighashType = SignatureHashType.ALL,
                        privateKey = privKey,
                        inputOwnerDestination = spec.ownerAddress,
                        transaction = unsignedTx,
                        inputUtxos = spentInputUtxoBlobs,
                        inputIndex = (idx + 1).toUInt(),
                        additionalInfo = additionalInfo,
                        currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                        network = MAINNET
                    )
                )
            }

            val signedTx = encodeSignedTransaction(unsignedTx, witnesses)
            return SignedTransferTransactionResult(
                txId = txId,
                signedTxHex = signedTx.toHexStringLower(),
                estimatedSizeBytes = estimatedSize
            )
        } finally {
            accountPriv.fill(0)
            derivedPrivKeys.forEach { it.fill(0) }
        }
    }

    override fun buildAndSignBridgeDepositWithIntent(
        mnemonic: String,
        passphrase: String?,
        inputs: List<SpendableUtxoInputSpec>,
        outputs: List<TransferOutputSpec>,
        intentMessage: String,
        inclusionBlockHeight: Long
    ): SignedBridgeDepositResult {
        require(inputs.isNotEmpty()) { "Bridge deposit requires at least one UTXO input" }
        require(outputs.isNotEmpty()) { "Bridge deposit requires at least one output" }
        validateOutputsForConsensusV150(outputs)
        require(intentMessage.isNotBlank()) { "Bridge deposit intent message (receiver address) cannot be blank" }
        inputs.forEach { spec ->
            require(spec.keyIndex >= 0) { "Input keyIndex must be non-negative (got ${spec.keyIndex})." }
        }

        val cleanPassphrase = passphrase?.takeIf { it.isNotEmpty() }
        val accountPriv = makeDefaultAccountPrivkey(mnemonic, MAINNET, cleanPassphrase)
        val derivedPrivKeys = ArrayList<ByteArray>(inputs.size)
        try {
            val accountPub = extendedPublicKeyFromExtendedPrivateKey(accountPriv)
            val encodedInputs = inputs.map { encodeSpendableInput(it) }
            val encodedOutputs = outputs.map { encodeTransferOutput(it) }
            val inputDestinations = inputs.map { it.ownerAddress }
            val estimatedSize = estimateTransactionSize(
                encodedInputs,
                inputDestinations,
                encodedOutputs,
                MAINNET
            ).toLong()

            val unsignedTx = encodeTransaction(encodedInputs, encodedOutputs, 0uL)
            val txId = getTransactionId(unsignedTx, true)
            val spentInputUtxoBlobs: List<ByteArray?> = inputs.map { encodePreviousSpentOutput(it) }
            val additionalInfo = TxAdditionalInfo(poolInfo = emptyList(), orderInfo = emptyList())

            val witnesses = inputs.mapIndexed { idx, spec ->
                verifyKeyPathOwnsAddress(accountPub, spec.chainType, spec.keyIndex, spec.ownerAddress)
                val privKey = when (spec.chainType) {
                    HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, spec.keyIndex.toUInt())
                    HdChainType.CHANGE -> makeChangeAddress(accountPriv, spec.keyIndex.toUInt())
                }
                derivedPrivKeys.add(privKey)
                encodeWitness(
                    sighashType = SignatureHashType.ALL,
                    privateKey = privKey,
                    inputOwnerDestination = spec.ownerAddress,
                    transaction = unsignedTx,
                    inputUtxos = spentInputUtxoBlobs,
                    inputIndex = idx.toUInt(),
                    additionalInfo = additionalInfo,
                    currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                    network = MAINNET
                )
            }

            val signedTx = encodeSignedTransaction(unsignedTx, witnesses)
            // Official Mintlayer Bridge API cryptographic intent signing: binds signed deposit tx to EVM receiver
            val signedIntent = signTransactionIntent(
                intent = intentMessage.trim(),
                signedTransaction = signedTx,
                privateKeys = derivedPrivKeys,
                inputDestinations = inputDestinations,
                network = MAINNET
            )
            return SignedBridgeDepositResult(
                txId = txId,
                signedTxHex = signedTx.toHexStringLower(),
                signedIntentHex = signedIntent.toHexStringLower(),
                estimatedSizeBytes = estimatedSize
            )
        } finally {
            accountPriv.fill(0)
            derivedPrivKeys.forEach { it.fill(0) }
        }
    }

    override fun extractHtlcSecretHex(
        signedTxHex: String,
        htlcOutpointSourceIdHex: String,
        htlcOutputIndex: Int,
        isBlockReward: Boolean
    ): String? {
        if (htlcOutputIndex < 0) return null
        return runCatching {
            val txBytes = hexToBytes(signedTxHex)
            val sourceBytes = hexToBytes(htlcOutpointSourceIdHex)
            require(sourceBytes.size == 32) { "Expected 32-byte HTLC source id" }
            val sourceType = if (isBlockReward) SourceId.BLOCK_REWARD else SourceId.TRANSACTION
            val encodedSource = encodeOutpointSourceId(sourceBytes, sourceType)
            var secret: ByteArray? = null
            try {
                secret = extractHtlcSecret(
                    signedTx = txBytes,
                    strictByteSize = true,
                    htlcOutpointSourceId = encodedSource,
                    htlcOutputIndex = htlcOutputIndex.toUInt()
                )
                secret.toHexStringLower()
            } finally {
                secret?.fill(0)
                txBytes.fill(0)
            }
        }.getOrNull()
    }

    private data class ParsedPartiallySignedDecommission(
        val ptxBytes: ByteArray,
        val txBytes: ByteArray,
        val inputUtxos: List<ByteArray?>,
        val inputDestinations: List<String?>,
        val htlcSecrets: List<ByteArray?>,
        val additionalInfo: TxAdditionalInfo,
        val summary: DecodedColdDecommissionRequest
    )

    const val MAINNET_STAKING_MATURITY_BLOCKS: Long = 7_200L
    const val MAX_COLD_DECOMMISSION_LOCK_BLOCKS: Long = MAINNET_STAKING_MATURITY_BLOCKS * 2L
    // 10.0 ML ceiling prevents fee-drain attacks (1-atom output burning 39,999+ ML to staker/miner fee)
    val MAX_COLD_DECOMMISSION_FEE_ATOMS: BigInteger = BigInteger("1000000000000")

    override fun inspectColdDecommissionRequest(
        unsignedPtxHex: String
    ): DecodedColdDecommissionRequest {
        return parsePartiallySignedDecommissionBytes(unsignedPtxHex).summary
    }

    override fun signColdDecommissionRequest(
        mnemonic: String,
        passphrase: String?,
        unsignedPtxHex: String,
        currentBlockHeight: Long,
        addressScanGap: Int,
        expectedPoolId: String,
        expectedDestinationAddress: String
    ): SignedColdDecommissionResult {
        val parsed = parsePartiallySignedDecommissionBytes(unsignedPtxHex)
        val cleanExpectedPoolId = expectedPoolId.trim()
        if (cleanExpectedPoolId.isNotEmpty()) {
            require(parsed.summary.poolId.equals(cleanExpectedPoolId, ignoreCase = true)) {
                "Safety abort: decoded pool ID (${parsed.summary.poolId.ifBlank { "missing" }}) does not match expected pool $cleanExpectedPoolId."
            }
        }
        require(parsed.summary.numInputs == 1 && parsed.summary.outputs.size == 1) {
            "Safety abort: cold decommission transactions must have exactly 1 pool input and 1 LockThenTransfer Coin output."
        }
        val singleOutput = parsed.summary.outputs[0]
        require(singleOutput.outputType.equals("LockThenTransfer", ignoreCase = true)) {
            "Safety abort: cold decommission transactions may only contain a LockThenTransfer Coin output."
        }
        val liveMaturity = runCatching {
            stakingPoolSpendMaturityBlockCount(currentBlockHeight.coerceAtLeast(1L).toULong(), MAINNET).toLong()
        }.getOrDefault(MAINNET_STAKING_MATURITY_BLOCKS).coerceAtLeast(1L)
        val maxAllowedLockBlocks = liveMaturity * 2L
        val lockBlocks = singleOutput.lockBlockCount
        require(lockBlocks != null && lockBlocks in 1L..maxAllowedLockBlocks) {
            "Safety abort: cold decommission timelock (${singleOutput.lockSummary}) must be ForBlockCount within 1..$maxAllowedLockBlocks blocks."
        }
        val stakerBal = parsed.summary.stakerBalanceAtoms
        val impliedFee = stakerBal?.subtract(parsed.summary.totalCoinOutAtoms)
        require(
            stakerBal != null &&
                impliedFee != null &&
                impliedFee > BigInteger.ZERO &&
                impliedFee <= MAX_COLD_DECOMMISSION_FEE_ATOMS
        ) {
            "Safety abort: implied cold decommission fee ($impliedFee atoms) is outside safe bounds (1..$MAX_COLD_DECOMMISSION_FEE_ATOMS atoms)."
        }

        val cleanPassphrase = passphrase?.takeIf { it.isNotEmpty() }
        val accountPriv = makeDefaultAccountPrivkey(mnemonic, MAINNET, cleanPassphrase)
        val derivedPrivKeys = ArrayList<ByteArray>(parsed.inputDestinations.size)
        try {
            val accountPub = extendedPublicKeyFromExtendedPrivateKey(accountPriv)
            val primaryColdAddr = deriveReceivingAddress(accountPub, 0)
            val gap = addressScanGap.coerceIn(1, 512)
            val addressToPath = HashMap<String, Pair<HdChainType, Int>>(gap * 2)
            for (i in 0 until gap) {
                val recvAddr = deriveReceivingAddress(accountPub, i)
                addressToPath[recvAddr.lowercase()] = HdChainType.EXTERNAL to i
                val chgAddr = deriveChangeAddress(accountPub, i)
                addressToPath[chgAddr.lowercase()] = HdChainType.CHANGE to i
            }

            // P0-1 hard cryptographic invariant: EVERY output MUST pay an address owned by THIS Cold Decommission Vault.
            val cleanExpectedDest = expectedDestinationAddress.trim()
            if (cleanExpectedDest.isNotEmpty()) {
                require(addressToPath.containsKey(cleanExpectedDest.lowercase())) {
                    "Safety abort: expected destination $cleanExpectedDest does NOT belong to your Cold Decommission Vault ($primaryColdAddr)."
                }
                require(singleOutput.destinationAddress.equals(cleanExpectedDest, ignoreCase = true)) {
                    "Safety abort: decoded cold-decommission output (${singleOutput.destinationAddress}) does not match expected Cold Vault destination $cleanExpectedDest."
                }
            }
            require(addressToPath.containsKey(singleOutput.destinationAddress.lowercase())) {
                "Safety abort: decoded cold-decommission output destination (${singleOutput.destinationAddress}) does NOT belong to your Cold Decommission Vault ($primaryColdAddr)."
            }

            val ownerAddr = parsed.inputDestinations.singleOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw IllegalArgumentException("Cold decommission request is missing its required stake pool signer destination.")
            val path = addressToPath[ownerAddr.lowercase()]
                ?: throw IllegalStateException(
                    "Cold Decommission Vault key mismatch: this request requires decommission key " +
                        "$ownerAddr, but your Cold Decommission Vault primary address is $primaryColdAddr " +
                        "(scanned $gap receive/change addresses)."
                )
            val privKey = when (path.first) {
                HdChainType.EXTERNAL -> makeReceivingAddress(accountPriv, path.second.toUInt())
                HdChainType.CHANGE -> makeChangeAddress(accountPriv, path.second.toUInt())
            }
            derivedPrivKeys.add(privKey)
            val matchedSigners = listOf(ownerAddr)
            val witnesses = listOf(
                encodeWitness(
                    sighashType = SignatureHashType.ALL,
                    privateKey = privKey,
                    inputOwnerDestination = ownerAddr,
                    transaction = parsed.txBytes,
                    inputUtxos = parsed.inputUtxos,
                    inputIndex = 0u,
                    additionalInfo = parsed.additionalInfo,
                    currentBlockHeight = currentBlockHeight.coerceAtLeast(1L).toULong(),
                    network = MAINNET
                )
            )

            val signedTxBytes = encodeSignedTransaction(parsed.txBytes, witnesses)
            // Verify Rust parses the final SignedTransaction cleanly before returning hex
            decodeSignedTransactionToJson(signedTxBytes, MAINNET)

            return SignedColdDecommissionResult(
                txId = parsed.summary.txId,
                signedTxHex = signedTxBytes.toHexStringLower(),
                matchedSignerAddresses = matchedSigners,
                decodedSummary = parsed.summary
            )
        } finally {
            accountPriv.fill(0)
            derivedPrivKeys.forEach { it.fill(0) }
        }
    }

    private fun parsePartiallySignedDecommissionBytes(
        unsignedPtxHex: String
    ): ParsedPartiallySignedDecommission {
        val cleanHex = stripSingleHexPrefix(unsignedPtxHex)
        require(cleanHex.length >= 20) { "Unsigned decommission hex is too short." }
        require(cleanHex.length <= MAX_COLD_DECOMMISSION_PTX_BYTES * 2) {
            "Unsigned decommission payload exceeds maximum allowed size ($MAX_COLD_DECOMMISSION_PTX_BYTES bytes)."
        }
        val ptxBytes = hexToBytes(cleanHex)
        require(ptxBytes.isNotEmpty() && (ptxBytes[0].toInt() and 0xFF) == 0x40) {
            "Expected PartiallySignedTransaction::V1 hex starting with 0x40."
        }

        val decodedJsonStr = decodePartiallySignedTransactionToJson(ptxBytes, MAINNET)
        val topJson = JSONObject(decodedJsonStr)
        val validated = validateDecodedColdDecommissionJson(topJson)
        val numInputs = validated.numInputs
        val inputDestinations = validated.inputDestinations
        val htlcSecrets = validated.htlcSecrets
        val poolInfoEntries = validated.poolInfoEntries
        val detectedPoolId = validated.poolId
        val stakerBalanceAtoms = validated.stakerBalanceAtoms
        val parsedOutputs = validated.outputs
        val totalCoinOut = validated.totalCoinOutAtoms

        // Locate exact SCALE Transaction boundary via structural witness-vector prefix filtering
        // before calling Rust Transaction::decode_all (O(1) FFI calls on valid PTXs instead of O(N^2)).
        val compactNumInputs = encodeScaleCompactInt(numInputs)
        val unsignedWitnessPrefix = ByteArray(compactNumInputs.size + numInputs + compactNumInputs.size).also { buf ->
            System.arraycopy(compactNumInputs, 0, buf, 0, compactNumInputs.size)
            // bytes [compactNumInputs.size .. compactNumInputs.size + numInputs - 1] remain 0x00 (Option::None)
            System.arraycopy(compactNumInputs, 0, buf, compactNumInputs.size + numInputs, compactNumInputs.size)
        }
        val maxTxEnd = minOf(ptxBytes.size, 1 + MAX_COLD_DECOMMISSION_TX_BYTES)

        fun matchesPatternAt(offset: Int, pattern: ByteArray): Boolean {
            if (offset < 0 || offset + pattern.size > ptxBytes.size) return false
            for (i in pattern.indices) {
                if (ptxBytes[offset + i] != pattern[i]) return false
            }
            return true
        }

        var txEnd = -1
        var txId = ""
        var ffiProbes = 0

        // Fast pass: candidate offsets immediately followed by an unsigned witness vector + input_utxos length
        val fastLimit = minOf(maxTxEnd, ptxBytes.size - unsignedWitnessPrefix.size)
        for (candidateEnd in 2..fastLimit) {
            if (!matchesPatternAt(candidateEnd, unsignedWitnessPrefix)) continue
            if (ffiProbes >= MAX_TX_BOUNDARY_FFI_PROBES) break
            ffiProbes++
            val slice = ptxBytes.copyOfRange(1, candidateEnd)
            val idRes = runCatching { getTransactionId(slice, true) }.getOrNull()
            if (!idRes.isNullOrBlank()) {
                txEnd = candidateEnd
                txId = idRes.lowercase()
                break
            }
        }

        // Fallback pass (e.g., already-signed witness rejection vectors where witness[i] != 0x00)
        if (txEnd <= 1) {
            val fallbackLimit = minOf(maxTxEnd, ptxBytes.size - compactNumInputs.size)
            for (candidateEnd in 2..fallbackLimit) {
                if (!matchesPatternAt(candidateEnd, compactNumInputs)) continue
                if (matchesPatternAt(candidateEnd, unsignedWitnessPrefix)) continue
                if (ffiProbes >= MAX_TX_BOUNDARY_FFI_PROBES * 2) break
                ffiProbes++
                val slice = ptxBytes.copyOfRange(1, candidateEnd)
                val idRes = runCatching { getTransactionId(slice, true) }.getOrNull()
                if (!idRes.isNullOrBlank()) {
                    txEnd = candidateEnd
                    txId = idRes.lowercase()
                    break
                }
            }
        }
        require(txEnd > 1) { "Unable to locate exact SCALE Transaction boundary in PartiallySignedTransaction." }
        val txBytes = ptxBytes.copyOfRange(1, txEnd)

        // Verify unsigned witnesses vector (all Option::None = 0x00)
        val (witnessCount, afterWitnessLen) = readScaleCompactInt(ptxBytes, txEnd)
        require(witnessCount == numInputs) {
            "Witness vector length ($witnessCount) does not match input count ($numInputs)."
        }
        val witnessesEnd = afterWitnessLen + numInputs
        require(witnessesEnd < ptxBytes.size) { "Truncated PartiallySignedTransaction after witnesses." }
        for (i in 0 until numInputs) {
            require(ptxBytes[afterWitnessLen + i] == 0x00.toByte()) {
                "Input #$i already has a witness attached; expected an unsigned cold-decommission request."
            }
        }

        val txAdditionalInfo = TxAdditionalInfo(
            poolInfo = poolInfoEntries,
            orderInfo = emptyList()
        )

        // Compute exact suffix bytes (destinations + htlc_secrets + additional_info) using Rust encoders
        val emptyTx = encodeTransaction(emptyList(), emptyList(), 0uL)
        val emptyPtx = encodePartiallySignedTransaction(
            transaction = emptyTx,
            signatures = emptyList(),
            inputUtxos = emptyList(),
            inputDestinations = emptyList(),
            htlcSecrets = emptyList(),
            additionalInfo = txAdditionalInfo,
            network = MAINNET
        )
        val additionalInfoOffset = 1 + emptyTx.size + 4
        require(emptyPtx.size >= additionalInfoOffset) { "Unexpected empty PTX encoding length." }
        val additionalInfoBytes = emptyPtx.copyOfRange(additionalInfoOffset, emptyPtx.size)

        val tailOut = ByteArrayOutputStream()
        tailOut.write(encodeScaleCompactInt(numInputs))
        inputDestinations.forEach { dest ->
            if (dest == null) {
                tailOut.write(0x00)
            } else {
                tailOut.write(0x01)
                tailOut.write(encodeDestination(dest, MAINNET))
            }
        }
        tailOut.write(encodeScaleCompactInt(numInputs))
        htlcSecrets.forEach { secret ->
            if (secret == null) {
                tailOut.write(0x00)
            } else {
                tailOut.write(0x01)
                tailOut.write(secret)
            }
        }
        tailOut.write(additionalInfoBytes)
        val tailBytes = tailOut.toByteArray()

        val utxosVecEnd = ptxBytes.size - tailBytes.size
        require(utxosVecEnd > witnessesEnd) {
            "PartiallySignedTransaction suffix mismatch while locating input_utxos."
        }
        require(ptxBytes.copyOfRange(utxosVecEnd, ptxBytes.size).contentEquals(tailBytes)) {
            "PartiallySignedTransaction trailing metadata failed exact binary verification."
        }

        val utxosVecBytes = ptxBytes.copyOfRange(witnessesEnd, utxosVecEnd)
        val (utxoCount, afterUtxoLen) = readScaleCompactInt(utxosVecBytes, 0)
        require(utxoCount == numInputs) {
            "input_utxos length ($utxoCount) does not match input count ($numInputs)."
        }

        require(numInputs == 1) {
            "Cold decommission transaction must contain exactly 1 stake pool input; found $numInputs."
        }
        require(afterUtxoLen < utxosVecBytes.size) { "Truncated input_utxos entry." }
        require((utxosVecBytes[afterUtxoLen].toInt() and 0xFF) == 0x01) {
            "Cold decommission input_utxos[0] must be a present (Some) stake pool UTXO; Account/None inputs are forbidden."
        }
        val inputUtxos: List<ByteArray?> = listOf(utxosVecBytes.copyOfRange(afterUtxoLen + 1, utxosVecBytes.size))

        // Mandatory cryptographic round-trip check: prove exact byte-for-byte identity with Rust
        val roundTrip = encodePartiallySignedTransaction(
            transaction = txBytes,
            signatures = List(numInputs) { null },
            inputUtxos = inputUtxos,
            inputDestinations = inputDestinations,
            htlcSecrets = htlcSecrets,
            additionalInfo = txAdditionalInfo,
            network = MAINNET
        )
        require(roundTrip.contentEquals(ptxBytes)) {
            "PartiallySignedTransaction binary round-trip verification failed."
        }

        val summary = DecodedColdDecommissionRequest(
            txId = txId,
            numInputs = numInputs,
            poolId = detectedPoolId,
            stakerBalanceAtoms = stakerBalanceAtoms,
            requiredSignerAddresses = inputDestinations.filterNotNull(),
            outputs = parsedOutputs,
            totalCoinOutAtoms = totalCoinOut,
            impliedFeeAtoms = validated.impliedFeeAtoms
        )
        return ParsedPartiallySignedDecommission(
            ptxBytes = ptxBytes,
            txBytes = txBytes,
            inputUtxos = inputUtxos,
            inputDestinations = inputDestinations,
            htlcSecrets = htlcSecrets,
            additionalInfo = txAdditionalInfo,
            summary = summary
        )
    }

    internal data class ValidatedColdDecommissionJson(
        val numInputs: Int,
        val inputDestinations: List<String?>,
        val htlcSecrets: List<ByteArray?>,
        val poolInfoEntries: List<PoolAdditionalInfoEntry>,
        val poolId: String,
        val stakerBalanceAtoms: BigInteger?,
        val outputs: List<DecodedColdDecommissionOutput>,
        val totalCoinOutAtoms: BigInteger,
        val impliedFeeAtoms: BigInteger
    )

    internal fun validateDecodedColdDecommissionJson(
        topJson: JSONObject,
        expectedPoolId: String = "",
        expectedDestinationAddress: String = "",
        expectedDestinationAddresses: Set<String> = emptySet()
    ): ValidatedColdDecommissionJson {
        val root = topJson.optJSONObject("V1") ?: topJson

        val destinationsArr = root.optJSONArray("destinations")
            ?: throw IllegalArgumentException("Decoded PartiallySignedTransaction missing destinations array.")
        val numInputs = destinationsArr.length()
        require(numInputs == 1) {
            "Cold decommission PartiallySignedTransaction must contain exactly 1 stake pool input; found $numInputs."
        }

        val inputDestinations = ArrayList<String?>(numInputs)
        for (i in 0 until numInputs) {
            inputDestinations.add(extractAddressString(destinationsArr.opt(i)))
        }
        val singleSignerDest = inputDestinations[0]?.trim().orEmpty()
        require(singleSignerDest.startsWith("mtc1", ignoreCase = true)) {
            "Cold decommission input #0 must specify a valid Mainnet mtc1... signer destination."
        }

        val htlcSecretsArr = root.optJSONArray("htlc_secrets")
        require(htlcSecretsArr == null || htlcSecretsArr.length() == numInputs) {
            "Decoded htlc_secrets length does not match input count ($numInputs)."
        }
        val htlcSecrets = ArrayList<ByteArray?>(numInputs)
        for (i in 0 until numInputs) {
            val rawSecret = htlcSecretsArr?.opt(i)
            require(rawSecret == null || rawSecret === JSONObject.NULL) {
                "Non-null htlc_secrets entry is forbidden in a cold decommission transaction."
            }
            htlcSecrets.add(null)
        }

        // Core v1.5.0 PSBT per-input vector length consistency validation: when witnesses/signatures
        // are present in decoded PTX JSON, their length MUST equal numInputs and all entries must be unsigned (null).
        val witnessesArr = root.optJSONArray("witnesses") ?: root.optJSONArray("signatures")
        if (witnessesArr != null) {
            require(witnessesArr.length() == numInputs) {
                "Decoded witnesses length (${witnessesArr.length()}) does not match input count ($numInputs)."
            }
            for (i in 0 until witnessesArr.length()) {
                val rawWitness = witnessesArr.opt(i)
                require(rawWitness == null || rawWitness === JSONObject.NULL) {
                    "Input #$i already carries a witness; expected an unsigned cold decommission PSBT."
                }
            }
        }

        val additionalInfoJson = root.optJSONObject("additional_info") ?: JSONObject()
        val orderInfoJson = additionalInfoJson.optJSONObject("order_info")
        require(orderInfoJson == null || orderInfoJson.length() == 0) {
            "Unexpected DEX order_info found inside pool decommission request; rejected for safety."
        }

        val poolInfoEntries = ArrayList<PoolAdditionalInfoEntry>()
        var detectedPoolId = ""
        var stakerBalanceAtoms: BigInteger? = null
        val poolInfoJson = additionalInfoJson.optJSONObject("pool_info")
        if (poolInfoJson != null) {
            val keys = poolInfoJson.keys()
            while (keys.hasNext()) {
                val poolIdKey = keys.next().trim()
                val infoObj = poolInfoJson.optJSONObject(poolIdKey)
                    ?: throw IllegalArgumentException("Malformed pool_info entry for $poolIdKey.")
                val balAtoms = extractAtomsBigInteger(infoObj.opt("staker_balance"))
                    ?: throw IllegalArgumentException("Missing staker_balance atoms for pool $poolIdKey.")
                require(balAtoms > BigInteger.ZERO) {
                    "Pool $poolIdKey staker_balance must be strictly positive."
                }
                poolInfoEntries.add(
                    PoolAdditionalInfoEntry(
                        id = poolIdKey,
                        stakerBalance = balAtoms.toString()
                    )
                )
                detectedPoolId = poolIdKey
                stakerBalanceAtoms = balAtoms
            }
        }

        require(poolInfoEntries.size == 1) {
            "Cold decommission request must contain exactly 1 pool_info entry; found ${poolInfoEntries.size}."
        }
        require(detectedPoolId.isNotBlank() && detectedPoolId.startsWith("mpool1", ignoreCase = true)) {
            "Cold decommission request is missing a valid Mainnet mpool1... pool ID."
        }
        val verifiedStakerBalance = stakerBalanceAtoms
            ?: throw IllegalArgumentException("Cold decommission request is missing valid staker_balance atoms.")

        // Verify input_utxos spends ONLY a single non-null stake pool UTXO (CreateStakePool / ProduceBlockFromStake)
        // so the Cold Decommission Vault can never be tricked into draining liquid Transfer UTXOs or piggybacking Account commands.
        val utxosJson = root.optJSONArray("input_utxos")
            ?: throw IllegalArgumentException("Decoded PartiallySignedTransaction missing input_utxos array.")
        require(utxosJson.length() == 1) {
            "Decoded input_utxos length (${utxosJson.length()}) must be exactly 1."
        }
        val rawPoolUtxo = utxosJson.opt(0)
        require(rawPoolUtxo != null && rawPoolUtxo !== JSONObject.NULL && isStakePoolUtxoJson(rawPoolUtxo)) {
            "Cold decommission input #0 must be a non-null CreateStakePool/ProduceBlockFromStake UTXO; rejected for safety."
        }

        val txObj = root.optJSONObject("tx")?.let { it.optJSONObject("V1") ?: it }
            ?: throw IllegalArgumentException("Decoded PartiallySignedTransaction missing tx body.")
        val txInputsArr = txObj.optJSONArray("inputs")
        if (txInputsArr != null) {
            require(txInputsArr.length() == 1) {
                "Decoded tx.inputs length (${txInputsArr.length()}) must be exactly 1."
            }
            val txInput0 = txInputsArr.opt(0)
            require(!isAccountOrCommandInputJson(txInput0)) {
                "Piggybacked Account / AccountCommand tx input is forbidden in a cold decommission transaction."
            }
        }
        val outputsArr = txObj.optJSONArray("outputs")
            ?: throw IllegalArgumentException("Decoded transaction missing outputs array.")
        require(outputsArr.length() == 1) {
            "Cold decommission transaction must contain exactly 1 LockThenTransfer Coin output; found ${outputsArr.length()}."
        }

        val outItem = outputsArr.opt(0)
            ?: throw IllegalArgumentException("Null output at index 0 in cold decommission transaction.")
        val parsedOut = parseDecodedDecommissionOutput(outItem)
        val parsedOutputs = listOf(parsedOut)
        val totalCoinOut = parsedOut.amountAtoms

        // Enforce strict ForBlockCount timelock upper bound (<= 2 * 7,200 = 14,400 blocks)
        val lockBlocks = parsedOut.lockBlockCount
        require(lockBlocks != null && lockBlocks in 1L..MAX_COLD_DECOMMISSION_LOCK_BLOCKS) {
            "Safety abort: cold decommission output timelock (${parsedOut.lockSummary}) must be ForBlockCount within 1..$MAX_COLD_DECOMMISSION_LOCK_BLOCKS blocks."
        }

        // Enforce strict implied fee bounds to prevent 1-atom fee-drain attacks
        val impliedFeeAtoms = verifiedStakerBalance.subtract(totalCoinOut)
        require(impliedFeeAtoms > BigInteger.ZERO) {
            "Safety abort: cold decommission output ($totalCoinOut atoms) must be strictly less than staker_balance ($verifiedStakerBalance atoms) to pay a valid network fee."
        }
        require(impliedFeeAtoms <= MAX_COLD_DECOMMISSION_FEE_ATOMS) {
            "Safety abort: implied cold decommission fee ($impliedFeeAtoms atoms) exceeds safe maximum ($MAX_COLD_DECOMMISSION_FEE_ATOMS atoms / 10 ML). Refusing potential fee-drain transaction."
        }

        val cleanExpectedPoolId = expectedPoolId.trim()
        if (cleanExpectedPoolId.isNotEmpty()) {
            require(detectedPoolId.equals(cleanExpectedPoolId, ignoreCase = true)) {
                "Safety abort: decoded pool ID ($detectedPoolId) does not match expected pool $cleanExpectedPoolId."
            }
        }
        val cleanExpectedDest = expectedDestinationAddress.trim()
        if (cleanExpectedDest.isNotEmpty()) {
            require(parsedOut.destinationAddress.equals(cleanExpectedDest, ignoreCase = true)) {
                "Safety abort: decoded cold-decommission output (${parsedOut.destinationAddress}) does not match expected Cold Vault destination $cleanExpectedDest."
            }
        }
        if (expectedDestinationAddresses.isNotEmpty()) {
            val allowedLower = expectedDestinationAddresses.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
            require(parsedOut.destinationAddress.trim().lowercase() in allowedLower) {
                "Safety abort: decoded cold-decommission output (${parsedOut.destinationAddress}) does not belong to the phone's Cold Decommission Vault."
            }
        }

        return ValidatedColdDecommissionJson(
            numInputs = numInputs,
            inputDestinations = inputDestinations,
            htlcSecrets = htlcSecrets,
            poolInfoEntries = poolInfoEntries,
            poolId = detectedPoolId,
            stakerBalanceAtoms = verifiedStakerBalance,
            outputs = parsedOutputs,
            totalCoinOutAtoms = totalCoinOut,
            impliedFeeAtoms = impliedFeeAtoms
        )
    }

    private fun isAccountOrCommandInputJson(raw: Any?): Boolean {
        if (raw !is JSONObject) return false
        val forbiddenKeys = setOf(
            "Account",
            "AccountCommand",
            "OrderAccountCommand",
            "WithdrawFromDelegation",
            "FillOrder",
            "ConcludeOrder",
            "FreezeOrder",
            "MintTokens",
            "UnmintTokens",
            "LockTokenSupply",
            "ChangeTokenAuthority",
            "ChangeTokenMetadataUri",
            "FreezeToken",
            "UnfreezeToken"
        )
        val keys = raw.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (forbiddenKeys.any { it.equals(key, ignoreCase = true) }) return true
            val v = raw.opt(key)
            if (v is String && forbiddenKeys.any { it.equals(v.trim(), ignoreCase = true) }) return true
            if (v is JSONObject && isAccountOrCommandInputJson(v)) return true
        }
        return false
    }

    private fun isStakePoolUtxoJson(raw: Any?): Boolean {
        if (raw !is JSONObject) return false
        if (raw.has("CreateStakePool") || raw.has("ProduceBlockFromStake")) return true
        val typeStr = raw.optString("type", "").trim()
        if (typeStr.equals("CreateStakePool", ignoreCase = true) ||
            typeStr.equals("ProduceBlockFromStake", ignoreCase = true)
        ) {
            return true
        }
        val nested = raw.optJSONObject("V1") ?: raw.optJSONObject("utxo")
        return nested != null && isStakePoolUtxoJson(nested)
    }

    private fun extractCoinOnlyAtomsBigInteger(rawValue: Any?): BigInteger? {
        if (rawValue !is JSONObject) return null
        if (rawValue.has("TokenV1") || rawValue.has("Token") || rawValue.has("token_id")) {
            throw IllegalArgumentException("Token outputs are forbidden in cold decommission transactions; only native ML Coin is allowed.")
        }
        val valType = rawValue.optString("type", "").trim()
        if (valType.isNotEmpty() && !valType.equals("Coin", ignoreCase = true)) {
            throw IllegalArgumentException("Unsupported output asset type '$valType' in cold decommission transaction; only native ML Coin is allowed.")
        }
        if (rawValue.has("Coin")) {
            return extractAtomsBigInteger(rawValue.opt("Coin"))
        }
        if (valType.equals("Coin", ignoreCase = true)) {
            return extractAtomsBigInteger(rawValue.opt("amount") ?: rawValue.opt("atoms") ?: rawValue.opt("content"))
        }
        return null
    }

    internal fun parseDecodedDecommissionOutput(raw: Any): DecodedColdDecommissionOutput {
        if (raw is JSONObject) {
            val lttArr = raw.optJSONArray("LockThenTransfer")
            if (lttArr != null && lttArr.length() >= 3) {
                val atoms = extractCoinOnlyAtomsBigInteger(lttArr.opt(0))
                    ?: throw IllegalArgumentException("Cold decommission LockThenTransfer output must carry a valid native ML Coin amount.")
                val dest = extractAddressString(lttArr.opt(1)).orEmpty()
                require(dest.startsWith("mtc1", ignoreCase = true) && atoms > BigInteger.ZERO) {
                    "Cold decommission LockThenTransfer output must have a positive ML Coin amount and valid mtc1... destination."
                }
                val (lockBlocks, lockLabel) = extractOutputTimeLock(lttArr.opt(2))
                return DecodedColdDecommissionOutput(
                    destinationAddress = dest,
                    amountAtoms = atoms,
                    lockBlockCount = lockBlocks,
                    lockSummary = lockLabel,
                    outputType = "LockThenTransfer"
                )
            }
            val typeStr = raw.optString("type", "").ifBlank { raw.keys().asSequence().firstOrNull().orEmpty() }.trim()
            if (typeStr.equals("LockThenTransfer", ignoreCase = true)) {
                val dest = extractAddressString(raw.opt("destination")).orEmpty()
                val rawVal = raw.opt("value") ?: raw.opt("amount")
                val atoms = extractCoinOnlyAtomsBigInteger(rawVal)
                    ?: throw IllegalArgumentException("Cold decommission LockThenTransfer output must carry a valid native ML Coin amount.")
                require(dest.startsWith("mtc1", ignoreCase = true) && atoms > BigInteger.ZERO) {
                    "Cold decommission LockThenTransfer output must have a positive ML Coin amount and valid mtc1... destination."
                }
                val (lockBlocks, lockLabel) = extractOutputTimeLock(raw.opt("lock") ?: raw.opt("timelock"))
                return DecodedColdDecommissionOutput(
                    destinationAddress = dest,
                    amountAtoms = atoms,
                    lockBlockCount = lockBlocks,
                    lockSummary = lockLabel,
                    outputType = "LockThenTransfer"
                )
            }
            throw IllegalArgumentException(
                "Unsupported output type '${typeStr.ifBlank { "Unknown" }}' in cold decommission transaction; only LockThenTransfer Coin outputs are allowed."
            )
        }
        throw IllegalArgumentException("Malformed output in cold decommission transaction; only LockThenTransfer Coin outputs are allowed.")
    }

    private fun extractOutputTimeLock(raw: Any?): Pair<Long?, String> {
        if (raw == null || raw === JSONObject.NULL) return null to "No timelock"
        if (raw is JSONObject) {
            if (raw.has("ForBlockCount")) {
                val blocks = raw.optLong("ForBlockCount", -1L)
                if (blocks > 0L) {
                    val approxDays = blocks / 720.0
                    return blocks to String.format(java.util.Locale.US, "%,d blocks (~%.1f days)", blocks, approxDays)
                }
            }
            if (raw.has("UntilHeight")) {
                val h = raw.optLong("UntilHeight", -1L)
                if (h > 0L) return null to "Until block #${String.format(java.util.Locale.US, "%,d", h)}"
            }
            if (raw.has("ForSeconds")) {
                val s = raw.optLong("ForSeconds", -1L)
                if (s > 0L) return null to "For ${String.format(java.util.Locale.US, "%,d", s)}s"
            }
            if (raw.has("UntilTime")) {
                val t = raw.optLong("UntilTime", -1L)
                if (t > 0L) return null to "Until ${MintlayerHtlcSwapEngine.formatRfc3339UtcTimestamp(t)}"
            }
            val type = raw.optString("type", "")
            val content = raw.optLong("content", -1L)
            if (type.equals("ForBlockCount", ignoreCase = true) && content > 0L) {
                val approxDays = content / 720.0
                return content to String.format(java.util.Locale.US, "%,d blocks (~%.1f days)", content, approxDays)
            }
        }
        return null to raw.toString()
    }

    private fun extractAtomsBigInteger(raw: Any?): BigInteger? {
        if (raw == null || raw === JSONObject.NULL) return null
        return when (raw) {
            is BigInteger -> raw
            is Number -> BigInteger.valueOf(raw.toLong())
            is String -> raw.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.let { BigInteger(it) }
            is JSONObject -> {
                raw.opt("atoms")?.let { extractAtomsBigInteger(it) }
                    ?: raw.opt("Coin")?.let { extractAtomsBigInteger(it) }
                    ?: raw.opt("amount")?.let { extractAtomsBigInteger(it) }
                    ?: raw.opt("content")?.let { extractAtomsBigInteger(it) }
            }
            else -> null
        }
    }

    private fun extractAddressString(raw: Any?): String? {
        if (raw == null || raw === JSONObject.NULL) return null
        return when (raw) {
            is String -> raw.trim().takeIf { it.isNotEmpty() }
            is JSONObject -> {
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val found = extractAddressString(raw.opt(keys.next()))
                    if (!found.isNullOrBlank()) return found
                }
                null
            }
            else -> null
        }
    }

    private fun findBech32PrefixInJson(raw: Any?, prefix: String): String? {
        if (raw == null || raw === JSONObject.NULL) return null
        return when (raw) {
            is String -> raw.trim().takeIf { it.startsWith(prefix, ignoreCase = true) }
            is JSONObject -> {
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key.startsWith(prefix, ignoreCase = true)) return key
                    val found = findBech32PrefixInJson(raw.opt(key), prefix)
                    if (found != null) return found
                }
                null
            }
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    val found = findBech32PrefixInJson(raw.opt(i), prefix)
                    if (found != null) return found
                }
                null
            }
            else -> null
        }
    }

    private fun readScaleCompactInt(bytes: ByteArray, offset: Int): Pair<Int, Int> {
        require(offset < bytes.size) { "Unexpected EOF reading SCALE compact integer." }
        val b0 = bytes[offset].toInt() and 0xFF
        return when (b0 and 0b11) {
            0 -> (b0 ushr 2) to (offset + 1)
            1 -> {
                require(offset + 1 < bytes.size) { "Truncated 2-byte SCALE compact integer." }
                val b1 = bytes[offset + 1].toInt() and 0xFF
                (((b0 or (b1 shl 8)) ushr 2)) to (offset + 2)
            }
            2 -> {
                require(offset + 3 < bytes.size) { "Truncated 4-byte SCALE compact integer." }
                val b1 = bytes[offset + 1].toInt() and 0xFF
                val b2 = bytes[offset + 2].toInt() and 0xFF
                val b3 = bytes[offset + 3].toInt() and 0xFF
                (((b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)) ushr 2)) to (offset + 4)
            }
            else -> throw IllegalArgumentException("Unsupported big-integer SCALE compact mode in vector length.")
        }
    }

    private fun encodeScaleCompactInt(value: Int): ByteArray {
        require(value >= 0) { "SCALE compact length cannot be negative." }
        return when {
            value < 64 -> byteArrayOf((value shl 2).toByte())
            value < 16_384 -> {
                val v = (value shl 2) or 0b01
                byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())
            }
            else -> {
                val v = (value shl 2) or 0b10
                byteArrayOf(
                    (v and 0xFF).toByte(),
                    ((v ushr 8) and 0xFF).toByte(),
                    ((v ushr 16) and 0xFF).toByte(),
                    ((v ushr 24) and 0xFF).toByte()
                )
            }
        }
    }

    private fun encodeOrderInput(
        orderInput: OrderActionInputSpec,
        inclusionBlockHeight: Long
    ): Pair<ByteArray, String> = when (orderInput) {
        is OrderActionInputSpec.FillOrder -> {
            val encoded = encodeInputForFillOrder(
                orderId = orderInput.orderId,
                fillAmount = orderInput.fillAmountInAskAtoms.toString(),
                destination = orderInput.destinationAddress,
                nonce = orderInput.nonce.coerceAtLeast(0L).toULong(),
                currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                network = MAINNET
            )
            encoded to orderInput.destinationAddress
        }
        is OrderActionInputSpec.ConcludeOrder -> {
            val encoded = encodeInputForConcludeOrder(
                orderId = orderInput.orderId,
                nonce = orderInput.nonce.coerceAtLeast(0L).toULong(),
                currentBlockHeight = inclusionBlockHeight.coerceAtLeast(1L).toULong(),
                network = MAINNET
            )
            encoded to orderInput.concludeAddress
        }
    }

    private fun toBindingsOrderInfo(spec: OrderAdditionalInfoSpec): OrderAdditionalInfoEntry {
        val initAsked = if (spec.initiallyAskedTokenId.isNullOrBlank()) {
            SimpleCurrencyAmount.Coins(spec.initiallyAskedAtoms.toString())
        } else {
            SimpleCurrencyAmount.TokenAmount(spec.initiallyAskedTokenId, spec.initiallyAskedAtoms.toString())
        }
        val initGiven = if (spec.initiallyGivenTokenId.isNullOrBlank()) {
            SimpleCurrencyAmount.Coins(spec.initiallyGivenAtoms.toString())
        } else {
            SimpleCurrencyAmount.TokenAmount(spec.initiallyGivenTokenId, spec.initiallyGivenAtoms.toString())
        }
        return OrderAdditionalInfoEntry(
            id = spec.orderId,
            initiallyAsked = initAsked,
            initiallyGiven = initGiven,
            askBalance = spec.askBalanceAtoms.toString(),
            giveBalance = spec.giveBalanceAtoms.toString()
        )
    }

    private fun encodeHtlcOutpointInput(spec: HtlcSpendInputSpec): ByteArray {
        require(spec.outputIndex >= 0) { "HTLC output index must be non-negative (got ${spec.outputIndex})." }
        val idBytes = hexToBytes(spec.sourceIdHex)
        require(idBytes.size == 32) { "Expected 32-byte HTLC source tx id, got ${idBytes.size} bytes" }
        val sourceId = if (spec.isBlockReward) SourceId.BLOCK_REWARD else SourceId.TRANSACTION
        val encodedSource = encodeOutpointSourceId(idBytes, sourceId)
        return encodeInputForUtxo(encodedSource, spec.outputIndex.toUInt())
    }

    private fun encodeSpendableInput(spec: SpendableUtxoInputSpec): ByteArray {
        require(spec.outputIndex >= 0) { "UTXO output index must be non-negative (got ${spec.outputIndex})." }
        val idBytes = hexToBytes(spec.sourceIdHex)
        require(idBytes.size == 32) { "Expected 32-byte source tx/block id, got ${idBytes.size} bytes" }
        val sourceId = if (spec.isBlockReward) SourceId.BLOCK_REWARD else SourceId.TRANSACTION
        val encodedSource = encodeOutpointSourceId(idBytes, sourceId)
        return encodeInputForUtxo(encodedSource, spec.outputIndex.toUInt())
    }

    /**
     * Enforces Mintlayer Core v1.5.x consensus & wallet payment safeguards prior to SCALE encoding
     * or transaction signing across Send, DEX, Staking, HTLC, and Bridge flows:
     *  - Core v1.5.0 (Mainnet Block #806,500): `ZeroTokenTransferForbidden` & positive output amounts.
     *  - Core v1.5.2 (`WalletError::ScriptHashPaymentUnsupported`): refuses ordinary `Transfer` /
     *    `LockThenTransfer` payments to unspendable `Destination::ScriptHash` (`mstc1...` / `mshc1...`).
     */
    internal fun validateOutputsForConsensusV150(outputs: List<TransferOutputSpec>) {
        for (spec in outputs) {
            when (spec) {
                is TransferOutputSpec.TokenTransfer -> {
                    require(spec.tokenId.trim().isNotEmpty()) {
                        "TokenTransfer output requires a valid MLS-01 token ID."
                    }
                    require(spec.amountAtoms > BigInteger.ZERO) {
                        "Zero-amount token transfer is forbidden under Mintlayer Core v1.5+ consensus (ZeroTokenTransferForbidden)."
                    }
                    require(!com.example.data.model.MintlayerBech32mCodec.isScriptHashAddress(spec.destinationAddress)) {
                        "Wallet payments to script-hash destinations (mstc1.../mshc1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                    }
                }
                is TransferOutputSpec.CoinTransfer -> {
                    require(spec.amountAtoms > BigInteger.ZERO) {
                        "CoinTransfer output amount must be strictly positive."
                    }
                    require(!com.example.data.model.MintlayerBech32mCodec.isScriptHashAddress(spec.destinationAddress)) {
                        "Wallet payments to script-hash destinations (mstc1.../mshc1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                    }
                }
                is TransferOutputSpec.DelegateStaking -> {
                    require(spec.amountAtoms > BigInteger.ZERO) {
                        "DelegateStaking output amount must be strictly positive."
                    }
                }
                is TransferOutputSpec.LockThenTransferCoins -> {
                    require(spec.amountAtoms > BigInteger.ZERO) {
                        "LockThenTransfer output amount must be strictly positive."
                    }
                    require(!com.example.data.model.MintlayerBech32mCodec.isScriptHashAddress(spec.destinationAddress)) {
                        "Wallet payments to script-hash destinations (mstc1.../mshc1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                    }
                }
                is TransferOutputSpec.CreateOrder -> {
                    require(spec.giveAmountAtoms > BigInteger.ZERO) {
                        "CreateOrder give amount must be strictly positive (ZeroTokenTransferForbidden)."
                    }
                    require(spec.askAmountAtoms > BigInteger.ZERO) {
                        "CreateOrder ask amount must be strictly positive (ZeroTokenTransferForbidden)."
                    }
                    require(!com.example.data.model.MintlayerBech32mCodec.isScriptHashAddress(spec.concludeAddress)) {
                        "CreateOrder conclude destination cannot be an unspendable script-hash address (mstc1.../mshc1...)."
                    }
                }
                is TransferOutputSpec.HtlcLock -> {
                    require(spec.amountAtoms > BigInteger.ZERO) {
                        "HTLC lock output amount must be strictly positive (ZeroTokenTransferForbidden)."
                    }
                    require(
                        !com.example.data.model.MintlayerBech32mCodec.isScriptHashAddress(spec.spendAddress) &&
                            !com.example.data.model.MintlayerBech32mCodec.isScriptHashAddress(spec.refundAddress)
                    ) {
                        "HTLC spend/refund destinations cannot be unspendable script-hash addresses (mstc1.../mshc1...)."
                    }
                }
                is TransferOutputSpec.CreateDelegation -> {
                    require(!com.example.data.model.MintlayerBech32mCodec.isScriptHashAddress(spec.ownerAddress)) {
                        "CreateDelegation owner destination cannot be an unspendable script-hash address (mstc1.../mshc1...)."
                    }
                }
            }
        }
    }

    private fun encodeTransferOutput(spec: TransferOutputSpec): ByteArray {
        validateOutputsForConsensusV150(listOf(spec))
        return when (spec) {
            is TransferOutputSpec.CoinTransfer -> encodeOutputTransfer(
                amount = spec.amountAtoms.toString(),
                address = spec.destinationAddress,
                network = MAINNET
            )
            is TransferOutputSpec.TokenTransfer -> encodeOutputTokenTransfer(
                amount = spec.amountAtoms.toString(),
                address = spec.destinationAddress,
                tokenId = spec.tokenId,
                network = MAINNET
            )
            is TransferOutputSpec.CreateDelegation -> encodeOutputCreateDelegation(
                poolId = spec.poolId,
                ownerAddress = spec.ownerAddress,
                network = MAINNET
            )
            is TransferOutputSpec.DelegateStaking -> encodeOutputDelegateStaking(
                amount = spec.amountAtoms.toString(),
                delegationId = spec.delegationId,
                network = MAINNET
            )
            is TransferOutputSpec.LockThenTransferCoins -> encodeOutputLockThenTransfer(
                amount = spec.amountAtoms.toString(),
                address = spec.destinationAddress,
                lock = encodeLockForBlockCount(spec.lockBlockCount.coerceAtLeast(1L).toULong()),
                network = MAINNET
            )
            is TransferOutputSpec.CreateOrder -> encodeCreateOrderOutput(
                askAmount = spec.askAmountAtoms.toString(),
                askTokenId = spec.askTokenId?.takeIf { it.isNotBlank() },
                giveAmount = spec.giveAmountAtoms.toString(),
                giveTokenId = spec.giveTokenId?.takeIf { it.isNotBlank() },
                concludeAddress = spec.concludeAddress,
                network = MAINNET
            )
            is TransferOutputSpec.HtlcLock -> encodeOutputHtlc(
                amount = spec.amountAtoms.toString(),
                tokenId = spec.tokenId?.takeIf { it.isNotBlank() },
                secretHash = normalizeHex40(spec.secretHashHex, "HTLC secret hash (20-byte HASH160)"),
                spendAddress = spec.spendAddress,
                refundAddress = spec.refundAddress,
                refundTimelock = encodeLockForBlockCount(spec.refundTimelockBlocks.coerceAtLeast(1L).toULong()),
                network = MAINNET
            )
        }
    }

    internal fun requireHtlcLockValue(
        lockKind: SpendableLockEncodingKind,
        lockValue: Long?
    ): Long {
        require(lockKind != SpendableLockEncodingKind.NONE) {
            "HTLC refund timelock kind cannot be NONE; refusing to build or sign with an unknown lock."
        }
        require(lockValue != null && lockValue > 0L) {
            "HTLC refund timelock value is missing or non-positive ($lockValue); refusing to fabricate a default timelock."
        }
        return lockValue
    }

    private fun encodeHtlcRefundTimelock(
        lockKind: SpendableLockEncodingKind,
        lockValue: Long?
    ): ByteArray {
        val validLockValue = requireHtlcLockValue(lockKind, lockValue)
        return when (lockKind) {
            SpendableLockEncodingKind.FOR_BLOCK_COUNT ->
                encodeLockForBlockCount(validLockValue.toULong())
            SpendableLockEncodingKind.UNTIL_HEIGHT ->
                encodeLockUntilHeight(validLockValue.toULong())
            SpendableLockEncodingKind.FOR_SECONDS ->
                encodeLockForSeconds(validLockValue.toULong())
            SpendableLockEncodingKind.UNTIL_TIME ->
                encodeLockUntilTime(validLockValue.toULong())
            SpendableLockEncodingKind.NONE ->
                throw IllegalArgumentException("HTLC refund timelock kind cannot be NONE.")
        }
    }

    private fun encodePreviousSpentOutput(spec: SpendableUtxoInputSpec): ByteArray {
        require(!spec.isUntransferredIssueNft) {
            "Freshly minted (untransferred) IssueNft UTXOs require full on-chain NFT issuance metadata to compute a valid V1 sighash."
        }
        val lockBlob = when (spec.lockKind) {
            SpendableLockEncodingKind.NONE -> null
            SpendableLockEncodingKind.FOR_BLOCK_COUNT -> encodeLockForBlockCount(spec.lockValue.coerceAtLeast(0L).toULong())
            SpendableLockEncodingKind.UNTIL_HEIGHT -> encodeLockUntilHeight(spec.lockValue.coerceAtLeast(0L).toULong())
            SpendableLockEncodingKind.FOR_SECONDS -> encodeLockForSeconds(spec.lockValue.coerceAtLeast(0L).toULong())
            SpendableLockEncodingKind.UNTIL_TIME -> encodeLockUntilTime(spec.lockValue.coerceAtLeast(0L).toULong())
        }
        val cleanTokenId = spec.tokenId?.takeIf { it.isNotBlank() }
        return when {
            cleanTokenId != null && lockBlob != null -> encodeOutputTokenLockThenTransfer(
                amount = spec.tokenAtoms.toString(),
                address = spec.ownerAddress,
                tokenId = cleanTokenId,
                lock = lockBlob,
                network = MAINNET
            )
            cleanTokenId != null -> encodeOutputTokenTransfer(
                amount = spec.tokenAtoms.toString(),
                address = spec.ownerAddress,
                tokenId = cleanTokenId,
                network = MAINNET
            )
            lockBlob != null -> encodeOutputLockThenTransfer(
                amount = spec.coinAtoms.toString(),
                address = spec.ownerAddress,
                lock = lockBlob,
                network = MAINNET
            )
            else -> encodeOutputTransfer(
                amount = spec.coinAtoms.toString(),
                address = spec.ownerAddress,
                network = MAINNET
            )
        }
    }

    private const val MAX_COLD_DECOMMISSION_PTX_BYTES = 16_384
    private const val MAX_COLD_DECOMMISSION_TX_BYTES = 2_048
    private const val MAX_TX_BOUNDARY_FFI_PROBES = 64

    internal fun stripSingleHexPrefix(hex: String): String {
        val trimmed = hex.trim()
        return if (trimmed.length >= 2 && trimmed[0] == '0' && (trimmed[1] == 'x' || trimmed[1] == 'X')) {
            trimmed.substring(2)
        } else {
            trimmed
        }
    }

    internal fun normalizeHex40(hex: String, fieldLabel: String = "hex value"): String {
        val clean = stripSingleHexPrefix(hex).lowercase(java.util.Locale.US)
        require(clean.length == 40 && clean.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid $fieldLabel: expected 40 hexadecimal characters (20 bytes)."
        }
        return clean
    }

    internal fun normalizeHex64(hex: String, fieldLabel: String = "hex value"): String {
        val clean = stripSingleHexPrefix(hex).lowercase(java.util.Locale.US)
        require(clean.length == 64 && clean.all { it in '0'..'9' || it in 'a'..'f' }) {
            "Invalid $fieldLabel: expected 64 hexadecimal characters."
        }
        return clean
    }

    internal fun hexToBytes(hex: String): ByteArray {
        val clean = stripSingleHexPrefix(hex)
        require(clean.length % 2 == 0) { "Odd-length hex string: ${clean.length}" }
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(clean[i * 2], 16)
            val lo = Character.digit(clean[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "Invalid hex character at index ${i * 2}" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    internal fun ByteArray.toHexStringLower(): String {
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }
}
