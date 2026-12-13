package com.example.wallet

import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.remote.MintlayerApiV2Client
import fr.acinq.bitcoin.Crypto
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class HtlcSwapRole {
    INITIATOR,
    RESPONDER
}

enum class HtlcSwapActionKind(val title: String, val shortBadge: String) {
    INITIATE_HTLC("Initiate BTC-ML HTLC Swap", "INITIATE HTLC"),
    CLAIM_HTLC("Claim HTLC (Reveal Secret)", "CLAIM HTLC"),
    REFUND_HTLC("Refund Expired HTLC", "REFUND HTLC")
}

data class HtlcSecretPair(
    val secretPreimageHex: String, // 32-byte (64-char) cryptographic preimage — keep private until claiming
    val sha256HashHex: String      // Canonical 20-byte (40-char) HASH160 = RIPEMD160(SHA256(secret)) matching Mintlayer Output::Htlc & Bitcoin OP_HASH160
) {
    val hash160HashHex: String get() = sha256HashHex

    /**
     * Standard Bitcoin P2WSH HTLC script descriptor matching the same HASH160 preimage hash so
     * counterparties can verify the exact symmetric secret hash across Mintlayer & Bitcoin Mainnet.
     */
    fun bitcoinHtlcScriptTemplate(btcCsvBlocks: Int = MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS): String =
        if (sha256HashHex.length == 40) {
            "OP_IF OP_HASH160 $sha256HashHex OP_EQUALVERIFY <taker_btc_pubkey> OP_CHECKSIG " +
                "OP_ELSE $btcCsvBlocks OP_CHECKSEQUENCEVERIFY OP_DROP <maker_btc_pubkey> OP_CHECKSIG OP_ENDIF"
        } else {
            "OP_IF OP_SHA256 $sha256HashHex OP_EQUALVERIFY <taker_btc_pubkey> OP_CHECKSIG " +
                "OP_ELSE $btcCsvBlocks OP_CHECKSEQUENCEVERIFY OP_DROP <maker_btc_pubkey> OP_CHECKSIG OP_ENDIF"
        }

    override fun toString(): String =
        "HtlcSecretPair(secretPreimageHex=<REDACTED>, hash160HashHex=$sha256HashHex)"
}

data class PreparedHtlcTransactionPlan(
    val actionKind: HtlcSwapActionKind,
    val assetSymbol: String,
    val tokenId: String?,
    val decimals: Int,
    val amountAtoms: BigInteger,
    val feeAtoms: BigInteger,
    val netOutputAtoms: BigInteger,
    val mlChangeAtoms: BigInteger,
    val secretHashHex: String,
    val secretPreimageHex: String? = null, // Present when initiating (generated) or claiming
    val spendAddress: String,
    val refundAddress: String,
    val refundTimelockBlocks: Long,
    val destinationAddress: String,
    val changeAddress: String,
    val estimatedSizeBytes: Long,
    val feeRateAtomsPerKb: BigInteger,
    val inclusionBlockHeight: Long,
    val selectedCoinInputs: List<SpendableUtxoInputSpec> = emptyList(),
    val htlcSpendInput: HtlcSpendInputSpec? = null,
    val outputs: List<TransferOutputSpec> = emptyList(),
    val accountId: String = "",
    val swapRole: HtlcSwapRole = HtlcSwapRole.RESPONDER,
    val btcCounterpartyTimelockBlocks: Int? = null,
    val refundLockKind: SpendableLockEncodingKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT
) {
    val feeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(feeAtoms)
    val amountFormatted: String get() = WalletAssetHolding.formatAtomsWithDecimals(amountAtoms, decimals)
    val netOutputFormatted: String get() = WalletAssetHolding.formatAtomsWithDecimals(netOutputAtoms, decimals)
    val estimatedTimelockHours: Double
        get() = when (refundLockKind) {
            SpendableLockEncodingKind.FOR_BLOCK_COUNT -> (refundTimelockBlocks * 120.0) / 3600.0
            SpendableLockEncodingKind.FOR_SECONDS -> refundTimelockBlocks / 3600.0
            else -> 0.0
        }
    val formattedTimelockLabel: String
        get() = MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(refundLockKind, refundTimelockBlocks)

    override fun toString(): String =
        "PreparedHtlcTransactionPlan(actionKind=$actionKind, assetSymbol=$assetSymbol, secretHashHex=$secretHashHex, secretPreimageHex=<REDACTED>)"
}

/**
 * Non-custodial Bitcoin <-> Mintlayer Hash Time-Locked Contract (HTLC) atomic swap engine:
 *  - Cryptographically secure 32-byte secret & SHA-256 secret-hash generation
 *  - `Initiate`: Locks ML (or MLS-01) in a native Mintlayer `Output::Htlc` with spend key, refund key, and block timelock
 *  - `Claim`: Reveals the 32-byte secret preimage to sweep the HTLC UTXO via `encodeWitnessHtlcSpend`
 *  - `Refund`: Reclaims funds after timelock maturity via `encodeWitnessHtlcRefundSingleSig`
 */
class MintlayerHtlcSwapEngine(
    private val cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
    private val apiClient: MintlayerApiV2Client? = null,
    val pendingSpentTracker: PendingSpentUtxoTracker? = null
) {

    suspend fun prepareInitiateHtlc(
        snapshot: NonCustodialWalletSnapshot,
        amountAtoms: BigInteger,
        secretHashHex: String,
        spendAddress: String,
        refundAddress: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        refundTimelockBlocks: Long = DEFAULT_ML_HTLC_TIMELOCK_BLOCKS,
        btcCounterpartyTimelockBlocks: Int? = null,
        tokenId: String? = null,
        assetSymbol: String = "ML",
        decimals: Int = 11,
        generatedSecretPreimageHex: String? = null,
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        btcSwapRole: HtlcSwapRole = HtlcSwapRole.RESPONDER,
        accountId: String = ""
    ): Result<PreparedHtlcTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanHash = NativeMintlayerCryptoEngine.stripSingleHexPrefix(secretHashHex).lowercase(Locale.US)
        if (!isValidSecretHashHex(cleanHash)) {
            return@withContext Result.failure(IllegalArgumentException("HTLC secret hash must be a 40-character (20-byte) HASH160 hex digest."))
        }
        val cleanTokenId = tokenId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanTokenId != null) {
            val tokenCheck = MintlayerBech32mCodec.validate(cleanTokenId)
            if (!tokenCheck.isValidMainnet || !tokenCheck.hrp.equals("mmltk", ignoreCase = true)) {
                return@withContext Result.failure(
                    IllegalArgumentException("HTLC token ID must be a valid Mainnet mmltk1... Bech32m identifier.")
                )
            }
        }
        val cleanSpend = spendAddress.trim()
        val cleanRefund = refundAddress.trim()
        if (!cleanSpend.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanSpend).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Counterparty spend address must be a valid Mainnet mtc1... address."))
        }
        if (!cleanRefund.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanRefund).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Refund address must be a valid Mainnet mtc1... address."))
        }
        if (amountAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("HTLC lock amount must be greater than 0."))
        }
        if (refundTimelockBlocks < MIN_TIMELOCK_BLOCKS) {
            return@withContext Result.failure(IllegalArgumentException("Refund timelock must be at least $MIN_TIMELOCK_BLOCKS blocks (~2 hours) for cross-chain safety."))
        }
        if (btcCounterpartyTimelockBlocks != null) {
            validateAsymmetricTimelock(
                btcCsvBlocks = btcCounterpartyTimelockBlocks,
                mlLockBlocks = refundTimelockBlocks,
                role = btcSwapRole
            ).onFailure { err ->
                return@withContext Result.failure(err)
            }
        }

        val cleanPreimage = generatedSecretPreimageHex?.let { NativeMintlayerCryptoEngine.stripSingleHexPrefix(it).lowercase(Locale.US) }
        if (!cleanPreimage.isNullOrBlank()) {
            if (cleanPreimage.length != 64 || !cleanPreimage.all { it in '0'..'9' || it in 'a'..'f' }) {
                return@withContext Result.failure(IllegalArgumentException("Generated HTLC secret preimage must be a 32-byte (64-char) hex string."))
            }
            val preBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanPreimage)
            val hashMatches = try {
                preimageMatchesSecretHash(preBytes, cleanHash)
            } finally {
                preBytes.fill(0)
            }
            if (!hashMatches) {
                return@withContext Result.failure(IllegalArgumentException("Generated HTLC secret preimage does not match the provided SHA-256/HASH160 secret hash."))
            }
        }

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }
        val isNativeMl = cleanTokenId == null

        val htlcOut = TransferOutputSpec.HtlcLock(
            amountAtoms = amountAtoms,
            tokenId = cleanTokenId,
            secretHashHex = cleanHash,
            spendAddress = cleanSpend,
            refundAddress = cleanRefund,
            refundTimelockBlocks = refundTimelockBlocks
        )

        val availableHtlcUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snapshot.spendableUtxos)
            ?: snapshot.spendableUtxos
        val selectedTokens = ArrayList<SpendableUtxoInputSpec>()
        var tokenSum = BigInteger.ZERO
        if (!isNativeMl) {
            val tokenUtxos = availableHtlcUtxos
                .filter {
                    !it.isUntransferredIssueNft &&
                        it.tokenId.equals(cleanTokenId, ignoreCase = true) &&
                        it.tokenAtoms > BigInteger.ZERO
                }
                .sortedByDescending { it.tokenAtoms }
            for (u in tokenUtxos) {
                selectedTokens.add(u)
                tokenSum += u.tokenAtoms
                if (tokenSum >= amountAtoms) break
            }
            if (tokenSum < amountAtoms) {
                return@withContext Result.failure(IllegalStateException("Insufficient spendable $assetSymbol for HTLC lock."))
            }
        }
        val tokenChange = if (!isNativeMl) (tokenSum - amountAtoms).max(BigInteger.ZERO) else BigInteger.ZERO

        val coinUtxos = availableHtlcUtxos
            .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
            .sortedByDescending { it.coinAtoms }
        val mlNeededForLock = if (isNativeMl) amountAtoms else BigInteger.ZERO

        val selectedCoins = ArrayList<SpendableUtxoInputSpec>()
        var coinSum = BigInteger.ZERO
        var estBytes = 360L
        var feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

        for (u in coinUtxos) {
            selectedCoins.add(u)
            coinSum += u.coinAtoms
            val inputs = selectedTokens + selectedCoins
            val outputs = buildList {
                add(htlcOut)
                if (tokenChange > BigInteger.ZERO && !isNativeMl) {
                    add(TransferOutputSpec.TokenTransfer(changeAddr, cleanTokenId!!, tokenChange))
                }
                val remMl = (coinSum - mlNeededForLock).max(BigInteger.ZERO)
                if (remMl > BigInteger.ZERO) add(TransferOutputSpec.CoinTransfer(changeAddr, remMl))
            }
            estBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(inputs, outputs)
            }.getOrDefault(280L + inputs.size * 115L + outputs.size * 64L)
            feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
            if (coinSum >= mlNeededForLock + feeAtoms) break
        }

        var omitMlChange = false
        if (coinSum < mlNeededForLock + feeAtoms) {
            val inputs = selectedTokens + selectedCoins
            val sweepOutputs = buildList {
                add(htlcOut)
                if (tokenChange > BigInteger.ZERO && !isNativeMl) {
                    add(TransferOutputSpec.TokenTransfer(changeAddr, cleanTokenId!!, tokenChange))
                }
            }
            val sweepBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(inputs, sweepOutputs)
            }.getOrDefault(280L + inputs.size * 115L + sweepOutputs.size * 64L)
            val sweepFee = MintlayerTransactionBuilder.computeFeeAtoms(sweepBytes, feeRate)
            if (coinSum < mlNeededForLock + sweepFee) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Insufficient spendable ML for HTLC lock + fee. Need ${formatMl(mlNeededForLock + sweepFee)} ML, available ${formatMl(coinSum)} ML."
                    )
                )
            }
            estBytes = sweepBytes
            feeAtoms = coinSum - mlNeededForLock
            omitMlChange = true
        }

        val finalInputs = selectedTokens + selectedCoins
        val mlChange = if (omitMlChange) BigInteger.ZERO else (coinSum - mlNeededForLock - feeAtoms).max(BigInteger.ZERO)
        val finalOutputs = buildList {
            add(htlcOut)
            if (tokenChange > BigInteger.ZERO && !isNativeMl) {
                add(TransferOutputSpec.TokenTransfer(changeAddr, cleanTokenId!!, tokenChange))
            }
            if (mlChange > BigInteger.ZERO) add(TransferOutputSpec.CoinTransfer(changeAddr, mlChange))
        }

        Result.success(
            PreparedHtlcTransactionPlan(
                actionKind = HtlcSwapActionKind.INITIATE_HTLC,
                assetSymbol = assetSymbol,
                tokenId = cleanTokenId,
                decimals = decimals,
                amountAtoms = amountAtoms,
                feeAtoms = feeAtoms,
                netOutputAtoms = amountAtoms,
                mlChangeAtoms = mlChange,
                secretHashHex = cleanHash,
                secretPreimageHex = cleanPreimage?.takeIf { it.isNotBlank() },
                spendAddress = cleanSpend,
                refundAddress = cleanRefund,
                refundTimelockBlocks = refundTimelockBlocks,
                destinationAddress = cleanSpend,
                changeAddress = changeAddr,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                selectedCoinInputs = finalInputs,
                htlcSpendInput = null,
                outputs = finalOutputs,
                accountId = accountId,
                swapRole = btcSwapRole,
                btcCounterpartyTimelockBlocks = btcCounterpartyTimelockBlocks,
                refundLockKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT
            )
        )
    }

    suspend fun prepareClaimHtlc(
        snapshot: NonCustodialWalletSnapshot,
        htlc: WalletHtlcPosition,
        secretPreimageHex: String,
        claimDestination: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedHtlcTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanPreimage = NativeMintlayerCryptoEngine.stripSingleHexPrefix(secretPreimageHex).lowercase(Locale.US)
        if (cleanPreimage.length != 64 || !cleanPreimage.all { it in '0'..'9' || it in 'a'..'f' }) {
            return@withContext Result.failure(IllegalArgumentException("HTLC secret preimage must be a 32-byte (64-char) hex string."))
        }
        val expectedHash = NativeMintlayerCryptoEngine.stripSingleHexPrefix(htlc.secretHashHex).lowercase(Locale.US)
        if (expectedHash.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("HTLC contract is missing its secret hash; refusing to reveal secret preimage.")
            )
        }
        val preimageBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanPreimage)
        val matchesHash = try {
            preimageMatchesSecretHash(preimageBytes, expectedHash)
        } finally {
            preimageBytes.fill(0)
        }
        if (!matchesHash) {
            return@withContext Result.failure(
                IllegalArgumentException("Secret preimage SHA-256/HASH160 digest does not match this HTLC contract's secret hash.")
            )
        }
        prepareHtlcSpendOrRefund(
            snapshot = snapshot,
            htlc = htlc,
            actionKind = HtlcSwapActionKind.CLAIM_HTLC,
            requiredSignerAddress = htlc.spendAddress,
            secretPreimageHex = cleanPreimage,
            destinationAddress = claimDestination,
            feeRateOverrideAtomsPerKb = feeRateOverrideAtomsPerKb,
            accountId = accountId
        )
    }

    suspend fun prepareRefundHtlc(
        snapshot: NonCustodialWalletSnapshot,
        htlc: WalletHtlcPosition,
        refundDestination: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedHtlcTransactionPlan> = withContext(Dispatchers.IO) {
        prepareHtlcSpendOrRefund(
            snapshot = snapshot,
            htlc = htlc,
            actionKind = HtlcSwapActionKind.REFUND_HTLC,
            requiredSignerAddress = htlc.refundAddress,
            secretPreimageHex = null,
            destinationAddress = refundDestination,
            feeRateOverrideAtomsPerKb = feeRateOverrideAtomsPerKb,
            accountId = accountId
        )
    }

    private suspend fun prepareHtlcSpendOrRefund(
        snapshot: NonCustodialWalletSnapshot,
        htlc: WalletHtlcPosition,
        actionKind: HtlcSwapActionKind,
        requiredSignerAddress: String,
        secretPreimageHex: String?,
        destinationAddress: String,
        feeRateOverrideAtomsPerKb: BigInteger?,
        accountId: String = ""
    ): Result<PreparedHtlcTransactionPlan> {
        val cleanDest = destinationAddress.trim()
        if (!cleanDest.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanDest).isValidMainnet) {
            return Result.failure(IllegalArgumentException("Destination address must be a valid Mainnet mtc1... address."))
        }
        // Mintlayer Core v1.5+ consensus (block 806,500 ZeroTokenTransferForbidden): reject zero-amount HTLC claims/refunds
        if (htlc.amountAtoms <= BigInteger.ZERO) {
            return Result.failure(
                IllegalArgumentException(
                    "HTLC amount must be greater than 0 (zero-amount token/coin transfers are forbidden under Mainnet Core v1.5+ consensus)."
                )
            )
        }
        // P2-15: Fail closed if the on-chain HTLC lock value is missing/null — NEVER fabricate 720L!
        val resolvedLockValue: Long? = htlc.refundTimelockBlocks
        if (htlc.refundLockKind == SpendableLockEncodingKind.NONE ||
            resolvedLockValue == null ||
            resolvedLockValue <= 0L
        ) {
            return Result.failure(
                IllegalArgumentException(
                    "HTLC contract is missing a verified on-chain refund timelock value; refusing to fabricate a default timelock or sign."
                )
            )
        }
        val signerDerived = snapshot.derivedAddresses.firstOrNull {
            it.address.equals(requiredSignerAddress, ignoreCase = true)
        } ?: return Result.failure(
            IllegalStateException("Required HTLC signer address (${requiredSignerAddress.take(16)}…) does not belong to this HD wallet.")
        )

        if (actionKind == HtlcSwapActionKind.REFUND_HTLC &&
            htlc.remainingBlocksEstimate != null &&
            htlc.remainingBlocksEstimate > 0L
        ) {
            return Result.failure(
                IllegalStateException(
                    "HTLC refund timelock is still active (~${htlc.remainingBlocksEstimate} blocks remaining)."
                )
            )
        }

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }
        val isNativeMl = htlc.tokenId.isNullOrBlank()

        val spendSpec = HtlcSpendInputSpec(
            sourceIdHex = htlc.sourceTxId,
            outputIndex = htlc.outputIndex,
            amountAtoms = htlc.amountAtoms,
            tokenId = htlc.tokenId,
            secretHashHex = htlc.secretHashHex,
            spendAddress = htlc.spendAddress,
            refundAddress = htlc.refundAddress,
            refundTimelockBlocks = resolvedLockValue,
            refundLockKind = htlc.refundLockKind,
            signerAddress = signerDerived.address,
            signerChainType = signerDerived.chainType,
            signerKeyIndex = signerDerived.index,
            secretPreimageHex = secretPreimageHex,
            lockValue = resolvedLockValue
        )

        var estBytes = 340L
        var feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
        val extraCoins = ArrayList<SpendableUtxoInputSpec>()
        var extraCoinSum = BigInteger.ZERO

        if (isNativeMl && htlc.amountAtoms > feeAtoms) {
            val candOut = listOf(TransferOutputSpec.CoinTransfer(cleanDest, htlc.amountAtoms - feeAtoms))
            estBytes = runCatching {
                cryptoEngine.estimateHtlcSpendSizeBytes(spendSpec, emptyList(), candOut)
            }.getOrDefault(340L)
            feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
        }

        if (!isNativeMl || htlc.amountAtoms <= feeAtoms) {
            val availableSpendUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snapshot.spendableUtxos)
                ?: snapshot.spendableUtxos
            val coinUtxos = availableSpendUtxos
                .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
                .sortedByDescending { it.coinAtoms }
            for (u in coinUtxos) {
                extraCoins.add(u)
                extraCoinSum += u.coinAtoms
                val candOut = buildList {
                    if (!isNativeMl) {
                        add(TransferOutputSpec.TokenTransfer(cleanDest, htlc.tokenId!!, htlc.amountAtoms))
                        add(TransferOutputSpec.CoinTransfer(changeAddr, extraCoinSum.max(BigInteger.ONE)))
                    } else {
                        // Always include BOTH the destination payout AND the separate change output
                        // in size estimation so excess fee-UTXO funds are never merged into cleanDest.
                        add(TransferOutputSpec.CoinTransfer(cleanDest, htlc.amountAtoms.max(BigInteger.ONE)))
                        add(TransferOutputSpec.CoinTransfer(changeAddr, extraCoinSum.max(BigInteger.ONE)))
                    }
                }
                estBytes = runCatching {
                    cryptoEngine.estimateHtlcSpendSizeBytes(spendSpec, extraCoins, candOut)
                }.getOrDefault(340L + extraCoins.size * 110L + candOut.size * 52L)
                feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
                val mlPool = (if (isNativeMl) htlc.amountAtoms else BigInteger.ZERO) + extraCoinSum
                if (if (isNativeMl) mlPool > feeAtoms else mlPool >= feeAtoms) break
            }
        }

        val totalMlPool = (if (isNativeMl) htlc.amountAtoms else BigInteger.ZERO) + extraCoinSum
        if (if (isNativeMl) totalMlPool <= feeAtoms else totalMlPool < feeAtoms) {
            return Result.failure(IllegalStateException("Insufficient ML to cover HTLC ${actionKind.shortBadge} fee (${formatMl(feeAtoms)} ML)."))
        }

        val destMlAtoms: BigInteger
        val mlChangeAtoms: BigInteger
        val outputs = buildList {
            if (isNativeMl) {
                if (extraCoins.isEmpty()) {
                    destMlAtoms = (htlc.amountAtoms - feeAtoms).max(BigInteger.ZERO)
                    mlChangeAtoms = BigInteger.ZERO
                } else {
                    val feeFromExtra = feeAtoms.min(extraCoinSum)
                    val remainingFeeFromHtlc = (feeAtoms - feeFromExtra).max(BigInteger.ZERO)
                    destMlAtoms = (htlc.amountAtoms - remainingFeeFromHtlc).max(BigInteger.ZERO)
                    mlChangeAtoms = (extraCoinSum - feeFromExtra).max(BigInteger.ZERO)
                }
                if (destMlAtoms > BigInteger.ZERO) {
                    add(TransferOutputSpec.CoinTransfer(cleanDest, destMlAtoms))
                }
                if (mlChangeAtoms > BigInteger.ZERO) {
                    add(TransferOutputSpec.CoinTransfer(changeAddr, mlChangeAtoms))
                }
            } else {
                destMlAtoms = BigInteger.ZERO
                mlChangeAtoms = (extraCoinSum - feeAtoms).max(BigInteger.ZERO)
                add(TransferOutputSpec.TokenTransfer(cleanDest, htlc.tokenId!!, htlc.amountAtoms))
                if (mlChangeAtoms > BigInteger.ZERO) {
                    add(TransferOutputSpec.CoinTransfer(changeAddr, mlChangeAtoms))
                }
            }
        }
        val netOutputAtoms = if (isNativeMl) destMlAtoms else htlc.amountAtoms

        return Result.success(
            PreparedHtlcTransactionPlan(
                actionKind = actionKind,
                assetSymbol = htlc.assetSymbol,
                tokenId = htlc.tokenId,
                decimals = htlc.decimals,
                amountAtoms = htlc.amountAtoms,
                feeAtoms = feeAtoms,
                netOutputAtoms = netOutputAtoms,
                mlChangeAtoms = mlChangeAtoms,
                secretHashHex = htlc.secretHashHex,
                secretPreimageHex = secretPreimageHex,
                spendAddress = htlc.spendAddress,
                refundAddress = htlc.refundAddress,
                refundTimelockBlocks = resolvedLockValue,
                destinationAddress = cleanDest,
                changeAddress = changeAddr,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                selectedCoinInputs = extraCoins,
                htlcSpendInput = spendSpec,
                outputs = outputs,
                accountId = accountId,
                refundLockKind = htlc.refundLockKind
            )
        )
    }

    suspend fun signAndBroadcast(
        vaultManager: WalletVaultManager,
        plan: PreparedHtlcTransactionPlan,
        persistenceStore: HtlcSwapPersistenceStore? = null,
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
            val spendIn = plan.htlcSpendInput
            if (spendIn == null) {
                cryptoEngine.buildAndSignTransfer(
                    mnemonic = mnemonic,
                    passphrase = passphrase,
                    inputs = plan.selectedCoinInputs,
                    outputs = plan.outputs,
                    inclusionBlockHeight = plan.inclusionBlockHeight
                )
            } else {
                cryptoEngine.buildAndSignHtlcSpend(
                    mnemonic = mnemonic,
                    passphrase = passphrase,
                    htlcInput = spendIn,
                    extraCoinInputs = plan.selectedCoinInputs,
                    outputs = plan.outputs,
                    inclusionBlockHeight = plan.inclusionBlockHeight
                )
            }
        }.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        // P0-2: Durably encrypt and persist the HTLC swap record (including any 32-byte secret preimage)
        // BEFORE broadcasting to the Mintlayer mempool so crashes/dismissals/timeouts never lose recovery state.
        val htlcVout = plan.outputs.indexOfFirst { it is TransferOutputSpec.HtlcLock }.coerceAtLeast(0)
        var persistedSwapId: String? = null
        if (persistenceStore != null && plan.actionKind == HtlcSwapActionKind.INITIATE_HTLC) {
            val swapId = HtlcSwapPersistenceStore.buildSwapId(
                chainLeg = HtlcSwapChainLeg.MINTLAYER,
                secretHashHex = plan.secretHashHex,
                fundingTxId = signedResult.txId
            )
            val preBroadcastRecord = PersistedHtlcSwapRecord(
                swapId = swapId,
                chainLeg = HtlcSwapChainLeg.MINTLAYER,
                role = plan.swapRole,
                status = HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST,
                secretPreimageHex = plan.secretPreimageHex.orEmpty(),
                secretHashHex = plan.secretHashHex,
                assetSymbol = plan.assetSymbol,
                amountDisplay = "${plan.amountFormatted} ${plan.assetSymbol}",
                amountBaseUnits = plan.amountAtoms.toString(),
                spendAddress = plan.spendAddress,
                refundAddress = plan.refundAddress,
                mlRefundTimelockBlocks = plan.refundTimelockBlocks,
                refundCsvBlocks = plan.btcCounterpartyTimelockBlocks ?: 0,
                fundingTxId = signedResult.txId,
                fundingVout = htlcVout,
                accountId = plan.accountId
            )
            persistenceStore.upsertBeforeBroadcast(preBroadcastRecord).getOrElse { persistErr ->
                return@withContext Result.failure(
                    IllegalStateException(
                        "Refused to broadcast Mintlayer HTLC because swap secret could not be durably persisted: ${persistErr.message}",
                        persistErr
                    )
                )
            }
            persistedSwapId = swapId
        }

        val broadcastTxId = client.submitSignedTransaction(
            signedTxHex = signedResult.signedTxHex,
            expectedTxId = signedResult.txId
        ).getOrElse { err ->
            persistedSwapId?.let { id -> persistenceStore?.markBroadcastFailed(id) }
            return@withContext Result.failure(err)
        }

        val effectiveTxId = broadcastTxId.ifBlank { signedResult.txId }
        pendingSpentTracker?.let { tracker ->
            if (plan.selectedCoinInputs.isNotEmpty()) {
                tracker.markMlSpent(
                    accountId = plan.accountId,
                    inputs = plan.selectedCoinInputs,
                    spendingTxId = effectiveTxId
                )
            }
            plan.htlcSpendInput?.let { htlcIn ->
                tracker.markSpent(
                    chain = PendingSpentChain.MINTLAYER,
                    accountId = plan.accountId,
                    outpoints = listOf(PendingOutpoint(htlcIn.sourceIdHex, htlcIn.outputIndex)),
                    spendingTxId = effectiveTxId
                )
            }
        }
        if (persistenceStore != null) {
            if (persistedSwapId != null) {
                persistenceStore.markBroadcasted(
                    swapId = persistedSwapId,
                    fundingTxId = effectiveTxId,
                    fundingVout = htlcVout
                )
            } else if (plan.actionKind == HtlcSwapActionKind.CLAIM_HTLC || plan.actionKind == HtlcSwapActionKind.REFUND_HTLC) {
                val spendIn = plan.htlcSpendInput
                val matching = persistenceStore.findBySecretHash(plan.secretHashHex)
                    .filter { rec ->
                        rec.chainLeg == HtlcSwapChainLeg.MINTLAYER &&
                            (spendIn == null || rec.fundingTxId.isBlank() ||
                                (rec.fundingTxId.equals(spendIn.sourceIdHex, ignoreCase = true) && rec.fundingVout == spendIn.outputIndex))
                    }
                matching.forEach { rec ->
                    persistenceStore.markSettlementBroadcasted(
                        swapId = rec.swapId,
                        isClaim = plan.actionKind == HtlcSwapActionKind.CLAIM_HTLC,
                        settlementTxId = effectiveTxId
                    )
                }
            }
        }
        val isNativeMl = plan.tokenId.isNullOrBlank()
        val netMlDelta = when (plan.actionKind) {
            HtlcSwapActionKind.INITIATE_HTLC -> -(if (isNativeMl) plan.amountAtoms else BigInteger.ZERO) - plan.feeAtoms
            HtlcSwapActionKind.CLAIM_HTLC, HtlcSwapActionKind.REFUND_HTLC ->
                (if (isNativeMl) plan.amountAtoms else BigInteger.ZERO) - plan.feeAtoms
        }
        val tokenDeltas = if (!isNativeMl) {
            val signedAtoms = when (plan.actionKind) {
                HtlcSwapActionKind.INITIATE_HTLC -> -plan.amountAtoms
                HtlcSwapActionKind.CLAIM_HTLC, HtlcSwapActionKind.REFUND_HTLC -> plan.amountAtoms
            }
            listOf(WalletTxTokenDelta(plan.tokenId!!, plan.assetSymbol, plan.decimals, signedAtoms))
        } else {
            emptyList()
        }

        val optimisticRecord = TransactionDetailRecord(
            txId = effectiveTxId,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = System.currentTimeMillis(),
            actionType = WalletTxActionType.HTLC_ATOMIC_SWAP,
            netMlDeltaAtoms = netMlDelta,
            feeAtoms = plan.feeAtoms,
            counterpartyPrimary = plan.destinationAddress,
            tokenDeltas = tokenDeltas,
            dexMeta = DecodedDexTxMeta(
                orderId = "HTLC ${plan.secretHashHex.take(12)}…",
                actionSummary = "${plan.actionKind.title} • ${plan.formattedTimelockLabel}",
                giveAssetLabel = "${plan.amountFormatted} ${plan.assetSymbol}",
                askAssetLabel = "BTC-ML Atomic Swap"
            ),
            memoOrNote = "Broadcast ${plan.actionKind.shortBadge} to Mintlayer Mainnet mempool — awaiting confirmation"
        )

        Result.success(
            BroadcastTransactionOutcome(
                txId = effectiveTxId,
                signedTxHex = signedResult.signedTxHex,
                optimisticMempoolRecord = optimisticRecord
            )
        )
    }

    private suspend fun resolveInclusionHeight(snapshot: NonCustodialWalletSnapshot): Long {
        val tip = snapshot.chainTipHeight.takeIf { it > 0L }
            ?: apiClient?.fetchChainTipHeight()
            ?: 810_000L
        return tip + 1L
    }

    companion object {
        private val DEFAULT_FEE_RATE_ATOMS_PER_KB = BigInteger("100000000000")
        const val DEFAULT_ML_HTLC_TIMELOCK_BLOCKS = 1440L // ~48 hours at 120s/block (asymmetric default vs 72 BTC blocks ~12h)
        const val DEFAULT_BTC_HTLC_CSV_BLOCKS = 72        // ~12 hours at 600s/block
        const val MIN_TIMELOCK_BLOCKS = 60L               // ~2 hours minimum single-leg timelock
        const val ML_SECONDS_PER_BLOCK = 120L
        const val BTC_SECONDS_PER_BLOCK = 600L
        const val MIN_ASYMMETRIC_MARGIN_SECONDS = 12L * 3600L // Hard 12-hour minimum asymmetric safety margin

        /**
         * Role-parameterized asymmetric HTLC timelock safety guard for BTC <-> ML atomic swaps.
         *
         * The initiator (secret creator) MUST ALWAYS hold a refund timelock at least
         * `max(2 * responderDuration, responderDuration + 12 hours)` so the responder has a hard
         * safety margin against Bitcoin block variance and congestion to observe the revealed
         * preimage on-chain and claim the initiator's HTLC before the initiator's refund opens:
         *  - [HtlcSwapRole.INITIATOR] (Bitcoin leg initiates / creates secret):
         *      requires `btcDurationSec >= max(2 * mlDurationSec, mlDurationSec + 12h)`.
         *  - [HtlcSwapRole.RESPONDER] (Bitcoin leg responds / Mintlayer leg initiates):
         *      requires `mlDurationSec >= max(2 * btcDurationSec, btcDurationSec + 12h)`.
         */
        fun validateAsymmetricTimelock(
            btcCsvBlocks: Int,
            mlLockBlocks: Long,
            role: HtlcSwapRole
        ): Result<Unit> {
            if (btcCsvBlocks !in 6..65_535) {
                return Result.failure(
                    IllegalArgumentException(
                        "Bitcoin HTLC refund timelock must be between 6 (~1h) and 65,535 BTC blocks."
                    )
                )
            }
            if (mlLockBlocks < MIN_TIMELOCK_BLOCKS) {
                return Result.failure(
                    IllegalArgumentException(
                        "Mintlayer HTLC refund timelock must be at least $MIN_TIMELOCK_BLOCKS blocks (~2 hours)."
                    )
                )
            }
            val btcDurationSec = btcCsvBlocks.toLong() * BTC_SECONDS_PER_BLOCK
            val mlDurationSec = mlLockBlocks * ML_SECONDS_PER_BLOCK
            return when (role) {
                HtlcSwapRole.INITIATOR -> {
                    val minRequiredBtcSec = maxOf(mlDurationSec * 2L, mlDurationSec + MIN_ASYMMETRIC_MARGIN_SECONDS)
                    if (btcDurationSec < minRequiredBtcSec) {
                        val minRequiredBtcBlocks = (minRequiredBtcSec + BTC_SECONDS_PER_BLOCK - 1L) / BTC_SECONDS_PER_BLOCK
                        Result.failure(
                            IllegalArgumentException(
                                "Unsafe HTLC timelock (BTC Initiator): Bitcoin refund timelock ($btcCsvBlocks BTC blocks ≈ ${formatHours(btcDurationSec)}h) " +
                                    "must be at least max(2× ML, ML + 12h) = $minRequiredBtcBlocks BTC blocks (~${formatHours(minRequiredBtcSec)}h) " +
                                    "for Mintlayer responder timelock ($mlLockBlocks ML blocks ≈ ${formatHours(mlDurationSec)}h)."
                            )
                        )
                    } else {
                        Result.success(Unit)
                    }
                }
                HtlcSwapRole.RESPONDER -> {
                    val minRequiredMlSec = maxOf(btcDurationSec * 2L, btcDurationSec + MIN_ASYMMETRIC_MARGIN_SECONDS)
                    if (mlDurationSec < minRequiredMlSec) {
                        val minRequiredMlBlocks = (minRequiredMlSec + ML_SECONDS_PER_BLOCK - 1L) / ML_SECONDS_PER_BLOCK
                        Result.failure(
                            IllegalArgumentException(
                                "Unsafe HTLC timelock (ML Initiator): Mintlayer refund timelock ($mlLockBlocks ML blocks ≈ ${formatHours(mlDurationSec)}h) " +
                                    "must be at least max(2× BTC, BTC + 12h) = $minRequiredMlBlocks ML blocks (~${formatHours(minRequiredMlSec)}h) " +
                                    "for Bitcoin responder timelock ($btcCsvBlocks BTC blocks ≈ ${formatHours(btcDurationSec)}h)."
                            )
                        )
                    } else {
                        Result.success(Unit)
                    }
                }
            }
        }

        private fun formatHours(seconds: Long): String =
            String.format(Locale.US, "%.1f", seconds / 3600.0)

        /**
         * Legacy Mintlayer-initiator helper preserved for backward compatibility; delegates to
         * [validateAsymmetricTimelock] with [HtlcSwapRole.RESPONDER] (BTC responds, ML initiates).
         */
        fun validateAsymmetricTimelocks(
            mlRefundBlocks: Long,
            btcRefundBlocks: Int
        ): Result<Unit> = validateAsymmetricTimelock(
            btcCsvBlocks = btcRefundBlocks,
            mlLockBlocks = mlRefundBlocks,
            role = HtlcSwapRole.RESPONDER
        )

        fun generateSwapSecretPair(): HtlcSecretPair {
            val preimage = ByteArray(32)
            return try {
                SecureRandom().nextBytes(preimage)
                val preimageHex = bytesToHex(preimage)
                val hashHex = hash160Hex(preimage)
                HtlcSecretPair(secretPreimageHex = preimageHex, sha256HashHex = hashHex)
            } finally {
                preimage.fill(0)
            }
        }

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return bytesToHex(digest)
        }

        fun hash160Hex(bytes: ByteArray): String {
            val digest = Crypto.hash160(bytes)
            return bytesToHex(digest)
        }

        fun preimageMatchesSecretHash(preimageBytes: ByteArray, secretHashHex: String): Boolean {
            val cleanHash = NativeMintlayerCryptoEngine.stripSingleHexPrefix(secretHashHex).lowercase(Locale.US)
            return when (cleanHash.length) {
                64 -> sha256Hex(preimageBytes).equals(cleanHash, ignoreCase = true)
                40 -> hash160Hex(preimageBytes).equals(cleanHash, ignoreCase = true)
                else -> false
            }
        }

        /**
         * Formats an epoch timestamp in seconds as strict zero-padded RFC 3339 UTC (`YYYY-MM-DDTHH:MM:SSZ`),
         * required by Mintlayer Core v1.5.0 Wallet CLI / `UntilTime` parsing.
         */
        fun formatRfc3339UtcTimestamp(epochSeconds: Long): String {
            val safeSeconds = epochSeconds.coerceAtLeast(0L)
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return fmt.format(Date(safeSeconds * 1_000L))
        }

        fun formatHtlcTimelockLabel(
            lockKind: SpendableLockEncodingKind,
            lockValue: Long?
        ): String {
            if (lockKind == SpendableLockEncodingKind.NONE || lockValue == null || lockValue <= 0L) {
                return "Missing timelock (unverified)"
            }
            return when (lockKind) {
                SpendableLockEncodingKind.FOR_BLOCK_COUNT -> {
                    val approxHours = (lockValue * ML_SECONDS_PER_BLOCK.toDouble()) / 3600.0
                    String.format(Locale.US, "%,d blocks (~%.1fh)", lockValue, approxHours)
                }
                SpendableLockEncodingKind.UNTIL_HEIGHT ->
                    String.format(Locale.US, "Until block #%,d", lockValue)
                SpendableLockEncodingKind.FOR_SECONDS -> {
                    val approxHours = lockValue / 3600.0
                    String.format(Locale.US, "%,d seconds (~%.1fh)", lockValue, approxHours)
                }
                SpendableLockEncodingKind.UNTIL_TIME -> {
                    val rfc3339 = formatRfc3339UtcTimestamp(lockValue)
                    "Until $rfc3339 UTC (epoch $lockValue)"
                }
                SpendableLockEncodingKind.NONE -> "Missing timelock (unverified)"
            }
        }

        fun isValidSecretHashHex(hex: String): Boolean {
            val clean = NativeMintlayerCryptoEngine.stripSingleHexPrefix(hex).lowercase(Locale.US)
            return clean.length == 40 && clean.all { it in '0'..'9' || it in 'a'..'f' }
        }

        fun isValidAnyChainSecretHashHex(hex: String): Boolean {
            val clean = NativeMintlayerCryptoEngine.stripSingleHexPrefix(hex).lowercase(Locale.US)
            return (clean.length == 40 || clean.length == 64) && clean.all { it in '0'..'9' || it in 'a'..'f' }
        }

        private fun bytesToHex(bytes: ByteArray): String {
            val chars = "0123456789abcdef"
            val sb = StringBuilder(bytes.size * 2)
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                sb.append(chars[v ushr 4])
                sb.append(chars[v and 0x0F])
            }
            return sb.toString()
        }

        private fun formatMl(atoms: BigInteger): String =
            String.format(Locale.US, "%,.4f", MintlayerNetwork.atomsBigIntegerToDecimalMl(atoms))
    }
}
