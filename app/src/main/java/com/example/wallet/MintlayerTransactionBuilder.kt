package com.example.wallet

import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.remote.MintlayerApiV2Client
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class SendAssetRequest {
    data class NativeMl(val amountAtoms: BigInteger) : SendAssetRequest()
    data class Mls01TokenOrNft(
        val tokenId: String,
        val symbol: String,
        val decimals: Int,
        val amountAtoms: BigInteger,
        val isNft: Boolean = false
    ) : SendAssetRequest()
}

data class PreparedSendTransactionPlan(
    val recipientAddress: String,
    val changeAddress: String,
    val assetRequest: SendAssetRequest,
    val selectedInputs: List<SpendableUtxoInputSpec>,
    val outputs: List<TransferOutputSpec>,
    val estimatedSizeBytes: Long,
    val feeRateAtomsPerKb: BigInteger,
    val feeAtoms: BigInteger,
    val mlChangeAtoms: BigInteger,
    val tokenChangeAtoms: BigInteger = BigInteger.ZERO,
    val inclusionBlockHeight: Long,
    val accountId: String = ""
) {
    val feeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(feeAtoms)
    val mlChangeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(mlChangeAtoms)
}

data class BroadcastTransactionOutcome(
    val txId: String,
    val signedTxHex: String,
    val optimisticMempoolRecord: TransactionDetailRecord
)

/**
 * Non-custodial Mintlayer UTXO coin selector, dynamic fee estimator, biometric-gated signer,
 * and `/api/v2/transaction` broadcaster supporting Native ML, MLS-01 tokens, and NFTs.
 */
class MintlayerTransactionBuilder(
    private val cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
    private val apiClient: MintlayerApiV2Client? = null,
    val pendingSpentTracker: PendingSpentUtxoTracker = PendingSpentUtxoTracker()
) {

    /**
     * Phase 1 (Watch-Only, No Private Keys): selects spendable UTXOs, estimates encoded tx size
     * via `mintlayer-wallet-bindings`, computes fee using live `/api/v2/feerate`, and prepares
     * a human-readable [PreparedSendTransactionPlan] for user confirmation.
     */
    suspend fun prepareSendPlan(
        snapshot: NonCustodialWalletSnapshot,
        recipientAddress: String,
        assetRequest: SendAssetRequest,
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedSendTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanRecipient = recipientAddress.trim()
        val validation = MintlayerBech32mCodec.validate(cleanRecipient)
        val recipientHrp = validation.hrp.lowercase(java.util.Locale.US)
        if (recipientHrp in MintlayerBech32mCodec.SCRIPT_HASH_HRPS) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Payments to script-hash destinations (${recipientHrp}1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                )
            )
        }
        val validMainnetAddrHrp = recipientHrp in MintlayerBech32mCodec.SENDABLE_MAINNET_ADDRESS_HRPS
        if (!validation.isValidMainnet || !validMainnetAddrHrp) {
            val message = if (validation.isValidMainnet) {
                "Unsupported recipient prefix (${recipientHrp}1...). Recipient must be a valid spendable Mintlayer Mainnet address (mtc1..., mptc1..., or mmtc1...)."
            } else {
                validation.diagnosticMessage.ifBlank {
                    "Recipient must be a valid spendable Mintlayer Mainnet address (mtc1..., mptc1..., or mmtc1...)."
                }
            }
            return@withContext Result.failure(IllegalArgumentException(message))
        }

        val feeRateAtomsPerKb = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(inTopXMb = 1)
            ?: BigInteger("100000000000")

        val tipHeight = (snapshot.chainTipHeight.takeIf { it > 0L }
            ?: apiClient?.fetchChainTipHeight()
            ?: 810_000L)
        val inclusionHeight = tipHeight + 1L
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }

        val rawCoinUtxos = snapshot.spendableUtxos
            .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
        if (rawCoinUtxos.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No spendable ML UTXOs available to fund this transaction and network fee.")
            )
        }

        // P1-4: Exclude locally broadcast pending-spent ML/token outpoints until chain sync reconciles them.
        val unspentUtxos = pendingSpentTracker.filterUnspentMl(accountId, snapshot.spendableUtxos)
        val coinUtxos = unspentUtxos
            .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
            .sortedByDescending { it.coinAtoms }

        if (coinUtxos.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "All available ML UTXOs are already spent in a pending mempool transaction. Wait for confirmation or change output before sending again."
                )
            )
        }

        when (assetRequest) {
            is SendAssetRequest.NativeMl -> prepareNativeMlPlan(
                coinUtxos = coinUtxos,
                recipient = cleanRecipient,
                changeAddress = changeAddr,
                sendAtoms = assetRequest.amountAtoms,
                feeRateAtomsPerKb = feeRateAtomsPerKb,
                inclusionHeight = inclusionHeight,
                accountId = accountId
            )
            is SendAssetRequest.Mls01TokenOrNft -> prepareTokenOrNftPlan(
                allUtxos = unspentUtxos,
                coinUtxos = coinUtxos,
                recipient = cleanRecipient,
                changeAddress = changeAddr,
                request = assetRequest,
                feeRateAtomsPerKb = feeRateAtomsPerKb,
                inclusionHeight = inclusionHeight,
                accountId = accountId
            )
        }
    }

    private fun prepareNativeMlPlan(
        coinUtxos: List<SpendableUtxoInputSpec>,
        recipient: String,
        changeAddress: String,
        sendAtoms: BigInteger,
        feeRateAtomsPerKb: BigInteger,
        inclusionHeight: Long,
        accountId: String = ""
    ): Result<PreparedSendTransactionPlan> {
        if (sendAtoms <= BigInteger.ZERO) {
            return Result.failure(IllegalArgumentException("Amount to send must be greater than 0 ML."))
        }

        val selected = ArrayList<SpendableUtxoInputSpec>()
        var selectedSum = BigInteger.ZERO
        var feeAtoms = computeFeeAtoms(estimatedBytes = 350L, feeRateAtomsPerKb = feeRateAtomsPerKb)
        var estimatedBytes = 350L

        for (utxo in coinUtxos) {
            selected.add(utxo)
            selectedSum += utxo.coinAtoms
            if (selectedSum < sendAtoms) continue

            // Estimate exact encoded size with candidate change output
            val tentativeChange = (selectedSum - sendAtoms).max(BigInteger.ONE)
            val candidateOutputs = listOf(
                TransferOutputSpec.CoinTransfer(recipient, sendAtoms),
                TransferOutputSpec.CoinTransfer(changeAddress, tentativeChange)
            )
            estimatedBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(selected, candidateOutputs)
            }.getOrDefault((180L + selected.size * 120L + candidateOutputs.size * 48L))
            feeAtoms = computeFeeAtoms(estimatedBytes, feeRateAtomsPerKb)

            if (selectedSum >= sendAtoms + feeAtoms) {
                break
            }
        }

        if (selectedSum < sendAtoms + feeAtoms) {
            // Re-check exact no-change size if sweeping all spendable ML
            val sweepOutputs = listOf(TransferOutputSpec.CoinTransfer(recipient, sendAtoms))
            val sweepBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(selected, sweepOutputs)
            }.getOrDefault((180L + selected.size * 120L + 48L))
            val sweepFee = computeFeeAtoms(sweepBytes, feeRateAtomsPerKb)
            if (selectedSum < sendAtoms + sweepFee) {
                return Result.failure(
                    IllegalStateException(
                        "Insufficient spendable ML. Need ${formatMl(sendAtoms + sweepFee)} ML (incl. ${formatMl(sweepFee)} ML fee), available ${formatMl(selectedSum)} ML."
                    )
                )
            }
            estimatedBytes = sweepBytes
            feeAtoms = selectedSum - sendAtoms
        }

        val changeAtoms = selectedSum - sendAtoms - feeAtoms
        val finalOutputs = ArrayList<TransferOutputSpec>(2)
        finalOutputs.add(TransferOutputSpec.CoinTransfer(recipient, sendAtoms))
        if (changeAtoms > BigInteger.ZERO) {
            finalOutputs.add(TransferOutputSpec.CoinTransfer(changeAddress, changeAtoms))
        }

        return Result.success(
            PreparedSendTransactionPlan(
                recipientAddress = recipient,
                changeAddress = changeAddress,
                assetRequest = SendAssetRequest.NativeMl(sendAtoms),
                selectedInputs = selected,
                outputs = finalOutputs,
                estimatedSizeBytes = estimatedBytes,
                feeRateAtomsPerKb = feeRateAtomsPerKb,
                feeAtoms = feeAtoms,
                mlChangeAtoms = changeAtoms,
                inclusionBlockHeight = inclusionHeight,
                accountId = accountId
            )
        )
    }

    private fun prepareTokenOrNftPlan(
        allUtxos: List<SpendableUtxoInputSpec>,
        coinUtxos: List<SpendableUtxoInputSpec>,
        recipient: String,
        changeAddress: String,
        request: SendAssetRequest.Mls01TokenOrNft,
        feeRateAtomsPerKb: BigInteger,
        inclusionHeight: Long,
        accountId: String = ""
    ): Result<PreparedSendTransactionPlan> {
        if (request.amountAtoms <= BigInteger.ZERO) {
            return Result.failure(IllegalArgumentException("Token/NFT send amount must be greater than 0."))
        }

        val allMatchingTokenUtxos = allUtxos
            .filter { it.tokenId.equals(request.tokenId, ignoreCase = true) && it.tokenAtoms > BigInteger.ZERO }
        val tokenUtxos = allMatchingTokenUtxos
            .filter { !it.isUntransferredIssueNft }
            .sortedByDescending { it.tokenAtoms }

        val selectedTokens = ArrayList<SpendableUtxoInputSpec>()
        var tokenSum = BigInteger.ZERO
        for (tu in tokenUtxos) {
            selectedTokens.add(tu)
            tokenSum += tu.tokenAtoms
            if (tokenSum >= request.amountAtoms) break
        }
        if (tokenSum < request.amountAtoms) {
            if (allMatchingTokenUtxos.any { it.isUntransferredIssueNft }) {
                return Result.failure(
                    IllegalStateException(
                        "Freshly minted (untransferred) IssueNft UTXOs require the full raw on-chain NFT issuance metadata to compute a valid Mintlayer V1 sighash and are not yet supported for direct mobile spend. Transfer once via Mojito/CLI first."
                    )
                )
            }
            return Result.failure(
                IllegalStateException("Insufficient spendable ${request.symbol} balance.")
            )
        }
        val tokenChangeAtoms = tokenSum - request.amountAtoms

        // Select ML coin UTXOs strictly to cover the Mintlayer network fee
        val selectedCoins = ArrayList<SpendableUtxoInputSpec>()
        var coinSum = BigInteger.ZERO
        var estimatedBytes = 420L
        var feeAtoms = computeFeeAtoms(estimatedBytes, feeRateAtomsPerKb)

        for (cu in coinUtxos) {
            selectedCoins.add(cu)
            coinSum += cu.coinAtoms
            val candidateInputs = selectedTokens + selectedCoins
            val candidateOutputs = buildList {
                add(TransferOutputSpec.TokenTransfer(recipient, request.tokenId, request.amountAtoms))
                if (tokenChangeAtoms > BigInteger.ZERO) {
                    add(TransferOutputSpec.TokenTransfer(changeAddress, request.tokenId, tokenChangeAtoms))
                }
                add(TransferOutputSpec.CoinTransfer(changeAddress, coinSum.max(BigInteger.ONE)))
            }
            estimatedBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(candidateInputs, candidateOutputs)
            }.getOrDefault((220L + candidateInputs.size * 120L + candidateOutputs.size * 56L))
            feeAtoms = computeFeeAtoms(estimatedBytes, feeRateAtomsPerKb)
            if (coinSum >= feeAtoms) break
        }

        if (coinSum < feeAtoms) {
            // P3-7: Retry size/fee estimation without an ML change output when spending exact ML for fee
            // (adding a CoinTransfer change output can push size across a 1 KB boundary).
            val noMlChangeInputs = selectedTokens + selectedCoins
            val noMlChangeOutputs = buildList {
                add(TransferOutputSpec.TokenTransfer(recipient, request.tokenId, request.amountAtoms))
                if (tokenChangeAtoms > BigInteger.ZERO) {
                    add(TransferOutputSpec.TokenTransfer(changeAddress, request.tokenId, tokenChangeAtoms))
                }
            }
            val noMlChangeBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(noMlChangeInputs, noMlChangeOutputs)
            }.getOrDefault((220L + noMlChangeInputs.size * 120L + noMlChangeOutputs.size * 56L))
            val noMlChangeFee = computeFeeAtoms(noMlChangeBytes, feeRateAtomsPerKb)
            if (coinSum < noMlChangeFee) {
                return Result.failure(
                    IllegalStateException(
                        "Insufficient ML for network fee. Need ${formatMl(noMlChangeFee)} ML, available ${formatMl(coinSum)} ML."
                    )
                )
            }
            estimatedBytes = noMlChangeBytes
            // Omitting ML change means the full selected coinSum pays the network fee cleanly.
            feeAtoms = coinSum
        }

        val mlChangeAtoms = coinSum - feeAtoms
        val finalInputs = selectedTokens + selectedCoins
        val finalOutputs = buildList {
            add(TransferOutputSpec.TokenTransfer(recipient, request.tokenId, request.amountAtoms))
            if (tokenChangeAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.TokenTransfer(changeAddress, request.tokenId, tokenChangeAtoms))
            }
            if (mlChangeAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.CoinTransfer(changeAddress, mlChangeAtoms))
            }
        }

        return Result.success(
            PreparedSendTransactionPlan(
                recipientAddress = recipient,
                changeAddress = changeAddress,
                assetRequest = request,
                selectedInputs = finalInputs,
                outputs = finalOutputs,
                estimatedSizeBytes = estimatedBytes,
                feeRateAtomsPerKb = feeRateAtomsPerKb,
                feeAtoms = feeAtoms,
                mlChangeAtoms = mlChangeAtoms,
                tokenChangeAtoms = tokenChangeAtoms,
                inclusionBlockHeight = inclusionHeight,
                accountId = accountId
            )
        )
    }

    /**
     * Phase 2 (Post-Biometric Approval): transiently decrypts the Keystore-protected mnemonic,
     * signs every selected input via `mintlayer-wallet-bindings`, broadcasts via
     * `POST /api/v2/transaction`, and builds an immediate `MEMPOOL` transaction record.
     */
    suspend fun signAndBroadcast(
        vaultManager: WalletVaultManager,
        plan: PreparedSendTransactionPlan,
        unlockedCipher: Cipher? = null
    ): Result<BroadcastTransactionOutcome> = withContext(Dispatchers.IO) {
        val client = apiClient
            ?: return@withContext Result.failure(IllegalStateException("Mintlayer API v2 client not configured."))
        runCatching { NativeMintlayerCryptoEngine.validateOutputsForConsensusV150(plan.outputs) }
            .onFailure { return@withContext Result.failure(it) }

        val signedResult = vaultManager.withDecryptedSecret(
            expectedAccountId = plan.accountId.takeIf { it.isNotBlank() },
            unlockedCipher = unlockedCipher
        ) { mnemonic, passphrase ->
            cryptoEngine.buildAndSignTransfer(
                mnemonic = mnemonic,
                passphrase = passphrase,
                inputs = plan.selectedInputs,
                outputs = plan.outputs,
                inclusionBlockHeight = plan.inclusionBlockHeight
            )
        }.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val broadcastTxId = client.submitSignedTransaction(
            signedTxHex = signedResult.signedTxHex,
            expectedTxId = signedResult.txId
        )
            .getOrElse { err ->
                return@withContext Result.failure(err)
            }

        val effectiveTxId = broadcastTxId.ifBlank { signedResult.txId }.lowercase()
        // P1-4: Immediately mark broadcast ML/token inputs pending-spent so rapid consecutive sends
        // cannot collide on the same outpoints before API v2 reflects the mempool spend.
        pendingSpentTracker.markMlSpent(
            accountId = plan.accountId,
            inputs = plan.selectedInputs,
            spendingTxId = effectiveTxId
        )
        val nowMs = System.currentTimeMillis()
        val netMlDelta = when (val req = plan.assetRequest) {
            is SendAssetRequest.NativeMl -> -(req.amountAtoms + plan.feeAtoms)
            is SendAssetRequest.Mls01TokenOrNft -> -plan.feeAtoms
        }
        val tokenDeltas = when (val req = plan.assetRequest) {
            is SendAssetRequest.Mls01TokenOrNft -> listOf(
                WalletTxTokenDelta(
                    tokenId = req.tokenId,
                    symbol = req.symbol,
                    decimals = req.decimals,
                    netAtoms = -req.amountAtoms
                )
            )
            else -> emptyList()
        }
        val actionType = when (plan.assetRequest) {
            is SendAssetRequest.NativeMl -> WalletTxActionType.SENT
            is SendAssetRequest.Mls01TokenOrNft -> WalletTxActionType.TOKEN_TRANSFER
        }

        val optimisticRecord = TransactionDetailRecord(
            txId = effectiveTxId,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            blockHeight = null,
            blockId = null,
            timestampMs = nowMs,
            actionType = actionType,
            netMlDeltaAtoms = netMlDelta,
            feeAtoms = plan.feeAtoms,
            counterpartyPrimary = plan.recipientAddress,
            tokenDeltas = tokenDeltas,
            inputs = plan.selectedInputs.mapIndexed { idx, spec ->
                DecodedTxInputItem(
                    index = idx,
                    inputType = "UTXO",
                    sourceOutpoint = "${spec.sourceIdHex.take(12)}…:${spec.outputIndex}",
                    address = spec.ownerAddress,
                    isOwnDerivedAddress = true,
                    derivedPathLabel = "${spec.chainType.pathBranch}/${spec.keyIndex}",
                    coinAtoms = spec.coinAtoms,
                    tokenId = spec.tokenId,
                    tokenAtoms = spec.tokenAtoms
                )
            },
            outputs = plan.outputs.mapIndexed { idx, out ->
                when (out) {
                    is TransferOutputSpec.CoinTransfer -> DecodedTxOutputItem(
                        index = idx,
                        outputType = "Transfer",
                        address = out.destinationAddress,
                        isOwnDerivedAddress = out.destinationAddress.equals(plan.changeAddress, ignoreCase = true),
                        derivedPathLabel = if (out.destinationAddress.equals(plan.changeAddress, ignoreCase = true)) "1/change" else null,
                        coinAtoms = out.amountAtoms
                    )
                    is TransferOutputSpec.TokenTransfer -> DecodedTxOutputItem(
                        index = idx,
                        outputType = "TokenTransfer",
                        address = out.destinationAddress,
                        isOwnDerivedAddress = out.destinationAddress.equals(plan.changeAddress, ignoreCase = true),
                        derivedPathLabel = if (out.destinationAddress.equals(plan.changeAddress, ignoreCase = true)) "1/change" else null,
                        tokenId = out.tokenId,
                        tokenAtoms = out.amountAtoms
                    )
                    is TransferOutputSpec.CreateDelegation -> DecodedTxOutputItem(
                        index = idx,
                        outputType = "CreateDelegationId",
                        address = out.ownerAddress,
                        isOwnDerivedAddress = true,
                        poolId = out.poolId
                    )
                    is TransferOutputSpec.DelegateStaking -> DecodedTxOutputItem(
                        index = idx,
                        outputType = "DelegateStaking",
                        coinAtoms = out.amountAtoms,
                        delegationId = out.delegationId
                    )
                    is TransferOutputSpec.LockThenTransferCoins -> DecodedTxOutputItem(
                        index = idx,
                        outputType = "LockThenTransfer",
                        address = out.destinationAddress,
                        isOwnDerivedAddress = true,
                        coinAtoms = out.amountAtoms,
                        lockSummary = "Locked for ${out.lockBlockCount} blocks"
                    )
                    is TransferOutputSpec.CreateOrder -> DecodedTxOutputItem(
                        index = idx,
                        outputType = "CreateOrder",
                        address = out.concludeAddress,
                        isOwnDerivedAddress = true,
                        coinAtoms = if (out.giveTokenId.isNullOrBlank()) out.giveAmountAtoms else BigInteger.ZERO,
                        tokenId = out.giveTokenId,
                        tokenAtoms = if (!out.giveTokenId.isNullOrBlank()) out.giveAmountAtoms else BigInteger.ZERO
                    )
                    is TransferOutputSpec.HtlcLock -> DecodedTxOutputItem(
                        index = idx,
                        outputType = "Htlc",
                        address = out.spendAddress,
                        coinAtoms = if (out.tokenId.isNullOrBlank()) out.amountAtoms else BigInteger.ZERO,
                        tokenId = out.tokenId,
                        tokenAtoms = if (!out.tokenId.isNullOrBlank()) out.amountAtoms else BigInteger.ZERO,
                        lockSummary = "HTLC Refund Timelock: ${out.refundTimelockBlocks} blocks"
                    )
                }
            },
            memoOrNote = "Broadcast to Mintlayer Mainnet mempool — awaiting next block confirmation"
        )

        Result.success(
            BroadcastTransactionOutcome(
                txId = effectiveTxId,
                signedTxHex = signedResult.signedTxHex,
                optimisticMempoolRecord = optimisticRecord
            )
        )
    }

    companion object {
        private val THOUSAND = BigInteger.valueOf(1000L)

        fun computeFeeAtoms(estimatedBytes: Long, feeRateAtomsPerKb: BigInteger): BigInteger {
            val safeBytes = estimatedBytes.coerceAtLeast(100L)
            val kbCeil = (BigInteger.valueOf(safeBytes) + BigInteger.valueOf(999L)).divide(THOUSAND)
            return kbCeil.multiply(feeRateAtomsPerKb.max(BigInteger.ONE))
        }

        private const val MAX_BTC_SUPPLY_SATS = 2_100_000_000_000_000L

        /**
         * Strict, locale-independent decimal input parser protecting all fund-moving forms against:
         *  - European/LATAM comma decimal overpays (`"0,5"` -> 10x error if commas were stripped)
         *  - Scientific notation DoS (`"1e5000000"` causing Main-Thread BigInteger OOM/ANR)
         *  - Silent fractional truncation exceeding asset precision (`RoundingMode.UNNECESSARY`)
         */
        fun parseStrictDecimalInput(
            raw: String,
            maxDecimals: Int,
            maxLength: Int = 24
        ): Result<BigDecimal> {
            val clean = raw.trim()
            if (clean.isEmpty()) {
                return Result.failure(IllegalArgumentException("Enter an amount greater than 0."))
            }
            val safeMaxLen = maxLength.coerceIn(1, 64)
            if (clean.length > safeMaxLen) {
                return Result.failure(
                    IllegalArgumentException("Amount is too long (maximum $safeMaxLen characters).")
                )
            }
            if (clean.contains(',')) {
                return Result.failure(
                    IllegalArgumentException("Use '.' as decimal separator (commas are not allowed).")
                )
            }
            if (clean.contains('e') || clean.contains('E')) {
                return Result.failure(
                    IllegalArgumentException("Scientific notation is not allowed; enter a standard decimal amount.")
                )
            }
            if (!clean.all { it in '0'..'9' || it == '.' }) {
                return Result.failure(
                    IllegalArgumentException("Enter a valid positive number using digits and '.' only.")
                )
            }
            val dotCount = clean.count { it == '.' }
            if (dotCount > 1 || clean == "." || clean.endsWith('.')) {
                return Result.failure(IllegalArgumentException("Enter a valid decimal amount."))
            }
            val clampedMaxDecimals = maxDecimals.coerceIn(0, 18)
            val dotIdx = clean.indexOf('.')
            if (dotIdx >= 0) {
                if (clampedMaxDecimals == 0) {
                    return Result.failure(
                        IllegalArgumentException("This asset requires a whole-number amount (0 decimal places).")
                    )
                }
                val fractionalDigits = clean.length - dotIdx - 1
                if (fractionalDigits > clampedMaxDecimals) {
                    return Result.failure(
                        IllegalArgumentException("Amount supports at most $clampedMaxDecimals decimal place(s).")
                    )
                }
            }
            val bd = runCatching { BigDecimal(clean) }.getOrNull()
                ?: return Result.failure(IllegalArgumentException("Enter a valid decimal amount."))
            if (bd <= BigDecimal.ZERO) {
                return Result.failure(IllegalArgumentException("Amount must be greater than 0."))
            }
            val exactScaled = runCatching {
                bd.setScale(clampedMaxDecimals, RoundingMode.UNNECESSARY)
            }.getOrNull()
                ?: return Result.failure(
                    IllegalArgumentException("Amount supports at most $clampedMaxDecimals decimal place(s).")
                )
            return Result.success(exactScaled)
        }

        fun parseStrictTokenToAtoms(raw: String, decimals: Int): Result<BigInteger> {
            val clamped = decimals.coerceIn(0, 18)
            val bd = parseStrictDecimalInput(raw, maxDecimals = clamped).getOrElse {
                return Result.failure(it)
            }
            val atoms = runCatching {
                bd.movePointRight(clamped).toBigIntegerExact()
            }.getOrElse {
                return Result.failure(IllegalArgumentException("Amount exceeds supported decimal precision ($clamped)."))
            }
            if (atoms <= BigInteger.ZERO) {
                return Result.failure(IllegalArgumentException("Amount must be greater than 0."))
            }
            return Result.success(atoms)
        }

        fun parseStrictMlToAtoms(raw: String): Result<BigInteger> =
            parseStrictTokenToAtoms(raw, decimals = 11)

        fun parseStrictBtcToSats(raw: String): Result<Long> {
            val bd = parseStrictDecimalInput(raw, maxDecimals = 8).getOrElse {
                return Result.failure(it)
            }
            val satsBig = runCatching {
                bd.movePointRight(8).toBigIntegerExact()
            }.getOrElse {
                return Result.failure(IllegalArgumentException("Bitcoin amounts support at most 8 decimal places (1 satoshi)."))
            }
            val sats = runCatching { satsBig.longValueExact() }.getOrElse {
                return Result.failure(IllegalArgumentException("Bitcoin amount exceeds maximum BTC supply (21,000,000 BTC)."))
            }
            if (sats <= 0L) {
                return Result.failure(IllegalArgumentException("Bitcoin amount must be greater than 0."))
            }
            if (sats > MAX_BTC_SUPPLY_SATS) {
                return Result.failure(IllegalArgumentException("Bitcoin amount exceeds maximum BTC supply (21,000,000 BTC)."))
            }
            return Result.success(sats)
        }

        fun parseDecimalToAtoms(rawText: String, decimals: Int): BigInteger? {
            return parseStrictTokenToAtoms(rawText, decimals).getOrNull()
        }

        private fun formatMl(atoms: BigInteger): String {
            return String.format(java.util.Locale.US, "%,.6f", MintlayerNetwork.atomsBigIntegerToDecimalMl(atoms))
        }
    }
}
