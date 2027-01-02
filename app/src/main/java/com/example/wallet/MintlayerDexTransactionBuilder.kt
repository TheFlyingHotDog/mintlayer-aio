package com.example.wallet

import com.example.data.model.AtomicSwapOrder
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

enum class DexOrderActionKind(val title: String, val shortBadge: String) {
    CREATE_ORDER("Create Limit Order (mordr1)", "CREATE ORDER"),
    FILL_ORDER("Fill Native DEX Order (mordr1)", "FILL ORDER"),
    CONCLUDE_ORDER("Conclude / Cancel Order (mordr1)", "CONCLUDE ORDER")
}

data class DexAssetDescriptor(
    val tokenId: String?, // null = native ML Coin
    val symbol: String,
    val decimals: Int = 11
) {
    val isNativeMl: Boolean get() = tokenId.isNullOrBlank()
}

data class PreparedDexTransactionPlan(
    val actionKind: DexOrderActionKind,
    val orderId: String,
    val giveAsset: DexAssetDescriptor,
    val askAsset: DexAssetDescriptor,
    val giveAmountAtoms: BigInteger,
    val askAmountAtoms: BigInteger,
    val receiveAmountAtoms: BigInteger,
    val filledAskProceedsAtoms: BigInteger = BigInteger.ZERO,
    val destinationAddress: String,
    val changeAddress: String,
    val feeAtoms: BigInteger,
    val mlChangeAtoms: BigInteger,
    val tokenChangeAtoms: BigInteger,
    val estimatedSizeBytes: Long,
    val feeRateAtomsPerKb: BigInteger,
    val inclusionBlockHeight: Long,
    val exchangeRateLabel: String,
    val selectedInputs: List<SpendableUtxoInputSpec> = emptyList(),
    val orderInput: OrderActionInputSpec? = null,
    val outputs: List<TransferOutputSpec> = emptyList(),
    val accountId: String = ""
) {
    val feeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(feeAtoms)
    val giveFormatted: String get() = WalletAssetHolding.formatAtomsWithDecimals(giveAmountAtoms, giveAsset.decimals)
    val askFormatted: String get() = WalletAssetHolding.formatAtomsWithDecimals(askAmountAtoms, askAsset.decimals)
    val receiveFormatted: String
        get() = when (actionKind) {
            DexOrderActionKind.FILL_ORDER -> WalletAssetHolding.formatAtomsWithDecimals(receiveAmountAtoms, giveAsset.decimals)
            DexOrderActionKind.CONCLUDE_ORDER -> WalletAssetHolding.formatAtomsWithDecimals(receiveAmountAtoms, giveAsset.decimals)
            DexOrderActionKind.CREATE_ORDER -> WalletAssetHolding.formatAtomsWithDecimals(askAmountAtoms, askAsset.decimals)
        }
}

/**
 * End-to-end Mintlayer Mainnet Native DEX (`mordr1`) transaction builder supporting:
 *  - `CreateOrder`: Locks native ML or MLS-01 UTXOs at an exact give/ask price ratio.
 *  - `FillOrder`: Fills full or partial resting `mordr1...` orders (`fill_amount_in_ask_currency`).
 *  - `ConcludeOrder`: Cancels/concludes the user's open `mordr1...` order to reclaim locked UTXOs.
 */
class MintlayerDexTransactionBuilder(
    private val cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
    private val apiClient: MintlayerApiV2Client? = null,
    val pendingSpentTracker: PendingSpentUtxoTracker? = null
) {

    suspend fun prepareCreateOrder(
        snapshot: NonCustodialWalletSnapshot,
        giveAsset: DexAssetDescriptor,
        giveAmountAtoms: BigInteger,
        askAsset: DexAssetDescriptor,
        askAmountAtoms: BigInteger,
        concludeAddress: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedDexTransactionPlan> = withContext(Dispatchers.IO) {
        if (giveAmountAtoms <= BigInteger.ZERO || askAmountAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("Give and Ask amounts must both be greater than 0."))
        }
        if (giveAsset.isNativeMl == askAsset.isNativeMl &&
            (giveAsset.isNativeMl || giveAsset.tokenId.equals(askAsset.tokenId, ignoreCase = true))
        ) {
            return@withContext Result.failure(IllegalArgumentException("Give and Ask currencies must be different assets."))
        }
        val cleanConclude = concludeAddress.trim()
        if (!cleanConclude.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanConclude).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Destination/conclude address must be a valid Mainnet mtc1... address."))
        }
        if (!giveAsset.isNativeMl && !MintlayerBech32mCodec.validate(giveAsset.tokenId!!).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Give token ID must be a valid Mainnet mmltk1... identifier."))
        }
        if (!askAsset.isNativeMl && !MintlayerBech32mCodec.validate(askAsset.tokenId!!).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Ask token ID must be a valid Mainnet mmltk1... identifier."))
        }

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }

        val createOrderOut = TransferOutputSpec.CreateOrder(
            askAmountAtoms = askAmountAtoms,
            askTokenId = askAsset.tokenId?.takeIf { it.isNotBlank() },
            giveAmountAtoms = giveAmountAtoms,
            giveTokenId = giveAsset.tokenId?.takeIf { it.isNotBlank() },
            concludeAddress = cleanConclude
        )

        val availableCreateUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snapshot.spendableUtxos)
            ?: snapshot.spendableUtxos
        val selectedTokens = ArrayList<SpendableUtxoInputSpec>()
        var tokenSum = BigInteger.ZERO
        if (!giveAsset.isNativeMl) {
            val tokenUtxos = availableCreateUtxos
                .filter {
                    !it.isUntransferredIssueNft &&
                        it.tokenId.equals(giveAsset.tokenId, ignoreCase = true) &&
                        it.tokenAtoms > BigInteger.ZERO
                }
                .sortedByDescending { it.tokenAtoms }
            for (u in tokenUtxos) {
                selectedTokens.add(u)
                tokenSum += u.tokenAtoms
                if (tokenSum >= giveAmountAtoms) break
            }
            if (tokenSum < giveAmountAtoms) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Insufficient spendable ${giveAsset.symbol}. Need ${WalletAssetHolding.formatAtomsWithDecimals(giveAmountAtoms, giveAsset.decimals)}, available ${WalletAssetHolding.formatAtomsWithDecimals(tokenSum, giveAsset.decimals)}."
                    )
                )
            }
        }
        val tokenChangeAtoms = if (!giveAsset.isNativeMl) (tokenSum - giveAmountAtoms).max(BigInteger.ZERO) else BigInteger.ZERO

        val coinUtxos = availableCreateUtxos
            .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
            .sortedByDescending { it.coinAtoms }
        val mlRequiredForOrder = if (giveAsset.isNativeMl) giveAmountAtoms else BigInteger.ZERO

        val selectedCoins = ArrayList<SpendableUtxoInputSpec>()
        var coinSum = BigInteger.ZERO
        var estBytes = 340L
        var feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

        for (u in coinUtxos) {
            selectedCoins.add(u)
            coinSum += u.coinAtoms
            val candidateInputs = selectedTokens + selectedCoins
            val candidateOutputs = buildList {
                add(createOrderOut)
                if (tokenChangeAtoms > BigInteger.ZERO && !giveAsset.isNativeMl) {
                    add(TransferOutputSpec.TokenTransfer(changeAddr, giveAsset.tokenId!!, tokenChangeAtoms))
                }
                val remMl = (coinSum - mlRequiredForOrder).max(BigInteger.ZERO)
                if (remMl > BigInteger.ZERO) {
                    add(TransferOutputSpec.CoinTransfer(changeAddr, remMl))
                }
            }
            estBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(candidateInputs, candidateOutputs)
            }.getOrDefault(260L + candidateInputs.size * 115L + candidateOutputs.size * 56L)
            feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
            if (coinSum >= mlRequiredForOrder + feeAtoms) break
        }

        if (coinSum < mlRequiredForOrder + feeAtoms) {
            // Retry exact no-ML-change size when sweeping max ML into CreateOrder near 1 KB boundaries
            val noMlChangeInputs = selectedTokens + selectedCoins
            val noMlChangeOutputs = buildList {
                add(createOrderOut)
                if (tokenChangeAtoms > BigInteger.ZERO && !giveAsset.isNativeMl) {
                    add(TransferOutputSpec.TokenTransfer(changeAddr, giveAsset.tokenId!!, tokenChangeAtoms))
                }
            }
            val noMlChangeBytes = runCatching {
                cryptoEngine.estimateTransferSizeBytes(noMlChangeInputs, noMlChangeOutputs)
            }.getOrDefault(230L + noMlChangeInputs.size * 115L + noMlChangeOutputs.size * 56L)
            val noMlChangeFee = MintlayerTransactionBuilder.computeFeeAtoms(noMlChangeBytes, feeRate)
            if (coinSum < mlRequiredForOrder + noMlChangeFee) {
                val needAtoms = mlRequiredForOrder + noMlChangeFee
                return@withContext Result.failure(
                    IllegalStateException(
                        "Insufficient spendable ML for order + network fee. Need ${formatMl(needAtoms)} ML (incl. ${formatMl(noMlChangeFee)} ML fee), available ${formatMl(coinSum)} ML."
                    )
                )
            }
            estBytes = noMlChangeBytes
            feeAtoms = coinSum - mlRequiredForOrder
        }

        val finalInputs = selectedTokens + selectedCoins
        val mlChangeAtoms = (coinSum - mlRequiredForOrder - feeAtoms).max(BigInteger.ZERO)
        val finalOutputs = buildList {
            add(createOrderOut)
            if (tokenChangeAtoms > BigInteger.ZERO && !giveAsset.isNativeMl) {
                add(TransferOutputSpec.TokenTransfer(changeAddr, giveAsset.tokenId!!, tokenChangeAtoms))
            }
            if (mlChangeAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.CoinTransfer(changeAddr, mlChangeAtoms))
            }
        }
        val predictedOrderId = runCatching { cryptoEngine.predictOrderId(finalInputs) }.getOrDefault("")
        val rateLabel = computeExchangeRateLabel(giveAsset, giveAmountAtoms, askAsset, askAmountAtoms)

        Result.success(
            PreparedDexTransactionPlan(
                actionKind = DexOrderActionKind.CREATE_ORDER,
                orderId = predictedOrderId,
                giveAsset = giveAsset,
                askAsset = askAsset,
                giveAmountAtoms = giveAmountAtoms,
                askAmountAtoms = askAmountAtoms,
                receiveAmountAtoms = askAmountAtoms,
                destinationAddress = cleanConclude,
                changeAddress = changeAddr,
                feeAtoms = feeAtoms,
                mlChangeAtoms = mlChangeAtoms,
                tokenChangeAtoms = tokenChangeAtoms,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                exchangeRateLabel = rateLabel,
                selectedInputs = finalInputs,
                orderInput = null,
                outputs = finalOutputs,
                accountId = accountId
            )
        )
    }

    suspend fun prepareFillOrder(
        snapshot: NonCustodialWalletSnapshot,
        order: AtomicSwapOrder,
        fillAmountInAskAtoms: BigInteger,
        receiveDestination: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedDexTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanOrderId = order.orderIdBech32.trim()
        if (!cleanOrderId.startsWith("mordr1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanOrderId).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Order ID must be a valid Mainnet mordr1... identifier."))
        }
        val cleanDest = receiveDestination.trim()
        if (!cleanDest.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanDest).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Receive address must be a valid Mainnet mtc1... address."))
        }
        if (fillAmountInAskAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("Fill amount must be greater than 0."))
        }

        // Resolve authoritative live order state from GET /api/v2/order/{id}; fail closed when online client cannot verify
        val liveJson = if (apiClient != null) {
            apiClient.fetchOrderDetailJson(cleanOrderId)
                ?: return@withContext Result.failure(
                    IllegalStateException(
                        "Unable to verify live on-chain order state (nonce, remaining balance, and frozen status) from Mintlayer API v2; refusing to sign FillOrder with stale data."
                    )
                )
        } else {
            null
        }
        if (liveJson != null && MintlayerApiV2Client.isOrderConcluded(liveJson)) {
            return@withContext Result.failure(IllegalStateException("This order is already concluded on-chain and cannot be filled."))
        }
        if (liveJson != null && MintlayerApiV2Client.isOrderFrozen(liveJson)) {
            return@withContext Result.failure(IllegalStateException("This order is frozen on-chain and cannot be filled."))
        }
        if (liveJson == null) {
            if (order.htlcState.startsWith("CONCLUDED", ignoreCase = true)) {
                return@withContext Result.failure(IllegalStateException("This order is already concluded on-chain and cannot be filled."))
            }
            if (order.htlcState.startsWith("FROZEN", ignoreCase = true)) {
                return@withContext Result.failure(IllegalStateException("This order is frozen on-chain and cannot be filled."))
            }
            if (order.htlcState.startsWith("FILLED", ignoreCase = true)) {
                return@withContext Result.failure(IllegalStateException("This order has no remaining unfilled balance."))
            }
        }
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val parsed = parseOrderStateFromJsonOrFallback(liveJson, order, inclusionHeight)
            .getOrElse { return@withContext Result.failure(it) }

        if (parsed.orderInfo.askBalanceAtoms <= BigInteger.ZERO || parsed.orderInfo.giveBalanceAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalStateException("This order has no remaining unfilled balance."))
        }
        if (fillAmountInAskAtoms > parsed.orderInfo.askBalanceAtoms) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Fill amount exceeds order remaining ask balance (${WalletAssetHolding.formatAtomsWithDecimals(parsed.orderInfo.askBalanceAtoms, parsed.askAsset.decimals)} ${parsed.askAsset.symbol})."
                )
            )
        }

        // Proportional give output received by the taker: floor(fill_ask * initially_given / initially_asked)
        val receivedGiveAtoms = if (parsed.orderInfo.initiallyAskedAtoms > BigInteger.ZERO) {
            fillAmountInAskAtoms.multiply(parsed.orderInfo.initiallyGivenAtoms)
                .divide(parsed.orderInfo.initiallyAskedAtoms)
                .min(parsed.orderInfo.giveBalanceAtoms)
        } else {
            BigInteger.ZERO
        }
        if (receivedGiveAtoms <= BigInteger.ZERO) {
            return@withContext Result.failure(IllegalArgumentException("Fill amount is too small to yield at least 1 atom of ${parsed.giveAsset.symbol}."))
        }

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }

        // Select taker's ask-currency UTXOs to pay `fillAmountInAskAtoms`
        val availableFillUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snapshot.spendableUtxos)
            ?: snapshot.spendableUtxos
        val selectedTokens = ArrayList<SpendableUtxoInputSpec>()
        var tokenSum = BigInteger.ZERO
        if (!parsed.askAsset.isNativeMl) {
            val tokenUtxos = availableFillUtxos
                .filter {
                    !it.isUntransferredIssueNft &&
                        it.tokenId.equals(parsed.askAsset.tokenId, ignoreCase = true) &&
                        it.tokenAtoms > BigInteger.ZERO
                }
                .sortedByDescending { it.tokenAtoms }
            for (u in tokenUtxos) {
                selectedTokens.add(u)
                tokenSum += u.tokenAtoms
                if (tokenSum >= fillAmountInAskAtoms) break
            }
            if (tokenSum < fillAmountInAskAtoms) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Insufficient spendable ${parsed.askAsset.symbol} to fill order. Need ${WalletAssetHolding.formatAtomsWithDecimals(fillAmountInAskAtoms, parsed.askAsset.decimals)}, available ${WalletAssetHolding.formatAtomsWithDecimals(tokenSum, parsed.askAsset.decimals)}."
                    )
                )
            }
        }
        val tokenChangeAtoms = if (!parsed.askAsset.isNativeMl) (tokenSum - fillAmountInAskAtoms).max(BigInteger.ZERO) else BigInteger.ZERO

        // Select ML coin UTXOs to cover ask payment (if asking ML) + network fee
        val coinUtxos = availableFillUtxos
            .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
            .sortedByDescending { it.coinAtoms }
        val mlRequiredForFill = if (parsed.askAsset.isNativeMl) fillAmountInAskAtoms else BigInteger.ZERO

        val fillInputSpec = OrderActionInputSpec.FillOrder(
            orderId = cleanOrderId,
            fillAmountInAskAtoms = fillAmountInAskAtoms,
            destinationAddress = cleanDest,
            nonce = parsed.nextNonce,
            orderInfo = parsed.orderInfo
        )

        val selectedCoins = ArrayList<SpendableUtxoInputSpec>()
        var coinSum = BigInteger.ZERO
        var estBytes = 360L
        var feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

        for (u in coinUtxos) {
            selectedCoins.add(u)
            coinSum += u.coinAtoms
            val candidateInputs = selectedTokens + selectedCoins
            val candidateOutputs = buildFillOutputs(
                giveAsset = parsed.giveAsset,
                receivedGiveAtoms = receivedGiveAtoms,
                askAsset = parsed.askAsset,
                tokenChangeAtoms = tokenChangeAtoms,
                mlChangeAtoms = (coinSum - mlRequiredForFill).max(BigInteger.ZERO),
                destinationAddress = cleanDest,
                changeAddress = changeAddr
            )
            estBytes = runCatching {
                cryptoEngine.estimateOrderActionSizeBytes(fillInputSpec, candidateInputs, candidateOutputs, inclusionHeight)
            }.getOrDefault(280L + candidateInputs.size * 115L + candidateOutputs.size * 56L)
            feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
            if (coinSum >= mlRequiredForFill + feeAtoms) break
        }

        if (coinSum < mlRequiredForFill + feeAtoms) {
            // Retry exact no-ML-change size when sweeping max ML into FillOrder near 1 KB boundaries
            val noMlChangeInputs = selectedTokens + selectedCoins
            val noMlChangeOutputs = buildFillOutputs(
                giveAsset = parsed.giveAsset,
                receivedGiveAtoms = receivedGiveAtoms,
                askAsset = parsed.askAsset,
                tokenChangeAtoms = tokenChangeAtoms,
                mlChangeAtoms = BigInteger.ZERO,
                destinationAddress = cleanDest,
                changeAddress = changeAddr
            )
            val noMlChangeBytes = runCatching {
                cryptoEngine.estimateOrderActionSizeBytes(fillInputSpec, noMlChangeInputs, noMlChangeOutputs, inclusionHeight)
            }.getOrDefault(250L + noMlChangeInputs.size * 115L + noMlChangeOutputs.size * 56L)
            val noMlChangeFee = MintlayerTransactionBuilder.computeFeeAtoms(noMlChangeBytes, feeRate)
            if (coinSum < mlRequiredForFill + noMlChangeFee) {
                val needAtoms = mlRequiredForFill + noMlChangeFee
                return@withContext Result.failure(
                    IllegalStateException(
                        "Insufficient spendable ML to fill order + fee. Need ${formatMl(needAtoms)} ML (incl. ${formatMl(noMlChangeFee)} ML fee), available ${formatMl(coinSum)} ML."
                    )
                )
            }
            estBytes = noMlChangeBytes
            feeAtoms = coinSum - mlRequiredForFill
        }

        val finalInputs = selectedTokens + selectedCoins
        val mlChangeAtoms = (coinSum - mlRequiredForFill - feeAtoms).max(BigInteger.ZERO)
        val finalOutputs = buildFillOutputs(
            giveAsset = parsed.giveAsset,
            receivedGiveAtoms = receivedGiveAtoms,
            askAsset = parsed.askAsset,
            tokenChangeAtoms = tokenChangeAtoms,
            mlChangeAtoms = mlChangeAtoms,
            destinationAddress = cleanDest,
            changeAddress = changeAddr
        )
        val rateLabel = computeExchangeRateLabel(parsed.giveAsset, receivedGiveAtoms, parsed.askAsset, fillAmountInAskAtoms)

        Result.success(
            PreparedDexTransactionPlan(
                actionKind = DexOrderActionKind.FILL_ORDER,
                orderId = cleanOrderId,
                giveAsset = parsed.giveAsset,
                askAsset = parsed.askAsset,
                giveAmountAtoms = receivedGiveAtoms,
                askAmountAtoms = fillAmountInAskAtoms,
                receiveAmountAtoms = receivedGiveAtoms,
                destinationAddress = cleanDest,
                changeAddress = changeAddr,
                feeAtoms = feeAtoms,
                mlChangeAtoms = mlChangeAtoms,
                tokenChangeAtoms = tokenChangeAtoms,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                exchangeRateLabel = rateLabel,
                selectedInputs = finalInputs,
                orderInput = fillInputSpec,
                outputs = finalOutputs,
                accountId = accountId
            )
        )
    }

    suspend fun prepareConcludeOrder(
        snapshot: NonCustodialWalletSnapshot,
        ownOrder: WalletDexLockedOrder,
        reclaimDestination: String = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress },
        feeRateOverrideAtomsPerKb: BigInteger? = null,
        accountId: String = ""
    ): Result<PreparedDexTransactionPlan> = withContext(Dispatchers.IO) {
        val cleanOrderId = ownOrder.orderId.trim()
        if (!cleanOrderId.startsWith("mordr1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanOrderId).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Order ID must be a valid Mainnet mordr1... identifier."))
        }
        val cleanDest = reclaimDestination.trim()
        if (!cleanDest.startsWith("mtc1", ignoreCase = true) || !MintlayerBech32mCodec.validate(cleanDest).isValidMainnet) {
            return@withContext Result.failure(IllegalArgumentException("Reclaim destination must be a valid Mainnet mtc1... address."))
        }

        val liveJson = if (apiClient != null) {
            apiClient.fetchOrderDetailJson(cleanOrderId)
                ?: return@withContext Result.failure(
                    IllegalStateException(
                        "Unable to verify live on-chain order state (nonce and remaining balances) from Mintlayer API v2; refusing to sign ConcludeOrder with stale data."
                    )
                )
        } else {
            null
        }
        if (liveJson != null && MintlayerApiV2Client.isOrderConcluded(liveJson)) {
            return@withContext Result.failure(IllegalStateException("This order has already been concluded on-chain."))
        }
        val inclusionHeight = resolveInclusionHeight(snapshot)
        val parsed = parseOwnOrderStateFromJsonOrFallback(liveJson, ownOrder, inclusionHeight)
            .getOrElse { return@withContext Result.failure(it) }

        val ownerDerived = snapshot.derivedAddresses.firstOrNull {
            it.address.equals(parsed.concludeDestination, ignoreCase = true)
        } ?: return@withContext Result.failure(
            IllegalStateException("Conclude key (${parsed.concludeDestination.take(16)}…) does not belong to this HD wallet.")
        )

        val feeRate = feeRateOverrideAtomsPerKb
            ?: apiClient?.fetchFeeRateAtomsPerKb(1)
            ?: DEFAULT_FEE_RATE_ATOMS_PER_KB
        val changeAddr = snapshot.nextUnusedChangeAddress.ifBlank { snapshot.primaryReceiveAddress }

        val concludeInputSpec = OrderActionInputSpec.ConcludeOrder(
            orderId = cleanOrderId,
            nonce = parsed.nextNonce,
            concludeAddress = ownerDerived.address,
            chainType = ownerDerived.chainType,
            keyIndex = ownerDerived.index,
            orderInfo = parsed.orderInfo
        )

        val remGive = parsed.orderInfo.giveBalanceAtoms
        val filledAsk = (parsed.orderInfo.initiallyAskedAtoms - parsed.orderInfo.askBalanceAtoms).max(BigInteger.ZERO)
        if (remGive <= BigInteger.ZERO && filledAsk <= BigInteger.ZERO) {
            return@withContext Result.failure(
                IllegalStateException("Order has no remaining unfilled balance or filled proceeds to reclaim.")
            )
        }
        val isGivingMl = parsed.giveAsset.isNativeMl
        val isAskingMl = parsed.askAsset.isNativeMl
        val orderMlPool = (if (isGivingMl) remGive else BigInteger.ZERO) +
            (if (isAskingMl) filledAsk else BigInteger.ZERO)

        // If reclaiming ML (unfilled give ML or filled ask ML proceeds), fee can be deducted from order ML; otherwise pick a spendable ML UTXO for fee
        val extraCoins = ArrayList<SpendableUtxoInputSpec>()
        var extraCoinSum = BigInteger.ZERO
        var estBytes = 320L
        var feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)

        if (orderMlPool > feeAtoms) {
            val candidateOut = buildConcludeOutputs(
                giveAsset = parsed.giveAsset,
                remGiveAtoms = remGive,
                askAsset = parsed.askAsset,
                filledAskAtoms = filledAsk,
                extraCoinSum = BigInteger.ZERO,
                feeAtoms = feeAtoms,
                reclaimDest = cleanDest,
                changeAddr = changeAddr
            )
            estBytes = runCatching {
                cryptoEngine.estimateOrderActionSizeBytes(concludeInputSpec, emptyList(), candidateOut, inclusionHeight)
            }.getOrDefault(320L)
            feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
        }

        if (orderMlPool <= feeAtoms) {
            val availableConcludeUtxos = pendingSpentTracker?.filterUnspentMl(accountId, snapshot.spendableUtxos)
                ?: snapshot.spendableUtxos
            val coinUtxos = availableConcludeUtxos
                .filter { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }
                .sortedByDescending { it.coinAtoms }
            for (u in coinUtxos) {
                extraCoins.add(u)
                extraCoinSum += u.coinAtoms
                val candidateOuts = buildConcludeOutputs(
                    giveAsset = parsed.giveAsset,
                    remGiveAtoms = remGive,
                    askAsset = parsed.askAsset,
                    filledAskAtoms = filledAsk,
                    extraCoinSum = extraCoinSum,
                    feeAtoms = feeAtoms,
                    reclaimDest = cleanDest,
                    changeAddr = changeAddr
                )
                estBytes = runCatching {
                    cryptoEngine.estimateOrderActionSizeBytes(concludeInputSpec, extraCoins, candidateOuts, inclusionHeight)
                }.getOrDefault(320L + extraCoins.size * 115L)
                feeAtoms = MintlayerTransactionBuilder.computeFeeAtoms(estBytes, feeRate)
                val totalMlAvail = orderMlPool + extraCoinSum
                if (totalMlAvail >= feeAtoms) break
            }
        }

        val totalMlPool = orderMlPool + extraCoinSum
        if (totalMlPool < feeAtoms) {
            return@withContext Result.failure(
                IllegalStateException("Insufficient ML to cover ConcludeOrder network fee (${formatMl(feeAtoms)} ML).")
            )
        }

        val finalConclude = computeConcludeOutputsAndSplit(
            giveAsset = parsed.giveAsset,
            remGiveAtoms = remGive,
            askAsset = parsed.askAsset,
            filledAskAtoms = filledAsk,
            extraCoinSum = extraCoinSum,
            feeAtoms = feeAtoms,
            reclaimDest = cleanDest,
            changeAddr = changeAddr
        )
        val finalOutputs = finalConclude.outputs
        if (remGive <= BigInteger.ZERO && filledAsk <= BigInteger.ZERO) {
            return@withContext Result.failure(
                IllegalStateException("Order has no remaining reclaimable balance to conclude.")
            )
        }
        val netReclaimed = when {
            isGivingMl && !isAskingMl -> finalConclude.reclaimMlAtoms
            isGivingMl -> remGive.min(finalConclude.reclaimMlAtoms)
            else -> remGive
        }
        val netFilledAskProceeds = when {
            isAskingMl && !isGivingMl -> finalConclude.reclaimMlAtoms
            isAskingMl -> (finalConclude.reclaimMlAtoms - netReclaimed).max(BigInteger.ZERO)
            else -> filledAsk
        }
        val mlChange = finalConclude.changeMlAtoms
        val summaryLabel = if (filledAsk > BigInteger.ZERO) {
            "Reclaim ${parsed.giveAsset.symbol} + ${WalletAssetHolding.formatAtomsWithDecimals(netFilledAskProceeds, parsed.askAsset.decimals)} ${parsed.askAsset.symbol} proceeds"
        } else {
            "Reclaim unfilled ${parsed.giveAsset.symbol}"
        }

        Result.success(
            PreparedDexTransactionPlan(
                actionKind = DexOrderActionKind.CONCLUDE_ORDER,
                orderId = cleanOrderId,
                giveAsset = parsed.giveAsset,
                askAsset = parsed.askAsset,
                giveAmountAtoms = remGive,
                askAmountAtoms = parsed.orderInfo.askBalanceAtoms,
                receiveAmountAtoms = netReclaimed,
                filledAskProceedsAtoms = netFilledAskProceeds,
                destinationAddress = cleanDest,
                changeAddress = changeAddr,
                feeAtoms = feeAtoms,
                mlChangeAtoms = mlChange,
                tokenChangeAtoms = BigInteger.ZERO,
                estimatedSizeBytes = estBytes,
                feeRateAtomsPerKb = feeRate,
                inclusionBlockHeight = inclusionHeight,
                exchangeRateLabel = summaryLabel,
                selectedInputs = extraCoins,
                orderInput = concludeInputSpec,
                outputs = finalOutputs,
                accountId = accountId
            )
        )
    }

    suspend fun signAndBroadcast(
        vaultManager: WalletVaultManager,
        plan: PreparedDexTransactionPlan,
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
            val ordIn = plan.orderInput
            if (ordIn == null) {
                cryptoEngine.buildAndSignTransfer(
                    mnemonic = mnemonic,
                    passphrase = passphrase,
                    inputs = plan.selectedInputs,
                    outputs = plan.outputs,
                    inclusionBlockHeight = plan.inclusionBlockHeight
                )
            } else {
                cryptoEngine.buildAndSignOrderAction(
                    mnemonic = mnemonic,
                    passphrase = passphrase,
                    orderInput = ordIn,
                    utxoInputs = plan.selectedInputs,
                    outputs = plan.outputs,
                    inclusionBlockHeight = plan.inclusionBlockHeight
                )
            }
        }.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val broadcastRes = client.submitSignedTransaction(
            signedTxHex = signedResult.signedTxHex,
            expectedTxId = signedResult.txId
        )
        val broadcastTxId = broadcastRes.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val effectiveTxId = broadcastTxId.ifBlank { signedResult.txId }
        pendingSpentTracker?.markMlSpent(
            accountId = plan.accountId,
            inputs = plan.selectedInputs,
            spendingTxId = effectiveTxId
        )
        val effectiveOrderId = signedResult.predictedOrderId?.takeIf { it.isNotBlank() } ?: plan.orderId
        val nowMs = System.currentTimeMillis()

        val (actionType, netMlDelta, dexMeta) = when (plan.actionKind) {
            DexOrderActionKind.CREATE_ORDER -> Triple(
                WalletTxActionType.DEX_ORDER_CREATE,
                -(if (plan.giveAsset.isNativeMl) plan.giveAmountAtoms else BigInteger.ZERO) - plan.feeAtoms,
                DecodedDexTxMeta(
                    orderId = effectiveOrderId,
                    actionSummary = "Create Limit Order (${plan.exchangeRateLabel})",
                    giveAssetLabel = "${plan.giveFormatted} ${plan.giveAsset.symbol}",
                    askAssetLabel = "${plan.askFormatted} ${plan.askAsset.symbol}"
                )
            )
            DexOrderActionKind.FILL_ORDER -> {
                val mlOut = if (plan.askAsset.isNativeMl) plan.askAmountAtoms else BigInteger.ZERO
                val mlIn = if (plan.giveAsset.isNativeMl) plan.receiveAmountAtoms else BigInteger.ZERO
                Triple(
                    WalletTxActionType.DEX_ORDER_FILL,
                    mlIn - mlOut - plan.feeAtoms,
                    DecodedDexTxMeta(
                        orderId = effectiveOrderId,
                        actionSummary = "Fill DEX Order (${plan.exchangeRateLabel})",
                        giveAssetLabel = "Paid ${plan.askFormatted} ${plan.askAsset.symbol}",
                        askAssetLabel = "Received ${plan.receiveFormatted} ${plan.giveAsset.symbol}"
                    )
                )
            }
            DexOrderActionKind.CONCLUDE_ORDER -> {
                val orderMlTotal = (if (plan.giveAsset.isNativeMl) plan.giveAmountAtoms else BigInteger.ZERO) +
                    (if (plan.askAsset.isNativeMl) (plan.orderInput?.let { oi ->
                        when (oi) {
                            is OrderActionInputSpec.ConcludeOrder ->
                                (oi.orderInfo.initiallyAskedAtoms - oi.orderInfo.askBalanceAtoms).max(BigInteger.ZERO)
                            else -> BigInteger.ZERO
                        }
                    } ?: BigInteger.ZERO) else BigInteger.ZERO)
                val proceedsLabel = if (plan.filledAskProceedsAtoms > BigInteger.ZERO) {
                    "Proceeds +${WalletAssetHolding.formatAtomsWithDecimals(plan.filledAskProceedsAtoms, plan.askAsset.decimals)} ${plan.askAsset.symbol}"
                } else {
                    plan.askAsset.symbol
                }
                Triple(
                    WalletTxActionType.DEX_ORDER_CONCLUDE,
                    orderMlTotal - plan.feeAtoms,
                    DecodedDexTxMeta(
                        orderId = effectiveOrderId,
                        actionSummary = "Conclude / Cancel Order",
                        giveAssetLabel = "Reclaimed ${plan.receiveFormatted} ${plan.giveAsset.symbol}",
                        askAssetLabel = proceedsLabel
                    )
                )
            }
        }

        val tokenDeltas = buildList {
            when (plan.actionKind) {
                DexOrderActionKind.CREATE_ORDER -> {
                    if (!plan.giveAsset.isNativeMl) {
                        add(WalletTxTokenDelta(plan.giveAsset.tokenId!!, plan.giveAsset.symbol, plan.giveAsset.decimals, -plan.giveAmountAtoms))
                    }
                }
                DexOrderActionKind.FILL_ORDER -> {
                    if (!plan.askAsset.isNativeMl) {
                        add(WalletTxTokenDelta(plan.askAsset.tokenId!!, plan.askAsset.symbol, plan.askAsset.decimals, -plan.askAmountAtoms))
                    }
                    if (!plan.giveAsset.isNativeMl) {
                        add(WalletTxTokenDelta(plan.giveAsset.tokenId!!, plan.giveAsset.symbol, plan.giveAsset.decimals, plan.receiveAmountAtoms))
                    }
                }
                DexOrderActionKind.CONCLUDE_ORDER -> {
                    if (!plan.giveAsset.isNativeMl && plan.receiveAmountAtoms > BigInteger.ZERO) {
                        add(WalletTxTokenDelta(plan.giveAsset.tokenId!!, plan.giveAsset.symbol, plan.giveAsset.decimals, plan.receiveAmountAtoms))
                    }
                    if (!plan.askAsset.isNativeMl && plan.filledAskProceedsAtoms > BigInteger.ZERO) {
                        add(WalletTxTokenDelta(plan.askAsset.tokenId!!, plan.askAsset.symbol, plan.askAsset.decimals, plan.filledAskProceedsAtoms))
                    }
                }
            }
        }

        val optimisticRecord = TransactionDetailRecord(
            txId = effectiveTxId,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = nowMs,
            actionType = actionType,
            netMlDeltaAtoms = netMlDelta,
            feeAtoms = plan.feeAtoms,
            counterpartyPrimary = effectiveOrderId.ifBlank { plan.destinationAddress },
            tokenDeltas = tokenDeltas,
            dexMeta = dexMeta,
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

    private fun buildFillOutputs(
        giveAsset: DexAssetDescriptor,
        receivedGiveAtoms: BigInteger,
        askAsset: DexAssetDescriptor,
        tokenChangeAtoms: BigInteger,
        mlChangeAtoms: BigInteger,
        destinationAddress: String,
        changeAddress: String
    ): List<TransferOutputSpec> = buildList {
        // Output receiving the filled give-currency
        if (giveAsset.isNativeMl) {
            add(TransferOutputSpec.CoinTransfer(destinationAddress, receivedGiveAtoms))
        } else {
            add(TransferOutputSpec.TokenTransfer(destinationAddress, giveAsset.tokenId!!, receivedGiveAtoms))
        }
        if (tokenChangeAtoms > BigInteger.ZERO && !askAsset.isNativeMl) {
            add(TransferOutputSpec.TokenTransfer(changeAddress, askAsset.tokenId!!, tokenChangeAtoms))
        }
        if (mlChangeAtoms > BigInteger.ZERO) {
            add(TransferOutputSpec.CoinTransfer(changeAddress, mlChangeAtoms))
        }
    }

    private data class ConcludeSplitResult(
        val outputs: List<TransferOutputSpec>,
        val reclaimMlAtoms: BigInteger,
        val changeMlAtoms: BigInteger
    )

    /**
     * Strictly separates reclaimed order ML (`<= orderMlAtoms`) sent to [reclaimDest] from any
     * excess fee-funding UTXO change returned to [changeAddr], preventing wallet UTXO funds from
     * ever being swept to an external [reclaimDest].
     */
    private fun computeConcludeOutputsAndSplit(
        giveAsset: DexAssetDescriptor,
        remGiveAtoms: BigInteger,
        askAsset: DexAssetDescriptor,
        filledAskAtoms: BigInteger,
        extraCoinSum: BigInteger,
        feeAtoms: BigInteger,
        reclaimDest: String,
        changeAddr: String
    ): ConcludeSplitResult {
        val orderMlAtoms = (if (giveAsset.isNativeMl) remGiveAtoms else BigInteger.ZERO) +
            (if (askAsset.isNativeMl) filledAskAtoms else BigInteger.ZERO)
        val feeFromExtra = feeAtoms.min(extraCoinSum)
        val remainingFeeFromOrder = (feeAtoms - feeFromExtra).max(BigInteger.ZERO)
        val reclaimMlAtoms = (orderMlAtoms - remainingFeeFromOrder).max(BigInteger.ZERO)
        val changeMlAtoms = (extraCoinSum - feeFromExtra).max(BigInteger.ZERO)

        val outputs = buildList {
            if (!giveAsset.isNativeMl && remGiveAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.TokenTransfer(reclaimDest, giveAsset.tokenId!!, remGiveAtoms))
            }
            if (!askAsset.isNativeMl && filledAskAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.TokenTransfer(reclaimDest, askAsset.tokenId!!, filledAskAtoms))
            }
            if (reclaimMlAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.CoinTransfer(reclaimDest, reclaimMlAtoms))
            }
            if (changeMlAtoms > BigInteger.ZERO) {
                add(TransferOutputSpec.CoinTransfer(changeAddr, changeMlAtoms))
            }
        }
        return ConcludeSplitResult(
            outputs = outputs,
            reclaimMlAtoms = reclaimMlAtoms,
            changeMlAtoms = changeMlAtoms
        )
    }

    private fun buildConcludeOutputs(
        giveAsset: DexAssetDescriptor,
        remGiveAtoms: BigInteger,
        askAsset: DexAssetDescriptor,
        filledAskAtoms: BigInteger,
        extraCoinSum: BigInteger,
        feeAtoms: BigInteger,
        reclaimDest: String,
        changeAddr: String
    ): List<TransferOutputSpec> = computeConcludeOutputsAndSplit(
        giveAsset = giveAsset,
        remGiveAtoms = remGiveAtoms,
        askAsset = askAsset,
        filledAskAtoms = filledAskAtoms,
        extraCoinSum = extraCoinSum,
        feeAtoms = feeAtoms,
        reclaimDest = reclaimDest,
        changeAddr = changeAddr
    ).outputs

    private data class ResolvedOrderState(
        val giveAsset: DexAssetDescriptor,
        val askAsset: DexAssetDescriptor,
        val concludeDestination: String,
        val nextNonce: Long,
        val orderInfo: OrderAdditionalInfoSpec
    )

    private suspend fun resolveTokenDecimalsOrNull(tokenId: String): Int? {
        val client = apiClient ?: return null
        val cached = client.peekCachedTokenMetadata(tokenId)
        if (cached != null) return cached.numberOfDecimals.coerceIn(0, 18)
        val resolved = runCatching { client.resolveTokenMetadata(tokenId) }.getOrNull() ?: return null
        return if (client.peekCachedTokenMetadata(tokenId) != null || resolved.symbol.isNotBlank()) {
            resolved.numberOfDecimals.coerceIn(0, 18)
        } else {
            null
        }
    }

    private fun extractLiveNonceOrNull(liveJson: JSONObject): Long? {
        return liveJson.optString("next_nonce", "").trim().toLongOrNull()?.takeIf { it >= 0L }
            ?: liveJson.optLong("next_nonce", -1L).takeIf { it >= 0L }
            ?: liveJson.optString("nonce", "").trim().toLongOrNull()?.takeIf { it >= 0L }
            ?: liveJson.optLong("nonce", -1L).takeIf { it >= 0L }
    }

    private suspend fun parseOrderStateFromJsonOrFallback(
        liveJson: JSONObject?,
        fallback: AtomicSwapOrder,
        inclusionHeight: Long = 810_001L
    ): Result<ResolvedOrderState> {
        if (liveJson != null) {
            val giveCurr = liveJson.optJSONObject("give_currency")
            val askCurr = liveJson.optJSONObject("ask_currency")
            val giveTid = giveCurr?.optString("token_id", "")?.trim()?.takeIf { it.isNotEmpty() }
            val askTid = askCurr?.optString("token_id", "")?.trim()?.takeIf { it.isNotEmpty() }
            val giveDec = if (giveTid == null) {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "give_decimals") ?: 11
            } else {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "give_decimals")
                    ?: giveCurr?.optInt("number_of_decimals", -1)?.takeIf { it in 0..18 }
                    ?: resolveTokenDecimalsOrNull(giveTid)
                    ?: fallback.giveTokenDecimals.coerceIn(0, 18)
            }
            val askDec = if (askTid == null) {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "ask_decimals") ?: 11
            } else {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "ask_decimals")
                    ?: askCurr?.optInt("number_of_decimals", -1)?.takeIf { it in 0..18 }
                    ?: resolveTokenDecimalsOrNull(askTid)
                    ?: fallback.askTokenDecimals.coerceIn(0, 18)
            }
            val giveSym = if (giveTid == null) "ML" else fallback.giveAssetSymbol.ifBlank { "MLS-01" }
            val askSym = if (askTid == null) "ML" else fallback.askAssetSymbol.ifBlank { "MLS-01" }

            val initAsked = parseAtoms(liveJson.optJSONObject("initially_asked"), liveJson.opt("initially_asked"), askDec)
            val initGiven = parseAtoms(liveJson.optJSONObject("initially_given"), liveJson.opt("initially_given"), giveDec)
            val askBal = parseAtoms(liveJson.optJSONObject("ask_balance"), liveJson.opt("ask_balance"), askDec)
            val giveBal = parseAtoms(liveJson.optJSONObject("give_balance"), liveJson.opt("give_balance"), giveDec)
            // Mintlayer Core OrdersVersion::V1 (activated at Mainnet block 411,800) uses nonceless
            // TxInput::OrderAccountCommand, so API v2 /order/{id} omits nonce or returns null.
            // Default missing/null nonce to 0L for V1 heights; only require numeric nonce pre-V1.
            val nonce = extractLiveNonceOrNull(liveJson)
                ?: if (inclusionHeight >= ORDERS_V1_MAINNET_ACTIVATION_HEIGHT) {
                    0L
                } else {
                    return Result.failure(
                        IllegalStateException("Live order response is missing a valid on-chain nonce; refusing to sign FillOrder.")
                    )
                }
            val conclude = liveJson.optString("conclude_destination", fallback.makerWallet).ifBlank { fallback.makerWallet }

            return Result.success(
                ResolvedOrderState(
                    giveAsset = DexAssetDescriptor(giveTid, giveSym, giveDec),
                    askAsset = DexAssetDescriptor(askTid, askSym, askDec),
                    concludeDestination = conclude,
                    nextNonce = nonce,
                    orderInfo = OrderAdditionalInfoSpec(
                        orderId = fallback.orderIdBech32.trim(),
                        initiallyAskedAtoms = initAsked.takeIf { it > BigInteger.ZERO } ?: askBal,
                        initiallyAskedTokenId = askTid,
                        initiallyGivenAtoms = initGiven.takeIf { it > BigInteger.ZERO } ?: giveBal,
                        initiallyGivenTokenId = giveTid,
                        askBalanceAtoms = askBal,
                        giveBalanceAtoms = giveBal
                    )
                )
            )
        }

        val giveTid = fallback.giveTokenId.trim().takeIf { it.isNotEmpty() }
        val askTid = fallback.askTokenId.trim().takeIf { it.isNotEmpty() }
        val giveDec = if (giveTid == null) 11 else fallback.giveTokenDecimals.coerceIn(0, 18)
        val askDec = if (askTid == null) 11 else fallback.askTokenDecimals.coerceIn(0, 18)
        val giveBal = decimalToAtoms(fallback.giveAmount.takeIf { it > 0.0 } ?: fallback.lockedMlAmount, giveDec)
        val askBal = decimalToAtoms(fallback.askAmount.takeIf { it > 0.0 } ?: fallback.askedMlAmount, askDec)
        val initGiven = decimalToAtoms(fallback.initiallyGivenAmount.takeIf { it > 0.0 } ?: fallback.giveAmount.takeIf { it > 0.0 } ?: fallback.lockedMlAmount, giveDec)
        val initAsked = decimalToAtoms(fallback.initiallyAskedAmount.takeIf { it > 0.0 } ?: fallback.askAmount.takeIf { it > 0.0 } ?: fallback.askedMlAmount, askDec)

        return Result.success(
            ResolvedOrderState(
                giveAsset = DexAssetDescriptor(giveTid, fallback.giveAssetSymbol.ifBlank { if (giveTid == null) "ML" else "MLS-01" }, giveDec),
                askAsset = DexAssetDescriptor(askTid, fallback.askAssetSymbol.ifBlank { if (askTid == null) "ML" else "MLS-01" }, askDec),
                concludeDestination = fallback.makerWallet,
                nextNonce = 0L,
                orderInfo = OrderAdditionalInfoSpec(
                    orderId = fallback.orderIdBech32.trim(),
                    initiallyAskedAtoms = initAsked.max(askBal),
                    initiallyAskedTokenId = askTid,
                    initiallyGivenAtoms = initGiven.max(giveBal),
                    initiallyGivenTokenId = giveTid,
                    askBalanceAtoms = askBal,
                    giveBalanceAtoms = giveBal
                )
            )
        )
    }

    private suspend fun parseOwnOrderStateFromJsonOrFallback(
        liveJson: JSONObject?,
        ownOrder: WalletDexLockedOrder,
        inclusionHeight: Long = 810_001L
    ): Result<ResolvedOrderState> {
        if (liveJson != null) {
            val giveCurr = liveJson.optJSONObject("give_currency")
            val askCurr = liveJson.optJSONObject("ask_currency")
            val giveTid = giveCurr?.optString("token_id", "")?.trim()?.takeIf { it.isNotEmpty() } ?: ownOrder.giveTokenId
            val askTid = askCurr?.optString("token_id", "")?.trim()?.takeIf { it.isNotEmpty() } ?: ownOrder.askTokenId
            val giveDec = if (giveTid == null) {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "give_decimals") ?: 11
            } else {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "give_decimals")
                    ?: giveCurr?.optInt("number_of_decimals", -1)?.takeIf { it in 0..18 }
                    ?: resolveTokenDecimalsOrNull(giveTid)
                    ?: ownOrder.giveDecimals.coerceIn(0, 18)
            }
            val askDec = if (askTid == null) {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "ask_decimals") ?: 11
            } else {
                MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(liveJson, "ask_decimals")
                    ?: askCurr?.optInt("number_of_decimals", -1)?.takeIf { it in 0..18 }
                    ?: resolveTokenDecimalsOrNull(askTid)
                    ?: ownOrder.askDecimals.coerceIn(0, 18)
            }
            val initAsked = parseAtoms(liveJson.optJSONObject("initially_asked"), liveJson.opt("initially_asked"), askDec)
                .let { if (it > BigInteger.ZERO) it else ownOrder.initiallyAskedAtoms }
            val initGiven = parseAtoms(liveJson.optJSONObject("initially_given"), liveJson.opt("initially_given"), giveDec)
                .let { if (it > BigInteger.ZERO) it else ownOrder.initiallyGivenAtoms }
            val askBal = if (liveJson.has("ask_balance")) {
                parseAtoms(liveJson.optJSONObject("ask_balance"), liveJson.opt("ask_balance"), askDec)
            } else {
                ownOrder.remainingAskAtoms
            }
            val giveBal = if (liveJson.has("give_balance")) {
                parseAtoms(liveJson.optJSONObject("give_balance"), liveJson.opt("give_balance"), giveDec)
            } else {
                ownOrder.remainingGiveAtoms
            }
            val nonce = extractLiveNonceOrNull(liveJson)
                ?: if (inclusionHeight >= ORDERS_V1_MAINNET_ACTIVATION_HEIGHT) {
                    0L
                } else {
                    return Result.failure(
                        IllegalStateException("Live order response is missing a valid on-chain nonce; refusing to sign ConcludeOrder.")
                    )
                }
            val conclude = liveJson.optString("conclude_destination", ownOrder.concludeDestination)
                .ifBlank { ownOrder.concludeDestination }

            return Result.success(
                ResolvedOrderState(
                    giveAsset = DexAssetDescriptor(giveTid, ownOrder.giveSymbol, giveDec),
                    askAsset = DexAssetDescriptor(askTid, ownOrder.askSymbol, askDec),
                    concludeDestination = conclude,
                    nextNonce = nonce,
                    orderInfo = OrderAdditionalInfoSpec(
                        orderId = ownOrder.orderId,
                        initiallyAskedAtoms = initAsked.max(askBal),
                        initiallyAskedTokenId = askTid,
                        initiallyGivenAtoms = initGiven.max(giveBal),
                        initiallyGivenTokenId = giveTid,
                        askBalanceAtoms = askBal,
                        giveBalanceAtoms = giveBal
                    )
                )
            )
        }

        val giveDec = if (ownOrder.giveTokenId.isNullOrBlank()) 11 else ownOrder.giveDecimals.coerceIn(0, 18)
        val askDec = if (ownOrder.askTokenId.isNullOrBlank()) 11 else ownOrder.askDecimals.coerceIn(0, 18)
        return Result.success(
            ResolvedOrderState(
                giveAsset = DexAssetDescriptor(ownOrder.giveTokenId, ownOrder.giveSymbol, giveDec),
                askAsset = DexAssetDescriptor(ownOrder.askTokenId, ownOrder.askSymbol, askDec),
                concludeDestination = ownOrder.concludeDestination,
                nextNonce = ownOrder.nextNonce,
                orderInfo = OrderAdditionalInfoSpec(
                    orderId = ownOrder.orderId,
                    initiallyAskedAtoms = ownOrder.initiallyAskedAtoms.max(ownOrder.remainingAskAtoms),
                    initiallyAskedTokenId = ownOrder.askTokenId,
                    initiallyGivenAtoms = ownOrder.initiallyGivenAtoms.max(ownOrder.remainingGiveAtoms),
                    initiallyGivenTokenId = ownOrder.giveTokenId,
                    askBalanceAtoms = ownOrder.remainingAskAtoms,
                    giveBalanceAtoms = ownOrder.remainingGiveAtoms
                )
            )
        )
    }

    private suspend fun resolveInclusionHeight(snapshot: NonCustodialWalletSnapshot): Long {
        val tip = snapshot.chainTipHeight.takeIf { it > 0L }
            ?: apiClient?.fetchChainTipHeight()
            ?: 810_000L
        return tip + 1L
    }

    private fun parseAtoms(obj: JSONObject?, raw: Any?, decimals: Int = 11): BigInteger {
        val scale = BigDecimal.TEN.pow(decimals.coerceIn(0, 18))
        val amtObj = obj?.optJSONObject("amount") ?: obj
        if (amtObj != null) {
            amtObj.optString("atoms", "").trim().toBigIntegerOrNull()?.let { return it }
            amtObj.optString("decimal", "").trim().toBigDecimalOrNull()?.let {
                return it.multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger()
            }
        }
        val str = raw?.toString()?.trim().orEmpty()
        str.toBigIntegerOrNull()?.let { return it }
        str.toBigDecimalOrNull()?.let { return it.multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger() }
        return BigInteger.ZERO
    }

    private fun decimalToAtoms(amount: Double, decimals: Int): BigInteger {
        if (amount <= 0.0 || amount.isNaN() || amount.isInfinite()) return BigInteger.ZERO
        val scale = BigDecimal.TEN.pow(decimals.coerceIn(0, 18))
        return BigDecimal.valueOf(amount).multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger()
    }

    companion object {
        const val ORDERS_V1_MAINNET_ACTIVATION_HEIGHT = 411_800L
        private val DEFAULT_FEE_RATE_ATOMS_PER_KB = BigInteger("100000000000")

        fun computeExchangeRateLabel(
            giveAsset: DexAssetDescriptor,
            giveAtoms: BigInteger,
            askAsset: DexAssetDescriptor,
            askAtoms: BigInteger
        ): String {
            if (giveAtoms <= BigInteger.ZERO || askAtoms <= BigInteger.ZERO) return "—"
            val giveScale = giveAsset.decimals.coerceIn(0, 18)
            val askScale = askAsset.decimals.coerceIn(0, 18)
            val giveDec = BigDecimal(giveAtoms).divide(BigDecimal.TEN.pow(giveScale), maxOf(11, giveScale), RoundingMode.HALF_UP)
            val askDec = BigDecimal(askAtoms).divide(BigDecimal.TEN.pow(askScale), maxOf(11, askScale), RoundingMode.HALF_UP)
            if (giveDec.compareTo(BigDecimal.ZERO) <= 0) return "—"
            val ratio = askDec.divide(giveDec, 8, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
            return "1 ${giveAsset.symbol} = $ratio ${askAsset.symbol}"
        }

        private fun formatMl(atoms: BigInteger): String =
            String.format(Locale.US, "%,.4f", MintlayerNetwork.atomsBigIntegerToDecimalMl(atoms))
    }
}
