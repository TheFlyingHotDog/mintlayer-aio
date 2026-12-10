package com.example.wallet

import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.remote.MintlayerApiV2Client
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Locale
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class StakingActionKind(val title: String, val shortBadge: String) {
    CREATE_DELEGATION("Create Delegation (mdelg1)", "CREATE DELEGATION"),
    DELEGATE_STAKING("Stake / Top-Up Delegation", "STAKE ML"),
    WITHDRAW_FROM_DELEGATION("Withdraw / Unbond Delegation", "UNBOND / WITHDRAW")
}

data class PreparedStakingTransactionPlan(
    val actionKind: StakingActionKind,
    val poolId: String,
    val poolName: String,
    val delegationId: String,
    val ownerOrRecipientAddress: String,
    val changeAddress: String,
    val amountAtoms: BigInteger,
    val feeAtoms: BigInteger,
    val netOutputAtoms: BigInteger,
    val mlChangeAtoms: BigInteger,
    val estimatedSizeBytes: Long,
    val feeRateAtomsPerKb: BigInteger,
    val inclusionBlockHeight: Long,
    val maturityLockBlocks: Long = 0L,
    val selectedCoinInputs: List<SpendableUtxoInputSpec> = emptyList(),
    val withdrawInput: DelegationWithdrawInputSpec? = null,
    val outputs: List<TransferOutputSpec> = emptyList(),
    val accountId: String = ""
) {
    val amountMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(amountAtoms)
    val feeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(feeAtoms)
    val netOutputMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(netOutputAtoms)
    val mlChangeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(mlChangeAtoms)
    val estimatedMaturityHours: Double get() = (maturityLockBlocks * 120.0) / 3600.0
    val estimatedMaturityDays: Double get() = estimatedMaturityHours / 24.0
}

/**
 * End-to-end Mintlayer Mainnet Staking & Delegation transaction builder:
 *  - `CreateDelegation` (`mpool1...` + owner `mtc1...` -> deterministic `mdelg1...`)
 *  - `DelegateStaking` (spendable ML UTXOs -> `mdelg1...` top-up with fee reserve validation)
 *  - `WithdrawFromDelegation` (live `next_nonce` + consensus `LockThenTransfer` maturity lock)
 */
class MintlayerStakingTransactionBuilder(
    private val cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
    private val apiClient: MintlayerApiV2Client? = null,
    val pendingSpentTracker: PendingSpentUtxoTracker? = null
) {

    suspend fun prepareCreateDelegation(
        snapshot: NonCustodialWalletSnapshot,
        poolId: String,
        poolName: String,
        ownerAddress: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedStakingTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanPool = poolId.trim()
        val cleanOwner = ownerAddress.trim()
        if (!cleanPool.startsWith("mpool1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanPool).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Select a valid Mainnet mpool1... staking pool."))
        }
        if (!cleanOwner.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanOwner).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Delegation owner address must be a valid Mainnet mtc1... address."))
        }
        verifyLivePoolActive(cleanPool).getOrElse { return@withContext Result.failure(it) }

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }
        val availableUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snapshot.spendableUtxos)
            ?: snapshot.spendableUtxos
        val coinUtxos = availableUtxos
            .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
            .sortedByDescending { it.coinAtoms }

        if (coinUtxos.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No spendable ML UTXOs available to pay the CreateDelegation network fee."))
        }

        val selected = ArrayList<SpendableUtxoInputSpec>()
        var sum = BigInteger.ZERO
        var estBytes = 320L
        var feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

        for (u in coinUtxos) {
            selected.add(u)
            sum += u.coinAtoms
            val candidateOutputs = listOf(
                TransferOutputSpec.CreateDelegation(cleanPool, cleanOwner),
                TransferOutputSpec.CoinTransfer(changeAddr, sum.max(BigInteger.ONE))
            )
            estBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(selected, candidateOutputs)
            }.getOrDefault(240L + selected.size * 115L + 96L)
            feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
            if (sum >= feeAtoms) break
        }

        if (sum < feeAtoms) {
            // Retry exact no-change size when spending all ML toward the CreateDelegation fee near 1 KB boundaries
            val noChangeOutputs = listOf(TransferOutputSpec.CreateDelegation(cleanPool, cleanOwner))
            val noChangeBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(selected, noChangeOutputs)
            }.getOrDefault(200L + selected.size * 115L + 48L)
            val noChangeFee = MintlayerTransactionBuilder.computeFeeAtoms(noChangeBytes, feeRate)
            if (sum < noChangeFee) {
                return@withContext Result.failure(
                    IllegalStateException("Insufficient spendable ML for CreateDelegation fee. Need ${formatMl(noChangeFee)} ML, available ${formatMl(sum)} ML.")
                )
            }
            estBytes = noChangeBytes
            feeAtoms = sum
        }

        val changeAtoms = sum - feeAtoms
        val finalOutputs = buildList {
            add(TransferOutputSpec.CreateDelegation(cleanPool, cleanOwner))
            if (changeAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.CoinTransfer(changeAddr, changeAtoms))
            }
        }
        val predictedDlgId = runCatching { cryptoEngine.predictDelegationId(selected) }.getOrDefault("")

        Result.success(
            PreparedStakingTransactionPlan(
                actionKind = StakingActionKind.CREATE_DELEGATION,
                poolId = cleanPool,
                poolName = poolName.ifBlank { cleanPool.take(14) },
                delegationId = predictedDlgId,
                ownerOrRecipientAddress = cleanOwner,
                changeAddress = changeAddr,
                amountAtoms = BigInteger.ZERO,
                feeAtoms = feeAtoms,
                netOutputAtoms = BigInteger.ZERO,
                mlChangeAtoms = changeAtoms,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                selectedCoinInputs = selected,
                outputs = finalOutputs,
                accountId = accountId
            )
        )
    }

    suspend fun prepareDelegateStaking(
        snapshot: NonCustodialWalletSnapshot,
        delegationId: String,
        poolId: String,
        poolName: String,
        stakeAmountAtoms: BigInteger,
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedStakingTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanDlg = delegationId.trim()
        if (!cleanDlg.startsWith("mdelg1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanDlg).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Mainnet delegation ID (mdelg1...)."))
        }
        if (stakeAmountAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("Stake amount must be greater than 0 ML."))
        }
        val resolvedPoolId = resolveAndVerifyPoolForDelegation(cleanDlg, poolId)
            .getOrElse { return@withContext Result.failure(it) }

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }
        val availableUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snapshot.spendableUtxos)
            ?: snapshot.spendableUtxos
        val coinUtxos = availableUtxos
            .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
            .sortedByDescending { it.coinAtoms }

        if (coinUtxos.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No spendable ML UTXOs available to delegate."))
        }

        val selected = ArrayList<SpendableUtxoInputSpec>()
        var sum = BigInteger.ZERO
        var estBytes = 340L
        var feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

        for (u in coinUtxos) {
            selected.add(u)
            sum += u.coinAtoms
            if (sum < stakeAmountAtoms) continue
            val candidateOutputs = listOf(
                TransferOutputSpec.DelegateStaking(cleanDlg, stakeAmountAtoms),
                TransferOutputSpec.CoinTransfer(changeAddr, (sum - stakeAmountAtoms).max(BigInteger.ONE))
            )
            estBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(selected, candidateOutputs)
            }.getOrDefault(220L + selected.size * 115L + 96L)
            feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
            if (sum >= stakeAmountAtoms + feeAtoms) break
        }

        if (sum < stakeAmountAtoms + feeAtoms) {
            // Retry exact no-change size when sweeping max spendable ML into a delegation near 1 KB boundaries
            val sweepOutputs = listOf(TransferOutputSpec.DelegateStaking(cleanDlg, stakeAmountAtoms))
            val sweepBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(selected, sweepOutputs)
            }.getOrDefault(190L + selected.size * 115L + 48L)
            val sweepFee = MintlayerTransactionBuilder.computeFeeAtoms(sweepBytes, feeRate)
            if (sum < stakeAmountAtoms + sweepFee) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Insufficient spendable ML. Keep enough ML for the network fee: need ${formatMl(stakeAmountAtoms + sweepFee)} ML (incl. ${formatMl(sweepFee)} ML fee), available ${formatMl(sum)} ML."
                    )
                )
            }
            estBytes = sweepBytes
            feeAtoms = sum - stakeAmountAtoms
        }

        val changeAtoms = sum - stakeAmountAtoms - feeAtoms
        val finalOutputs = buildList {
            add(TransferOutputSpec.DelegateStaking(cleanDlg, stakeAmountAtoms))
            if (changeAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.CoinTransfer(changeAddr, changeAtoms))
            }
        }

        Result.success(
            PreparedStakingTransactionPlan(
                actionKind = StakingActionKind.DELEGATE_STAKING,
                poolId = resolvedPoolId,
                poolName = poolName.ifBlank { resolvedPoolId.take(14) },
                delegationId = cleanDlg,
                ownerOrRecipientAddress = changeAddr,
                changeAddress = changeAddr,
                amountAtoms = stakeAmountAtoms,
                feeAtoms = feeAtoms,
                netOutputAtoms = stakeAmountAtoms,
                mlChangeAtoms = changeAtoms,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                selectedCoinInputs = selected,
                outputs = finalOutputs,
                accountId = accountId
            )
        )
    }

    suspend fun prepareWithdrawFromDelegation(
        snapshot: NonCustodialWalletSnapshot,
        delegation: WalletDelegationPosition,
        poolName: String,
        withdrawAmountAtoms: BigInteger,
        recipientAddress: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedStakingTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanRecipient = recipientAddress.trim()
        if (!cleanRecipient.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanRecipient).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Withdrawal recipient must be a valid Mainnet mtc1... address."))
        }
        if (withdrawAmountAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("Withdraw amount must be greater than 0 ML."))
        }

        // Fetch authoritative live delegation state (next_nonce, balance, spend_destination) when online; fail closed on API failure
        val liveNonce: Long
        val liveBalanceAtoms: BigInteger
        val effectiveSpendDest: String
        if (apiClient != null) {
            val liveDlgJson = apiClient.fetchDelegationDetailJson(delegation.delegationId)
                ?: return@withContext Result.failure(
                    IllegalStateException(
                        "Unable to verify live delegation balance and nonce from Mintlayer API v2; refusing to sign withdrawal with stale nonce."
                    )
                )
            liveNonce = liveDlgJson.optString("next_nonce", "").trim().toLongOrNull()?.takeIf { it >= 0L }
                ?: liveDlgJson.optLong("next_nonce", -1L).takeIf { it >= 0L }
                ?: return@withContext Result.failure(
                    IllegalStateException("Live delegation response is missing a valid next_nonce; refusing to sign withdrawal.")
                )
            liveBalanceAtoms = parseMlAmountAtoms(liveDlgJson.optJSONObject("balance"), liveDlgJson.opt("balance"))
                ?: return@withContext Result.failure(
                    IllegalStateException("Live delegation response is missing authoritative balance; refusing to sign withdrawal.")
                )
            effectiveSpendDest = liveDlgJson.optString("spend_destination", "").trim().ifBlank { delegation.spendDestination }
        } else {
            liveNonce = delegation.nextNonce
            liveBalanceAtoms = delegation.balanceAtoms
            effectiveSpendDest = delegation.spendDestination
        }

        if (withdrawAmountAtoms > liveBalanceAtoms) {
            return@withContext Result.failure(
                IllegalArgumentException("Withdraw amount exceeds delegation balance (${formatMl(liveBalanceAtoms)} ML).")
            )
        }

        // Locate exact derived HD key matching the delegation's spend_destination
        val ownerDerived = snapshot.derivedAddresses.firstOrNull {
            it.address.equals(effectiveSpendDest, ignoreCase = true)
        } ?: return@withContext Result.failure(
            IllegalStateException("Delegation spend address $effectiveSpendDest was not found among this wallet's derived HD keys.")
        )

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val maturityBlocks = runCatching {
            cryptoEngine.stakingMaturityBlockCount(inclusionHeight)
        }.getOrDefault(MAINNET_DEFAULT_MATURITY_BLOCKS).coerceAtLeast(1L)

        val withdrawInput = DelegationWithdrawInputSpec(
            delegationId = delegation.delegationId,
            amountAtoms = withdrawAmountAtoms,
            nonce = liveNonce,
            ownerAddress = ownerDerived.address,
            chainType = ownerDerived.chainType,
            keyIndex = ownerDerived.index
        )

        val candidateOutput = listOf(
            TransferOutputSpec.LockThenTransferCoins(
                destinationAddress = cleanRecipient,
                amountAtoms = withdrawAmountAtoms,
                lockBlockCount = maturityBlocks
            )
        )
        val estBytes = runCatching {
            cryptoEngine.estimateStakingWithdrawSizeBytes(withdrawInput, emptyList(), candidateOutput)
        }.getOrDefault(320L)
        val feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

        if (withdrawAmountAtoms <= feeAtoms) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Withdrawal amount must exceed the network fee (${formatMl(feeAtoms)} ML)."
                )
            )
        }

        val netLockedReceiveAtoms = withdrawAmountAtoms - feeAtoms
        val finalOutputs = listOf(
            TransferOutputSpec.LockThenTransferCoins(
                destinationAddress = cleanRecipient,
                amountAtoms = netLockedReceiveAtoms,
                lockBlockCount = maturityBlocks
            )
        )

        Result.success(
            PreparedStakingTransactionPlan(
                actionKind = StakingActionKind.WITHDRAW_FROM_DELEGATION,
                poolId = delegation.poolId,
                poolName = poolName.ifBlank { delegation.poolId.take(14) },
                delegationId = delegation.delegationId,
                ownerOrRecipientAddress = cleanRecipient,
                changeAddress = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress },
                amountAtoms = withdrawAmountAtoms,
                feeAtoms = feeAtoms,
                netOutputAtoms = netLockedReceiveAtoms,
                mlChangeAtoms = BigInteger.ZERO,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                maturityLockBlocks = maturityBlocks,
                withdrawInput = withdrawInput,
                outputs = finalOutputs,
                accountId = accountId
            )
        )
    }

    suspend fun signAndBroadcast(
        vaultManager: WalletVaultManager,
        plan: PreparedStakingTransactionPlan,
        unlockedCipher: Cipher? = null
    ): Result<BroadcastTransactionOutcome> = withContext(Dispatchers.IO) {
        val client = apiClient
            ?: return@withContext Result.failure(IllegalStateException("Mintlayer API v2 client not configured."))

        val signedResult = vaultManager.withDecryptedSecret(
            expectedAccountId = plan.accountId.takeIf { it.isNotBlank() },
            unlockedCipher = unlockedCipher
        ) { mnemonic, passphrase ->
            if (plan.actionKind == StakingActionKind.WITHDRAW_FROM_DELEGATION) {
                val wInput = requireNotNull(plan.withdrawInput) { "Missing WithdrawFromDelegation input" }
                cryptoEngine.buildAndSignDelegationWithdraw(
                    mnemonic = mnemonic,
                    passphrase = passphrase,
                    withdrawInput = wInput,
                    extraCoinInputs = plan.selectedCoinInputs,
                    outputs = plan.outputs,
                    inclusionBlockHeight = plan.inclusionBlockHeight
                )
            } else {
                cryptoEngine.buildAndSignTransfer(
                    mnemonic = mnemonic,
                    passphrase = passphrase,
                    inputs = plan.selectedCoinInputs,
                    outputs = plan.outputs,
                    inclusionBlockHeight = plan.inclusionBlockHeight
                )
            }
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
        pendingSpentTracker?.markMlSpent(
            accountId = plan.accountId,
            inputs = plan.selectedCoinInputs,
            spendingTxId = effectiveTxId
        )
        val effectiveDelegationId = signedResult.predictedDelegationId?.takeIf { it.isNotBlank() } ?: plan.delegationId
        val nowMs = System.currentTimeMillis()

        val actionType = when (plan.actionKind) {
            StakingActionKind.CREATE_DELEGATION, StakingActionKind.DELEGATE_STAKING -> WalletTxActionType.STAKED_DELEGATION
            StakingActionKind.WITHDRAW_FROM_DELEGATION -> WalletTxActionType.WITHDRAWN_DELEGATION
        }
        val netDeltaAtoms = when (plan.actionKind) {
            StakingActionKind.CREATE_DELEGATION -> -plan.feeAtoms
            StakingActionKind.DELEGATE_STAKING -> -(plan.amountAtoms + plan.feeAtoms)
            StakingActionKind.WITHDRAW_FROM_DELEGATION -> plan.netOutputAtoms
        }
        val stakingMeta = DecodedStakingTxMeta(
            poolId = plan.poolId,
            delegationId = effectiveDelegationId,
            actionSummary = when (plan.actionKind) {
                StakingActionKind.CREATE_DELEGATION -> "Create Delegation ID on ${plan.poolName}"
                StakingActionKind.DELEGATE_STAKING -> "Delegate ${formatMl(plan.amountAtoms)} ML to ${plan.poolName}"
                StakingActionKind.WITHDRAW_FROM_DELEGATION -> "Withdraw ${formatMl(plan.amountAtoms)} ML from ${plan.poolName}"
            },
            maturityLockNote = if (plan.maturityLockBlocks > 0L) {
                "${String.format(Locale.US, "%,d", plan.maturityLockBlocks)} blocks (~${String.format(Locale.US, "%.1f", plan.estimatedMaturityDays)} days) LockThenTransfer consensus maturity cooldown"
            } else ""
        )

        val decodedInputs = buildList {
            plan.withdrawInput?.let { w ->
                add(
                    DecodedTxInputItem(
                        index = 0,
                        inputType = "WithdrawFromDelegation",
                        address = w.ownerAddress,
                        isOwnDerivedAddress = true,
                        derivedPathLabel = "${w.chainType.pathBranch}/${w.keyIndex}",
                        coinAtoms = w.amountAtoms,
                        delegationId = w.delegationId
                    )
                )
            }
            val offset = if (plan.withdrawInput != null) 1 else 0
            plan.selectedCoinInputs.forEachIndexed { idx, spec ->
                add(
                    DecodedTxInputItem(
                        index = offset + idx,
                        inputType = "UTXO",
                        sourceOutpoint = "${spec.sourceIdHex.take(12)}…:${spec.outputIndex}",
                        address = spec.ownerAddress,
                        isOwnDerivedAddress = true,
                        derivedPathLabel = "${spec.chainType.pathBranch}/${spec.keyIndex}",
                        coinAtoms = spec.coinAtoms
                    )
                )
            }
        }

        val decodedOutputs = plan.outputs.mapIndexed { idx, out ->
            when (out) {
                is TransferOutputSpec.CreateDelegation -> DecodedTxOutputItem(
                    index = idx,
                    outputType = "CreateDelegationId",
                    address = out.ownerAddress,
                    isOwnDerivedAddress = true,
                    poolId = out.poolId,
                    delegationId = effectiveDelegationId
                )
                is TransferOutputSpec.DelegateStaking -> DecodedTxOutputItem(
                    index = idx,
                    outputType = "DelegateStaking",
                    coinAtoms = out.amountAtoms,
                    poolId = plan.poolId,
                    delegationId = out.delegationId
                )
                is TransferOutputSpec.LockThenTransferCoins -> DecodedTxOutputItem(
                    index = idx,
                    outputType = "LockThenTransfer",
                    address = out.destinationAddress,
                    isOwnDerivedAddress = true,
                    coinAtoms = out.amountAtoms,
                    lockSummary = "Locked for ${String.format(Locale.US, "%,d", out.lockBlockCount)} blocks"
                )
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
                    tokenId = out.tokenId,
                    tokenAtoms = out.amountAtoms
                )
                is TransferOutputSpec.CreateOrder -> DecodedTxOutputItem(
                    index = idx,
                    outputType = "CreateOrder",
                    address = out.concludeAddress,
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
        }

        val optimisticRecord = TransactionDetailRecord(
            txId = effectiveTxId,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = nowMs,
            actionType = actionType,
            netMlDeltaAtoms = netDeltaAtoms,
            feeAtoms = plan.feeAtoms,
            counterpartyPrimary = effectiveDelegationId.ifBlank { plan.poolId },
            inputs = decodedInputs,
            outputs = decodedOutputs,
            stakingMeta = stakingMeta,
            memoOrNote = "Broadcast to Mintlayer Mainnet mempool — awaiting block confirmation"
        )

        Result.success(
            BroadcastTransactionOutcome(
                txId = effectiveTxId,
                signedTxHex = signedResult.signedTxHex,
                optimisticMempoolRecord = optimisticRecord
            )
        )
    }

    private suspend fun resolveAndVerifyPoolForDelegation(
        delegationId: String,
        suppliedPoolId: String
    ): Result<String> {
        val cleanSupplied = suppliedPoolId.trim()
        val client = apiClient ?: return Result.success(cleanSupplied)
        val targetPoolId = if (cleanSupplied.isNotBlank()) {
            cleanSupplied
        } else {
            val dlgJson = client.fetchDelegationDetailJson(delegationId)
                ?: return Result.failure(
                    IllegalStateException(
                        "Unable to verify delegation's target staking pool from Mintlayer API v2 before signing; retry when online."
                    )
                )
            dlgJson.optString("pool_id", "").trim().ifBlank {
                return Result.failure(
                    IllegalStateException("Delegation record is missing its staking pool ID; refusing to delegate.")
                )
            }
        }
        return verifyLivePoolActive(targetPoolId).map { targetPoolId }
    }

    private suspend fun verifyLivePoolActive(poolId: String): Result<Unit> {
        val client = apiClient ?: return Result.success(Unit)
        val cleanPool = poolId.trim()
        if (!cleanPool.startsWith("mpool1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanPool).isValidMainnet) {
            return Result.failure(IllegalArgumentException("Target staking pool must be a valid Mainnet mpool1... identifier."))
        }
        val poolJson = client.fetchPoolDetailJson(cleanPool)
            ?: return Result.failure(
                IllegalStateException(
                    "Unable to verify live staking pool status from Mintlayer API v2 before signing; retry when online."
                )
            )
        if (poolJson.optBoolean("decommissioned", false)) {
            return Result.failure(
                IllegalStateException("This staking pool is decommissioned and cannot accept new delegations or stake.")
            )
        }
        val stakerAtoms = parseMlAmountAtoms(poolJson.optJSONObject("staker_balance"), poolJson.opt("staker_balance"))
            ?: parseMlAmountAtoms(poolJson.optJSONObject("pledge"), poolJson.opt("pledge"))
            ?: return Result.failure(
                IllegalStateException("Live staking pool response is missing operator pledge (staker_balance); refusing to delegate.")
            )
        if (stakerAtoms <= BigInteger.ZERO) {
            return Result.failure(
                IllegalStateException("This staking pool has 0 ML operator pledge (decommissioned) and cannot accept new delegations or stake.")
            )
        }
        return Result.success(Unit)
    }

    private fun parseMlAmountAtoms(obj: JSONObject?, raw: Any? = null): BigInteger? {
        val amtObj = obj?.optJSONObject("amount") ?: obj
        if (amtObj != null) {
            amtObj.optString("atoms", "").trim().toBigIntegerOrNull()
                ?.takeIf { it >= BigInteger.ZERO }
                ?.let { return it }
            amtObj.optString("decimal", "").trim().toBigDecimalOrNull()
                ?.takeIf { it >= BigDecimal.ZERO }
                ?.let { return it.multiply(ML_ATOMS_SCALE).setScale(0, RoundingMode.DOWN).toBigInteger() }
        }
        if (raw != null && raw !is JSONObject) {
            val str = raw.toString().trim()
            if (str.isNotEmpty() && !str.equals("null", ignoreCase = true)) {
                if (str.contains(".")) {
                    str.toBigDecimalOrNull()
                        ?.takeIf { it >= BigDecimal.ZERO }
                        ?.let { return it.multiply(ML_ATOMS_SCALE).setScale(0, RoundingMode.DOWN).toBigInteger() }
                } else {
                    str.toBigIntegerOrNull()
                        ?.takeIf { it >= BigInteger.ZERO }
                        ?.let { return it }
                }
            }
        }
        return null
    }

    private suspend fun resolveInclusionHeight(snapshot: NonCustodialWalletSnapshot): Long {
        val tip = snapshot.chainTipHeight.takeIf { it > 0L }
            ?: apiClient?.fetchChainTipHeight()
            ?: 810_000L
        return tip + 1L
    }

    companion object {
        private val DEFAULT_FEE_RATE_ATOMS_PER_KB = BigInteger("100000000000")
        private val ML_ATOMS_SCALE = BigDecimal.TEN.pow(11)
        const val MAINNET_DEFAULT_MATURITY_BLOCKS = 7_200L

        private fun formatMl(atoms: BigInteger): String {
            return String.format(Locale.US, "%,.6f", MintlayerNetwork.atomsBigIntegerToDecimalMl(atoms))
        }
    }
}
