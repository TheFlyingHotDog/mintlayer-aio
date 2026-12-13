package com.example.wallet

import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.util.Locale
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class DerivedBtcAddressState(
    val address: String,
    val addressType: BitcoinAddressType,
    val chainType: HdChainType,
    val index: Int,
    val confirmedSats: Long = 0L,
    val unconfirmedDeltaSats: Long = 0L,
    val txCount: Int = 0
) {
    val fullPath: String get() = "${addressType.accountPath}/${chainType.pathBranch}/$index"
    val shortPath: String get() = "${if (addressType == BitcoinAddressType.NATIVE_SEGWIT_BIP84) "84'" else "49'"}/${chainType.pathBranch}/$index"
    val isUsed: Boolean get() = txCount > 0 || confirmedSats > 0L || unconfirmedDeltaSats != 0L
}

data class BitcoinWalletSnapshot(
    val primarySegwitAddress: String,
    val primaryNestedSegwitAddress: String,
    val primarySegwitPubKeyHex: String,
    val nextUnusedSegwitReceiveAddress: String,
    val nextUnusedSegwitReceiveIndex: Int,
    val nextUnusedNestedSegwitReceiveAddress: String,
    val nextUnusedNestedSegwitReceiveIndex: Int,
    val nextUnusedSegwitChangeAddress: String,
    val nextUnusedSegwitChangeIndex: Int,
    val confirmedSats: Long,
    val unconfirmedDeltaSats: Long,
    val chainTipHeight: Long,
    val btcSpotPriceUsd: Double,
    val recommendedFees: BitcoinFeeRecommendations,
    val derivedAddresses: List<DerivedBtcAddressState>,
    val spendableUtxos: List<BitcoinUtxoInputSpec>,
    val transactions: List<TransactionDetailRecord>,
    val syncedAtMs: Long = System.currentTimeMillis(),
    val isPartialFallback: Boolean = false
) {
    val totalSats: Long get() = (confirmedSats + unconfirmedDeltaSats).coerceAtLeast(0L)
    val confirmedBtc: Double get() = confirmedSats / 100_000_000.0
    val unconfirmedBtc: Double get() = unconfirmedDeltaSats / 100_000_000.0
    val totalBtc: Double get() = totalSats / 100_000_000.0
    val totalUsd: Double get() = totalBtc * btcSpotPriceUsd
}

data class PreparedBitcoinSendPlan(
    val recipientAddress: String,
    val amountSats: Long,
    val feeRateSatPerVb: Int,
    val estimatedVsizeBytes: Long,
    val feeSats: Long,
    val changeAddress: String,
    val changeSats: Long,
    val selectedInputs: List<BitcoinUtxoInputSpec>,
    val outputs: List<BitcoinTxOutputSpec>,
    val htlcContractSpec: BitcoinHtlcContractSpec? = null, // non-null when funding a Phase 4 BTC-ML HTLC
    val accountId: String = "",
    val htlcSwapRole: HtlcSwapRole = HtlcSwapRole.RESPONDER,
    val htlcSecretPreimageHex: String? = null,
    val mlCounterpartyTimelockBlocks: Long? = null,
    val highFeeWarning: String? = null,
    val isRbfReplacement: Boolean = false,
    val replacedTxId: String? = null,
    val originalFeeSats: Long = 0L,
    val originalFeeRateSatPerVb: Double = 0.0,
    val isSelfTransfer: Boolean = false
) {
    val amountBtc: Double get() = amountSats / 100_000_000.0
    val feeBtc: Double get() = feeSats / 100_000_000.0
    val changeBtc: Double get() = changeSats / 100_000_000.0
}

data class BroadcastBitcoinOutcome(
    val txid: String,
    val rawTxHex: String,
    val optimisticRecord: TransactionDetailRecord,
    val htlcContractSpec: BitcoinHtlcContractSpec? = null,
    val replacedTxId: String? = null
)

/**
 * Dual-account Bitcoin HD sync & transaction engine (strict Mojito Wallet parity):
 *  - Discovers external (`0/i`) and internal change (`1/i`) addresses with a full 20-address gap
 *    limit on BOTH Native SegWit (`BIP-84`, `m/84'/0'/0'`, `bc1q...`) and Nested SegWit
 *    (`BIP-49`, `m/49'/0'/0'`, `3...`) via Esplora/Mempool.space.
 *  - Reconciles confirmed & mempool balances, UTXO sets, and unified [TransactionDetailRecord] history.
 *  - Selects UTXOs across BIP-84 + BIP-49, estimates `sat/vB` fees, signs P2WPKH + P2SH-P2WPKH
 *    transactions (paying to any Mainnet address including `bc1q...`, `bc1p...`, `3...`, `1...`),
 *    and powers Phase 4 Bitcoin P2WSH HTLC atomic swaps.
 */
class BitcoinWalletSyncAndTxEngine(
    private val esplora: BitcoinEsploraPort = BitcoinEsploraClient(),
    private val gapLimit: Int = 20, // Standard Mojito/BIP-44 20-address gap limit across 0/i and 1/i
    private val maxIndicesPerBranch: Int = DEFAULT_MAX_INDICES_PER_BRANCH,
    val pendingSpentTracker: PendingSpentUtxoTracker = PendingSpentUtxoTracker()
) {

    suspend fun syncBitcoinWallet(
        profile: NonCustodialVaultProfile,
        previousSnapshot: BitcoinWalletSnapshot? = null
    ): BitcoinWalletSnapshot = withContext(Dispatchers.IO) {
        val segwitZpub = profile.btcSegwitZpub.trim()
        val nestedYpub = profile.btcNestedSegwitYpub.trim()
        require(segwitZpub.isNotBlank() && nestedYpub.isNotBlank()) {
            "Bitcoin BIP-84 / BIP-49 account xpubs are not initialized on this vault."
        }

        // P2-5: Pin a single Esplora backend for this entire sync pass to prevent mid-sync split-brain.
        val sessionEsplora = esplora.beginPinnedSyncSession()

        val (tipHeight, recFees, spotUsd) = coroutineScope {
            val tipDef = async { sessionEsplora.fetchChainTipHeight() ?: 0L }
            val feeDef = async { sessionEsplora.fetchRecommendedFees() }
            val priceDef = async { sessionEsplora.fetchBtcSpotPriceUsd() ?: 0.0 }
            Triple(tipDef.await(), feeDef.await(), priceDef.await())
        }

        val (segwitExt, segwitChg) = coroutineScope {
            val extDef = async { scanBtcBranch(sessionEsplora, segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL) }
            val chgDef = async { scanBtcBranch(sessionEsplora, segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE) }
            extDef.await() to chgDef.await()
        }
        val (nestedExt, nestedChg) = coroutineScope {
            val extDef = async { scanBtcBranch(sessionEsplora, nestedYpub, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.EXTERNAL) }
            val chgDef = async { scanBtcBranch(sessionEsplora, nestedYpub, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.CHANGE) }
            extDef.await() to chgDef.await()
        }

        val totalBranchErrors = segwitExt.transientErrorCount +
            segwitChg.transientErrorCount +
            nestedExt.transientErrorCount +
            nestedChg.transientErrorCount
        val allAddresses = segwitExt.addresses + segwitChg.addresses + nestedExt.addresses + nestedChg.addresses
        val ownMap = allAddresses.associateBy { it.address.lowercase(Locale.US) }

        var confirmedSats = 0L
        var unconfirmedDeltaSats = 0L
        val spendableUtxos = ArrayList<BitcoinUtxoInputSpec>()
        val rawTxsById = LinkedHashMap<String, JSONObject>()
        var utxoOrTxFetchFailed = false

        val usedAddresses = allAddresses.filter { it.isUsed }
        if (totalBranchErrors == 0) {
            coroutineScope {
                usedAddresses.chunked(4).forEach { chunk ->
                    val fetched = chunk.map { addrState ->
                        async {
                            val utxosRes = sessionEsplora.fetchAddressUtxosResult(addrState.address)
                            val txsRes = sessionEsplora.fetchAddressTxsResult(addrState.address)
                            Triple(addrState, utxosRes, txsRes)
                        }
                    }.awaitAll()

                    for ((state, utxosRes, txsRes) in fetched) {
                        if (utxosRes.isFailure || txsRes.isFailure) {
                            utxoOrTxFetchFailed = true
                            continue
                        }
                        val utxos = utxosRes.getOrDefault(emptyList())
                        val txs = txsRes.getOrNull()
                        val nextConfirmed = runCatching { Math.addExact(confirmedSats, state.confirmedSats) }.getOrNull()
                        val nextUnconfirmed = runCatching { Math.addExact(unconfirmedDeltaSats, state.unconfirmedDeltaSats) }.getOrNull()
                        if (nextConfirmed == null || nextUnconfirmed == null || nextConfirmed !in 0L..MAX_BTC_SATS) {
                            utxoOrTxFetchFailed = true
                            continue
                        }
                        confirmedSats = nextConfirmed
                        unconfirmedDeltaSats = nextUnconfirmed
                        utxos.forEach { u ->
                            val cleanTxid = u.txid.trim().lowercase(Locale.US)
                            if (HEX_64_REGEX.matches(cleanTxid) && u.vout >= 0 && u.valueSats in 1L..MAX_BTC_SATS) {
                                spendableUtxos.add(
                                    BitcoinUtxoInputSpec(
                                        txid = cleanTxid,
                                        vout = u.vout,
                                        valueSats = u.valueSats,
                                        address = state.address,
                                        addressType = state.addressType,
                                        chainType = state.chainType,
                                        keyIndex = state.index,
                                        confirmed = u.confirmed
                                    )
                                )
                            }
                        }
                        if (txs != null) {
                            for (i in 0 until txs.length()) {
                                val txObj = txs.optJSONObject(i) ?: continue
                                val txid = txObj.optString("txid", "").trim()
                                if (txid.isNotBlank()) rawTxsById.putIfAbsent(txid, txObj)
                            }
                        }
                    }
                }
            }
        }

        val matchingPrevious = previousSnapshot?.takeIf { prev ->
            val expectedPrimary = profile.primaryBtcSegwitAddress.trim()
            expectedPrimary.isBlank() || prev.primarySegwitAddress.equals(expectedPrimary, ignoreCase = true)
        }
        val effectiveTipHeight = tipHeight.takeIf { it > 0L } ?: (matchingPrevious?.chainTipHeight ?: 0L)
        // P1-17: Never clobber balances, UTXOs, or HD indices with a truncated/rate-limited partial scan.
        if (totalBranchErrors > 0 || utxoOrTxFetchFailed) {
            if (matchingPrevious != null) {
                val filteredPrevUtxos = pendingSpentTracker.filterUnspentBtc(
                    profile.accountId,
                    matchingPrevious.spendableUtxos
                )
                val keptPrevKeys = filteredPrevUtxos.mapTo(HashSet(filteredPrevUtxos.size)) {
                    PendingOutpoint.canonicalOutpointKey(it.txid, it.vout)
                }
                val newlyEvictedSats = matchingPrevious.spendableUtxos
                    .filterNot { PendingOutpoint.canonicalOutpointKey(it.txid, it.vout) in keptPrevKeys }
                    .sumOf { it.valueSats }
                return@withContext matchingPrevious.copy(
                    chainTipHeight = effectiveTipHeight,
                    btcSpotPriceUsd = spotUsd.takeIf { it > 0.0 } ?: matchingPrevious.btcSpotPriceUsd,
                    recommendedFees = if (recFees.isLiveEstimate) recFees else matchingPrevious.recommendedFees,
                    spendableUtxos = filteredPrevUtxos,
                    unconfirmedDeltaSats = matchingPrevious.unconfirmedDeltaSats - newlyEvictedSats,
                    isPartialFallback = true
                )
            }
            if (totalBranchErrors > 0) {
                throw IOException("Bitcoin Esplora temporarily unreachable or rate-limited ($totalBranchErrors address scan errors).")
            }
            throw IOException("Bitcoin Esplora UTXO or transaction fetch failed during sync; retry shortly.")
        }

        val parsedTxs = rawTxsById.values
            .mapNotNull { parseEsploraTx(it, ownMap, effectiveTipHeight) }
            .sortedWith(
                compareByDescending<TransactionDetailRecord> { it.isPendingMempool }
                    .thenByDescending { it.timestampMs }
            )

        val nextSegwitRecvIdx = segwitExt.nextUnusedIndex
        val nextSegwitRecvAddr = segwitExt.addresses.firstOrNull { it.index == nextSegwitRecvIdx }?.address
            ?: BitcoinCryptoEngine.deriveAddressFromAccountXpub(segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, nextSegwitRecvIdx)
        val nextNestedRecvIdx = nestedExt.nextUnusedIndex
        val nextNestedRecvAddr = nestedExt.addresses.firstOrNull { it.index == nextNestedRecvIdx }?.address
            ?: BitcoinCryptoEngine.deriveAddressFromAccountXpub(nestedYpub, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.EXTERNAL, nextNestedRecvIdx)
        val nextSegwitChgIdx = segwitChg.nextUnusedIndex
        val nextSegwitChgAddr = segwitChg.addresses.firstOrNull { it.index == nextSegwitChgIdx }?.address
            ?: BitcoinCryptoEngine.deriveAddressFromAccountXpub(segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, nextSegwitChgIdx)

        val primarySegwitPub = profile.primaryBtcSegwitPubKeyHex.ifBlank {
            BitcoinCryptoEngine.derivePublicKeyHexFromAccountXpub(segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
        }
        val effectiveFees = if (recFees.isLiveEstimate || matchingPrevious == null) recFees else matchingPrevious.recommendedFees

        val distinctChainUtxos = spendableUtxos.distinctBy {
            PendingOutpoint.canonicalOutpointKey(it.txid, it.vout)
        }
        val liveOutpointKeys = distinctChainUtxos.mapTo(HashSet(distinctChainUtxos.size)) {
            PendingOutpoint.canonicalOutpointKey(it.txid, it.vout)
        }
        pendingSpentTracker.reconcileWithChainUtxos(
            chain = PendingSpentChain.BITCOIN,
            accountId = profile.accountId,
            currentChainOutpoints = liveOutpointKeys
        )
        val filteredSpendableUtxos = pendingSpentTracker.filterUnspentBtc(
            accountId = profile.accountId,
            utxos = distinctChainUtxos
        )
        val keptOutpointKeys = filteredSpendableUtxos.mapTo(HashSet(filteredSpendableUtxos.size)) {
            PendingOutpoint.canonicalOutpointKey(it.txid, it.vout)
        }
        val evictedPendingSats = distinctChainUtxos
            .filterNot { PendingOutpoint.canonicalOutpointKey(it.txid, it.vout) in keptOutpointKeys }
            .sumOf { it.valueSats }
        val adjustedUnconfirmedDeltaSats = unconfirmedDeltaSats - evictedPendingSats

        BitcoinWalletSnapshot(
            primarySegwitAddress = profile.primaryBtcSegwitAddress.ifBlank {
                BitcoinCryptoEngine.deriveAddressFromAccountXpub(segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
            },
            primaryNestedSegwitAddress = profile.primaryBtcNestedSegwitAddress.ifBlank {
                BitcoinCryptoEngine.deriveAddressFromAccountXpub(nestedYpub, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.EXTERNAL, 0)
            },
            primarySegwitPubKeyHex = primarySegwitPub,
            nextUnusedSegwitReceiveAddress = nextSegwitRecvAddr,
            nextUnusedSegwitReceiveIndex = nextSegwitRecvIdx,
            nextUnusedNestedSegwitReceiveAddress = nextNestedRecvAddr,
            nextUnusedNestedSegwitReceiveIndex = nextNestedRecvIdx,
            nextUnusedSegwitChangeAddress = nextSegwitChgAddr,
            nextUnusedSegwitChangeIndex = nextSegwitChgIdx,
            confirmedSats = confirmedSats,
            unconfirmedDeltaSats = adjustedUnconfirmedDeltaSats,
            chainTipHeight = effectiveTipHeight,
            btcSpotPriceUsd = spotUsd.takeIf { it > 0.0 } ?: (matchingPrevious?.btcSpotPriceUsd ?: 0.0),
            recommendedFees = effectiveFees,
            derivedAddresses = allAddresses,
            spendableUtxos = filteredSpendableUtxos,
            transactions = parsedTxs,
            syncedAtMs = System.currentTimeMillis(),
            isPartialFallback = false
        )
    }

    private fun inputMarginalVbytes(addressType: BitcoinAddressType): Long = when (addressType) {
        BitcoinAddressType.NATIVE_SEGWIT_BIP84 -> 68L
        BitcoinAddressType.NESTED_SEGWIT_BIP49 -> 91L
    }

    private fun isOwnSnapshotAddress(snapshot: BitcoinWalletSnapshot, address: String): Boolean {
        val clean = address.trim()
        if (clean.isEmpty()) return false
        return snapshot.derivedAddresses.any { it.address.equals(clean, ignoreCase = true) } ||
            clean.equals(snapshot.primarySegwitAddress.trim(), ignoreCase = true) ||
            clean.equals(snapshot.primaryNestedSegwitAddress.trim(), ignoreCase = true) ||
            clean.equals(snapshot.nextUnusedSegwitReceiveAddress.trim(), ignoreCase = true) ||
            clean.equals(snapshot.nextUnusedNestedSegwitReceiveAddress.trim(), ignoreCase = true) ||
            clean.equals(snapshot.nextUnusedSegwitChangeAddress.trim(), ignoreCase = true)
    }

    private fun enforceBtcFeeGuards(
        feeSats: Long,
        referenceAmountSats: Long,
        allowHighFeeOverride: Boolean
    ): Result<String?> {
        val safeDenom = referenceAmountSats.coerceAtLeast(1L).toDouble()
        val feeExceedsAbsoluteCap = feeSats > MAX_ABSOLUTE_BTC_FEE_SATS
        val feeRatio = feeSats.toDouble() / safeDenom
        val feeExceedsRatioCap = feeRatio > MAX_FEE_TO_AMOUNT_RATIO
        if (!allowHighFeeOverride && (feeExceedsAbsoluteCap || feeExceedsRatioCap)) {
            val pctStr = String.format(Locale.US, "%.1f%%", feeRatio * 100.0)
            return Result.failure(
                IllegalArgumentException(
                    "Bitcoin network fee (${formatBtc(feeSats)} BTC / $feeSats sats, $pctStr of send amount) " +
                        "exceeds safety guard (max ${formatBtc(MAX_ABSOLUTE_BTC_FEE_SATS)} BTC or ${(MAX_FEE_TO_AMOUNT_RATIO * 100).toInt()}% of send). " +
                        "Lower the sat/vB rate or explicitly confirm high-fee override."
                )
            )
        }
        val highFeeWarning = if (feeExceedsAbsoluteCap || feeExceedsRatioCap || feeRatio > WARN_FEE_TO_AMOUNT_RATIO) {
            val pctStr = String.format(Locale.US, "%.1f%%", feeRatio * 100.0)
            "High Bitcoin fee: ${formatBtc(feeSats)} BTC ($feeSats sats, $pctStr of send amount)."
        } else {
            null
        }
        return Result.success(highFeeWarning)
    }

    fun prepareBtcSend(
        snapshot: BitcoinWalletSnapshot,
        recipientAddress: String,
        amountSats: Long,
        feeRateSatPerVb: Int,
        accountId: String = "",
        allowHighFeeOverride: Boolean = false
    ): Result<PreparedBitcoinSendPlan> {
        val cleanRecipient = recipientAddress.trim()
        if (!BitcoinCryptoEngine.isValidMainnetAddress(cleanRecipient)) {
            return Result.failure(IllegalArgumentException("Enter a valid Bitcoin Mainnet address (bc1q..., bc1p..., 1..., or 3...)."))
        }
        if (amountSats < DUST_THRESHOLD_SATS) {
            return Result.failure(IllegalArgumentException("Bitcoin amount must be at least $DUST_THRESHOLD_SATS sats (0.00000546 BTC)."))
        }
        if (amountSats > MAX_BTC_SATS) {
            return Result.failure(IllegalArgumentException("Bitcoin amount exceeds maximum BTC supply (21,000,000 BTC)."))
        }
        if (feeRateSatPerVb > MAX_FEE_RATE_SAT_PER_VB) {
            return Result.failure(IllegalArgumentException("Fee rate ($feeRateSatPerVb sat/vB) exceeds safety cap ($MAX_FEE_RATE_SAT_PER_VB sat/vB)."))
        }
        val cleanFeeRate = feeRateSatPerVb.coerceAtLeast(1)
        val changeAddr = snapshot.nextUnusedSegwitChangeAddress.ifBlank { snapshot.primarySegwitAddress }.trim()
        if (!BitcoinCryptoEngine.isValidMainnetAddress(changeAddr)) {
            return Result.failure(IllegalStateException("Bitcoin change address is missing or invalid; sync your Bitcoin wallet."))
        }
        val rawPositiveUtxos = snapshot.spendableUtxos.filter { it.valueSats in 1L..MAX_BTC_SATS }
        if (rawPositiveUtxos.isEmpty()) {
            return Result.failure(IllegalStateException("No spendable Bitcoin UTXOs available."))
        }
        val pendingFiltered = pendingSpentTracker.filterUnspentBtc(accountId, rawPositiveUtxos)
        if (pendingFiltered.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "All available Bitcoin UTXOs are already spent in a pending mempool transaction. Wait for confirmation or change output before sending again."
                )
            )
        }
        val utxos = pendingFiltered
            .filter { u ->
                val minEconomicalSats = runCatching {
                    Math.multiplyExact(inputMarginalVbytes(u.addressType), cleanFeeRate.toLong())
                }.getOrDefault(Long.MAX_VALUE)
                u.valueSats > minEconomicalSats
            }
            .sortedWith(compareByDescending<BitcoinUtxoInputSpec> { it.confirmed }.thenByDescending { it.valueSats })
        if (utxos.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "Available Bitcoin UTXOs are uneconomical to spend at $cleanFeeRate sat/vB."
                )
            )
        }

        val selected = ArrayList<BitcoinUtxoInputSpec>()
        var sumSats = 0L
        var estVsize = 141L
        var feeSats = try {
            Math.multiplyExact(estVsize, cleanFeeRate.toLong())
        } catch (ae: ArithmeticException) {
            return Result.failure(IllegalArgumentException("Bitcoin fee calculation overflow.", ae))
        }
        var fittedSingleOutput = false

        for (u in utxos) {
            selected.add(u)
            sumSats = try {
                Math.addExact(sumSats, u.valueSats)
            } catch (ae: ArithmeticException) {
                return Result.failure(IllegalArgumentException("Bitcoin UTXO sum overflow.", ae))
            }
            if (sumSats > MAX_BTC_SATS) {
                return Result.failure(IllegalArgumentException("Selected Bitcoin UTXO sum exceeds maximum BTC supply."))
            }
            val candidateOuts = listOf(
                BitcoinTxOutputSpec(cleanRecipient, amountSats),
                BitcoinTxOutputSpec(changeAddr, (sumSats - amountSats).coerceAtLeast(DUST_THRESHOLD_SATS))
            )
            estVsize = BitcoinCryptoEngine.estimateTransactionVsize(selected, candidateOuts)
            feeSats = try {
                Math.multiplyExact(estVsize, cleanFeeRate.toLong())
            } catch (ae: ArithmeticException) {
                return Result.failure(IllegalArgumentException("Bitcoin fee calculation overflow.", ae))
            }
            val neededWithChange = runCatching { Math.addExact(amountSats, feeSats) }.getOrNull() ?: Long.MAX_VALUE
            if (sumSats >= neededWithChange) break

            // Clean 1-output fit when remainder < DUST_THRESHOLD_SATS (avoid pulling an extra UTXO needlessly)
            val singleOutVsize = BitcoinCryptoEngine.estimateTransactionVsize(
                selected,
                listOf(BitcoinTxOutputSpec(cleanRecipient, amountSats))
            )
            val singleOutFee = try {
                Math.multiplyExact(singleOutVsize, cleanFeeRate.toLong())
            } catch (ae: ArithmeticException) {
                return Result.failure(IllegalArgumentException("Bitcoin fee calculation overflow.", ae))
            }
            val neededSingle = runCatching { Math.addExact(amountSats, singleOutFee) }.getOrNull() ?: Long.MAX_VALUE
            if (sumSats >= neededSingle && (sumSats - neededSingle) < DUST_THRESHOLD_SATS) {
                estVsize = singleOutVsize
                feeSats = singleOutFee
                fittedSingleOutput = true
                break
            }
        }

        val neededAfterLoop = runCatching { Math.addExact(amountSats, feeSats) }.getOrNull() ?: Long.MAX_VALUE
        if (!fittedSingleOutput && sumSats < neededAfterLoop) {
            // Retry without change output in case exact spend fits without change
            val singleOutVsize = BitcoinCryptoEngine.estimateTransactionVsize(
                selected,
                listOf(BitcoinTxOutputSpec(cleanRecipient, amountSats))
            )
            val singleOutFee = try {
                Math.multiplyExact(singleOutVsize, cleanFeeRate.toLong())
            } catch (ae: ArithmeticException) {
                return Result.failure(IllegalArgumentException("Bitcoin fee calculation overflow.", ae))
            }
            val neededSingle = runCatching { Math.addExact(amountSats, singleOutFee) }.getOrNull() ?: Long.MAX_VALUE
            if (sumSats < neededSingle) {
                return Result.failure(
                    IllegalStateException(
                        "Insufficient BTC balance. Need ${formatBtc(neededSingle)} BTC (incl. $singleOutFee sats fee), available ${formatBtc(sumSats)} BTC."
                    )
                )
            }
            estVsize = singleOutVsize
            feeSats = Math.subtractExact(sumSats, amountSats)
        }

        val rawChange = Math.subtractExact(Math.subtractExact(sumSats, amountSats), feeSats)
        val finalChange = if (!fittedSingleOutput && rawChange >= DUST_THRESHOLD_SATS) rawChange else 0L
        val effectiveFee = if (finalChange == 0L) Math.subtractExact(sumSats, amountSats) else feeSats

        val highFeeWarning = enforceBtcFeeGuards(
            feeSats = effectiveFee,
            referenceAmountSats = amountSats,
            allowHighFeeOverride = allowHighFeeOverride
        ).getOrElse { return Result.failure(it) }

        val finalOutputs = buildList {
            add(BitcoinTxOutputSpec(cleanRecipient, amountSats))
            if (finalChange >= DUST_THRESHOLD_SATS) {
                add(BitcoinTxOutputSpec(changeAddr, finalChange))
            }
        }
        val finalVsize = BitcoinCryptoEngine.estimateTransactionVsize(selected, finalOutputs)

        return Result.success(
            PreparedBitcoinSendPlan(
                recipientAddress = cleanRecipient,
                amountSats = amountSats,
                feeRateSatPerVb = cleanFeeRate,
                estimatedVsizeBytes = finalVsize,
                feeSats = effectiveFee,
                changeAddress = changeAddr,
                changeSats = finalChange,
                selectedInputs = selected,
                outputs = finalOutputs,
                accountId = accountId,
                highFeeWarning = highFeeWarning,
                isSelfTransfer = isOwnSnapshotAddress(snapshot, cleanRecipient)
            )
        )
    }

    fun prepareBtcSendMax(
        snapshot: BitcoinWalletSnapshot,
        recipientAddress: String,
        feeRateSatPerVb: Int,
        accountId: String = "",
        allowHighFeeOverride: Boolean = false
    ): Result<PreparedBitcoinSendPlan> {
        val cleanRecipient = recipientAddress.trim()
        if (!BitcoinCryptoEngine.isValidMainnetAddress(cleanRecipient)) {
            return Result.failure(IllegalArgumentException("Enter a valid Bitcoin Mainnet address (bc1q..., bc1p..., 1..., or 3...)."))
        }
        if (feeRateSatPerVb > MAX_FEE_RATE_SAT_PER_VB) {
            return Result.failure(IllegalArgumentException("Fee rate ($feeRateSatPerVb sat/vB) exceeds safety cap ($MAX_FEE_RATE_SAT_PER_VB sat/vB)."))
        }
        val cleanFeeRate = feeRateSatPerVb.coerceAtLeast(1)
        val rawPositiveUtxos = snapshot.spendableUtxos.filter { it.valueSats in 1L..MAX_BTC_SATS }
        if (rawPositiveUtxos.isEmpty()) {
            return Result.failure(IllegalStateException("No spendable Bitcoin UTXOs available."))
        }
        val pendingFiltered = pendingSpentTracker.filterUnspentBtc(accountId, rawPositiveUtxos)
        if (pendingFiltered.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "All available Bitcoin UTXOs are already spent in a pending mempool transaction. Wait for confirmation or change output before sending again."
                )
            )
        }
        val economicalUtxos = pendingFiltered
            .filter { u ->
                val minEconomicalSats = runCatching {
                    Math.multiplyExact(inputMarginalVbytes(u.addressType), cleanFeeRate.toLong())
                }.getOrDefault(Long.MAX_VALUE)
                u.valueSats > minEconomicalSats
            }
            .sortedWith(compareByDescending<BitcoinUtxoInputSpec> { it.confirmed }.thenByDescending { it.valueSats })
        if (economicalUtxos.isEmpty()) {
            return Result.failure(
                IllegalStateException(
                    "Available Bitcoin UTXOs are uneconomical to spend at $cleanFeeRate sat/vB."
                )
            )
        }

        var totalInSats = 0L
        for (u in economicalUtxos) {
            totalInSats = try {
                Math.addExact(totalInSats, u.valueSats)
            } catch (ae: ArithmeticException) {
                return Result.failure(IllegalArgumentException("Bitcoin UTXO sum overflow.", ae))
            }
            if (totalInSats > MAX_BTC_SATS) {
                return Result.failure(IllegalArgumentException("Selected Bitcoin UTXO sum exceeds maximum BTC supply."))
            }
        }

        val finalVsize = BitcoinCryptoEngine.estimateTransactionVsize(
            economicalUtxos,
            listOf(BitcoinTxOutputSpec(cleanRecipient, totalInSats))
        )
        val feeSats = try {
            Math.multiplyExact(finalVsize, cleanFeeRate.toLong())
        } catch (ae: ArithmeticException) {
            return Result.failure(IllegalArgumentException("Bitcoin fee calculation overflow.", ae))
        }
        val sendAmountSats = totalInSats - feeSats
        if (sendAmountSats < DUST_THRESHOLD_SATS) {
            return Result.failure(
                IllegalStateException(
                    "Spendable Bitcoin balance (${formatBtc(totalInSats)} BTC) minus network fee ($feeSats sats) is below dust ($DUST_THRESHOLD_SATS sats)."
                )
            )
        }

        val highFeeWarning = enforceBtcFeeGuards(
            feeSats = feeSats,
            referenceAmountSats = sendAmountSats,
            allowHighFeeOverride = allowHighFeeOverride
        ).getOrElse { return Result.failure(it) }

        val changeAddr = snapshot.nextUnusedSegwitChangeAddress.ifBlank { snapshot.primarySegwitAddress }.trim()
        return Result.success(
            PreparedBitcoinSendPlan(
                recipientAddress = cleanRecipient,
                amountSats = sendAmountSats,
                feeRateSatPerVb = cleanFeeRate,
                estimatedVsizeBytes = finalVsize,
                feeSats = feeSats,
                changeAddress = changeAddr,
                changeSats = 0L,
                selectedInputs = economicalUtxos,
                outputs = listOf(BitcoinTxOutputSpec(cleanRecipient, sendAmountSats)),
                accountId = accountId,
                highFeeWarning = highFeeWarning,
                isSelfTransfer = isOwnSnapshotAddress(snapshot, cleanRecipient)
            )
        )
    }

    fun prepareBtcRbfBump(
        snapshot: BitcoinWalletSnapshot,
        originalTx: TransactionDetailRecord,
        newFeeRateSatPerVb: Int,
        accountId: String = "",
        allowHighFeeOverride: Boolean = false
    ): Result<PreparedBitcoinSendPlan> {
        if (!originalTx.isBitcoinTx) {
            return Result.failure(IllegalArgumentException("RBF fee bumping is only supported for Bitcoin transactions."))
        }
        if (!originalTx.isPendingMempool) {
            return Result.failure(IllegalStateException("Transaction is already confirmed and cannot be RBF fee-bumped."))
        }
        if (newFeeRateSatPerVb > MAX_FEE_RATE_SAT_PER_VB) {
            return Result.failure(IllegalArgumentException("Fee rate ($newFeeRateSatPerVb sat/vB) exceeds safety cap ($MAX_FEE_RATE_SAT_PER_VB sat/vB)."))
        }
        val cleanNewRate = newFeeRateSatPerVb.coerceAtLeast(1)

        if (originalTx.inputs.isEmpty() || originalTx.outputs.isEmpty()) {
            return Result.failure(IllegalStateException("Transaction input/output details are incomplete; sync Bitcoin wallet first."))
        }
        if (originalTx.btcRbfMeta != null && !originalTx.btcRbfMeta.isRbfSignaled) {
            return Result.failure(IllegalStateException("Original transaction did not signal BIP-125 RBF (nSequence < 0xfffffffe)."))
        }
        if (originalTx.inputs.none { it.sequence < 0xFFFFFFFEL }) {
            return Result.failure(IllegalStateException("Original transaction inputs did not signal BIP-125 RBF."))
        }
        for (out in originalTx.outputs) {
            val addr = out.address.trim()
            if (addr.isEmpty() || !BitcoinCryptoEngine.isValidMainnetAddress(addr)) {
                return Result.failure(IllegalStateException("Cannot RBF-bump transaction containing unaddressable output (e.g., OP_RETURN)."))
            }
            if (out.coinAtoms < BigInteger.valueOf(DUST_THRESHOLD_SATS) || out.coinAtoms > BigInteger.valueOf(MAX_BTC_SATS)) {
                return Result.failure(IllegalStateException("Cannot RBF-bump transaction containing sub-dust or invalid output amount."))
            }
        }

        val addrMap = snapshot.derivedAddresses.associateBy { it.address.trim().lowercase(Locale.US) }
        val origInputs = ArrayList<BitcoinUtxoInputSpec>(originalTx.inputs.size)
        val seenOrigOutpoints = HashSet<String>(originalTx.inputs.size)
        var origInputSumSats = 0L

        for (inp in originalTx.inputs) {
            val cleanSourceTxId = inp.sourceTxId.trim().lowercase(Locale.US)
            if (!HEX_64_REGEX.matches(cleanSourceTxId) || inp.sourceVout < 0) {
                return Result.failure(IllegalStateException("Original transaction input outpoint is missing; sync Bitcoin wallet before RBF bump."))
            }
            val outKey = PendingOutpoint.canonicalOutpointKey(cleanSourceTxId, inp.sourceVout)
            if (!seenOrigOutpoints.add(outKey)) {
                return Result.failure(IllegalStateException("Duplicate input outpoint in original transaction."))
            }
            if (inp.coinAtoms <= BigInteger.ZERO || inp.coinAtoms > BigInteger.valueOf(MAX_BTC_SATS)) {
                return Result.failure(IllegalStateException("Invalid input value in original transaction."))
            }
            val derived = addrMap[inp.address.trim().lowercase(Locale.US)]
                ?: return Result.failure(
                    IllegalStateException("Cannot RBF-bump transaction with external or unsynced input (${inp.address.ifBlank { "unknown" }}).")
                )
            val valSats = inp.coinAtoms.toLong()
            origInputSumSats = try {
                Math.addExact(origInputSumSats, valSats)
            } catch (ae: ArithmeticException) {
                return Result.failure(IllegalArgumentException("Original input sum overflow.", ae))
            }
            if (origInputSumSats > MAX_BTC_SATS) {
                return Result.failure(IllegalArgumentException("Original input sum exceeds maximum BTC supply."))
            }
            origInputs.add(
                BitcoinUtxoInputSpec(
                    txid = cleanSourceTxId,
                    vout = inp.sourceVout,
                    valueSats = valSats,
                    address = derived.address,
                    addressType = derived.addressType,
                    chainType = derived.chainType,
                    keyIndex = derived.index,
                    confirmed = true
                )
            )
        }

        val origOutputs = originalTx.outputs.map { BitcoinTxOutputSpec(it.address.trim(), it.coinAtoms.toLong()) }
        var origOutputSumSats = 0L
        for (out in origOutputs) {
            origOutputSumSats = try {
                Math.addExact(origOutputSumSats, out.amountSats)
            } catch (ae: ArithmeticException) {
                return Result.failure(IllegalArgumentException("Original output sum overflow.", ae))
            }
        }
        if (origInputSumSats <= origOutputSumSats) {
            return Result.failure(IllegalStateException("Original transaction has non-positive fee."))
        }
        val origFeeSats = Math.subtractExact(origInputSumSats, origOutputSumSats)
        val origVsize = (originalTx.btcRbfMeta?.vsizeBytes?.takeIf { it > 0L })
            ?: BitcoinCryptoEngine.estimateTransactionVsize(origInputs, origOutputs)
        val origFeeRate = (originalTx.btcRbfMeta?.feeRateSatPerVb?.takeIf { it > 0.0 })
            ?: (origFeeSats.toDouble() / origVsize.toDouble())

        if (cleanNewRate.toDouble() <= origFeeRate) {
            return Result.failure(
                IllegalArgumentException(
                    "Replacement fee rate ($cleanNewRate sat/vB) must exceed original fee rate (${String.format(Locale.US, "%.2f", origFeeRate)} sat/vB)."
                )
            )
        }

        val ownIndices = ArrayList<Int>()
        val externalIndices = ArrayList<Int>()
        originalTx.outputs.forEachIndexed { idx, out ->
            val isOwn = out.isOwnDerivedAddress || addrMap.containsKey(out.address.trim().lowercase(Locale.US))
            if (isOwn) ownIndices.add(idx) else externalIndices.add(idx)
        }

        val reducibleIdx: Int? = if (externalIndices.isNotEmpty()) {
            ownIndices.lastOrNull { idx ->
                addrMap[origOutputs[idx].address.lowercase(Locale.US)]?.chainType == HdChainType.CHANGE
            } ?: ownIndices.maxByOrNull { origOutputs[it].amountSats }
        } else {
            ownIndices.maxByOrNull { origOutputs[it].amountSats } ?: ownIndices.lastOrNull()
        }

        val fixedIndices = origOutputs.indices.filter { it != reducibleIdx }
        val fixedOutputsSum = fixedIndices.fold(0L) { acc, idx -> Math.addExact(acc, origOutputs[idx].amountSats) }

        val fallbackChangeAddr = snapshot.nextUnusedSegwitChangeAddress.ifBlank { snapshot.primarySegwitAddress }.trim()
        val changeOutAddr = reducibleIdx?.let { origOutputs[it].address } ?: fallbackChangeAddr

        fun requiredFeeForVsize(vsize: Long): Long? {
            val targetAtRate = runCatching { Math.multiplyExact(vsize, cleanNewRate.toLong()) }.getOrNull() ?: return null
            val minBip125 = runCatching { Math.addExact(origFeeSats, vsize) }.getOrNull() ?: return null
            return maxOf(targetAtRate, minBip125)
        }

        var selectedInputs = origInputs.toMutableList()
        var currentInputSum = origInputSumSats
        var finalInputs: List<BitcoinUtxoInputSpec> = origInputs
        var finalOutputs: List<BitcoinTxOutputSpec>? = null
        var finalVsize = 0L
        var finalFeeSats = 0L
        var finalChangeSats = 0L

        fun tryFitOutputs(
            candInputs: List<BitcoinUtxoInputSpec>,
            candInputSum: Long,
            allowLargerMinerBurn: Boolean = false
        ): Boolean {
            if (reducibleIdx != null) {
                val candVsizeWithReducible = BitcoinCryptoEngine.estimateTransactionVsize(candInputs, origOutputs)
                val reqFeeWithReducible = requiredFeeForVsize(candVsizeWithReducible) ?: return false
                val neededWithReducible = runCatching {
                    Math.addExact(Math.addExact(fixedOutputsSum, DUST_THRESHOLD_SATS), reqFeeWithReducible)
                }.getOrNull() ?: Long.MAX_VALUE
                if (candInputSum >= neededWithReducible) {
                    val newReducibleAmt = Math.subtractExact(Math.subtractExact(candInputSum, fixedOutputsSum), reqFeeWithReducible)
                    val builtOuts = origOutputs.mapIndexed { idx, out ->
                        if (idx == reducibleIdx) out.copy(amountSats = newReducibleAmt) else out
                    }
                    val actualVsize = BitcoinCryptoEngine.estimateTransactionVsize(candInputs, builtOuts)
                    val actualMinFee = requiredFeeForVsize(actualVsize) ?: return false
                    if (reqFeeWithReducible >= actualMinFee) {
                        finalInputs = candInputs.toList()
                        finalOutputs = builtOuts
                        finalVsize = actualVsize
                        finalFeeSats = reqFeeWithReducible
                        finalChangeSats = if (externalIndices.isNotEmpty()) newReducibleAmt else 0L
                        return true
                    }
                }
                if (externalIndices.isNotEmpty()) {
                    // External outputs exist: drop change output if leftover < DUST_THRESHOLD_SATS (or as fallback if no extra UTXOs can fund change)
                    val outputsWithoutChange = fixedIndices.map { origOutputs[it] }
                    val vsizeNoChange = BitcoinCryptoEngine.estimateTransactionVsize(candInputs, outputsWithoutChange)
                    val reqFeeNoChange = requiredFeeForVsize(vsizeNoChange) ?: return false
                    val neededNoChange = runCatching { Math.addExact(fixedOutputsSum, reqFeeNoChange) }.getOrNull() ?: Long.MAX_VALUE
                    if (candInputSum >= neededNoChange) {
                        val leftover = Math.subtractExact(candInputSum, neededNoChange)
                        if (leftover < DUST_THRESHOLD_SATS || allowLargerMinerBurn) {
                            finalInputs = candInputs.toList()
                            finalOutputs = outputsWithoutChange
                            finalVsize = vsizeNoChange
                            finalFeeSats = Math.subtractExact(candInputSum, fixedOutputsSum)
                            finalChangeSats = 0L
                            return true
                        }
                    }
                }
                return false
            } else {
                // Original tx had no own/change output (only external outputs)
                if (candInputs.size == origInputs.size) {
                    // Cannot satisfy BIP-125 fee bump without adding inputs
                    return false
                }
                if (BitcoinCryptoEngine.isValidMainnetAddress(fallbackChangeAddr)) {
                    val outputsWithNewChange = origOutputs + BitcoinTxOutputSpec(fallbackChangeAddr, DUST_THRESHOLD_SATS)
                    val vsizeWithChange = BitcoinCryptoEngine.estimateTransactionVsize(candInputs, outputsWithNewChange)
                    val reqFeeWithChange = requiredFeeForVsize(vsizeWithChange) ?: return false
                    val neededWithChange = runCatching {
                        Math.addExact(Math.addExact(origOutputSumSats, DUST_THRESHOLD_SATS), reqFeeWithChange)
                    }.getOrNull() ?: Long.MAX_VALUE
                    if (candInputSum >= neededWithChange) {
                        val newChangeAmt = Math.subtractExact(Math.subtractExact(candInputSum, origOutputSumSats), reqFeeWithChange)
                        val builtOuts = origOutputs + BitcoinTxOutputSpec(fallbackChangeAddr, newChangeAmt)
                        finalInputs = candInputs.toList()
                        finalOutputs = builtOuts
                        finalVsize = BitcoinCryptoEngine.estimateTransactionVsize(candInputs, builtOuts)
                        finalFeeSats = reqFeeWithChange
                        finalChangeSats = newChangeAmt
                        return true
                    }
                }
                val vsizeNoChange = BitcoinCryptoEngine.estimateTransactionVsize(candInputs, origOutputs)
                val reqFeeNoChange = requiredFeeForVsize(vsizeNoChange) ?: return false
                val neededNoChange = runCatching { Math.addExact(origOutputSumSats, reqFeeNoChange) }.getOrNull() ?: Long.MAX_VALUE
                if (candInputSum >= neededNoChange) {
                    val leftover = Math.subtractExact(candInputSum, neededNoChange)
                    if (leftover < DUST_THRESHOLD_SATS || allowLargerMinerBurn || !BitcoinCryptoEngine.isValidMainnetAddress(fallbackChangeAddr)) {
                        finalInputs = candInputs.toList()
                        finalOutputs = origOutputs
                        finalVsize = vsizeNoChange
                        finalFeeSats = Math.subtractExact(candInputSum, origOutputSumSats)
                        finalChangeSats = 0L
                        return true
                    }
                }
                return false
            }
        }

        if (!tryFitOutputs(selectedInputs, currentInputSum)) {
            val replacedTxIdLower = originalTx.txId.trim().lowercase()
            val extraPool = pendingSpentTracker.filterUnspentBtc(accountId, snapshot.spendableUtxos)
                .filter { it.valueSats in 1L..MAX_BTC_SATS }
                .filterNot { it.txid.trim().lowercase() == replacedTxIdLower }
                .filterNot { PendingOutpoint.canonicalOutpointKey(it.txid, it.vout) in seenOrigOutpoints }
                .filter { u ->
                    val minEconomical = runCatching {
                        Math.multiplyExact(inputMarginalVbytes(u.addressType), cleanNewRate.toLong())
                    }.getOrDefault(Long.MAX_VALUE)
                    u.valueSats > minEconomical
                }
                .sortedWith(compareByDescending<BitcoinUtxoInputSpec> { it.confirmed }.thenByDescending { it.valueSats })

            for (extra in extraPool) {
                selectedInputs.add(extra)
                currentInputSum = try {
                    Math.addExact(currentInputSum, extra.valueSats)
                } catch (ae: ArithmeticException) {
                    return Result.failure(IllegalArgumentException("RBF replacement input sum overflow.", ae))
                }
                if (currentInputSum > MAX_BTC_SATS) {
                    return Result.failure(IllegalArgumentException("RBF replacement input sum exceeds maximum BTC supply."))
                }
                if (tryFitOutputs(selectedInputs, currentInputSum)) break
            }
            if (finalOutputs == null && !tryFitOutputs(origInputs, origInputSumSats, allowLargerMinerBurn = true)) {
                tryFitOutputs(selectedInputs, currentInputSum, allowLargerMinerBurn = true)
            }
        }

        val resolvedOutputs = finalOutputs ?: return Result.failure(
            IllegalStateException("Insufficient spendable BTC balance to RBF-bump fee to $cleanNewRate sat/vB.")
        )
        val exactBalancedFee = Math.subtractExact(
            finalInputs.sumOf { it.valueSats },
            resolvedOutputs.sumOf { it.amountSats }
        )
        require(exactBalancedFee == finalFeeSats) {
            "RBF fee invariant mismatch: input-output delta ($exactBalancedFee sats) != planned fee ($finalFeeSats sats)."
        }
        val isSelfTransfer = externalIndices.isEmpty()
        val recipientAddr = if (isSelfTransfer) {
            resolvedOutputs.first().address
        } else {
            origOutputs[externalIndices.first()].address
        }
        val sendAmountSats = if (isSelfTransfer) {
            resolvedOutputs.sumOf { it.amountSats }
        } else {
            externalIndices.sumOf { origOutputs[it].amountSats }
        }
        val highFeeWarning = enforceBtcFeeGuards(
            feeSats = finalFeeSats,
            referenceAmountSats = sendAmountSats.coerceAtLeast(DUST_THRESHOLD_SATS),
            allowHighFeeOverride = allowHighFeeOverride
        ).getOrElse { return Result.failure(it) }

        return Result.success(
            PreparedBitcoinSendPlan(
                recipientAddress = recipientAddr,
                amountSats = sendAmountSats,
                feeRateSatPerVb = cleanNewRate,
                estimatedVsizeBytes = finalVsize,
                feeSats = finalFeeSats,
                changeAddress = if (finalChangeSats > 0L) changeOutAddr else "",
                changeSats = finalChangeSats,
                selectedInputs = finalInputs,
                outputs = resolvedOutputs,
                accountId = accountId,
                highFeeWarning = highFeeWarning,
                isRbfReplacement = true,
                replacedTxId = originalTx.txId.trim(),
                originalFeeSats = origFeeSats,
                originalFeeRateSatPerVb = origFeeRate,
                isSelfTransfer = isSelfTransfer
            )
        )
    }

    /**
     * Phase 4 BTC <-> ML Atomic Swap: prepares a Bitcoin P2WSH HTLC funding transaction locking
     * [amountSats] into the deterministic P2WSH contract sharing [secretHashHex] with Mintlayer.
     */
    fun prepareBtcHtlcFunding(
        snapshot: BitcoinWalletSnapshot,
        secretHashHex: String,
        counterpartySpendPubKeyHex: String,
        amountSats: Long,
        refundCsvBlocks: Int = MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS,
        feeRateSatPerVb: Int = snapshot.recommendedFees.halfHourFeeSatPerVb,
        mlCounterpartyTimelockBlocks: Long? = null,
        role: HtlcSwapRole = HtlcSwapRole.RESPONDER,
        generatedSecretPreimageHex: String? = null,
        accountId: String = ""
    ): Result<PreparedBitcoinSendPlan> {
        if (mlCounterpartyTimelockBlocks != null) {
            MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                btcCsvBlocks = refundCsvBlocks,
                mlLockBlocks = mlCounterpartyTimelockBlocks,
                role = role
            ).onFailure { err ->
                return Result.failure(err)
            }
        }
        val contract = runCatching {
            BitcoinCryptoEngine.buildBtcHtlcContract(
                secretHashHex = secretHashHex,
                spendPubKeyHex = counterpartySpendPubKeyHex,
                refundPubKeyHex = snapshot.primarySegwitPubKeyHex,
                refundCsvBlocks = refundCsvBlocks
            )
        }.getOrElse { err ->
            return Result.failure(err)
        }
        return prepareBtcSend(
            snapshot = snapshot,
            recipientAddress = contract.p2wshAddress,
            amountSats = amountSats,
            feeRateSatPerVb = feeRateSatPerVb,
            accountId = accountId
        ).map { plan ->
            plan.copy(
                htlcContractSpec = contract,
                htlcSwapRole = role,
                htlcSecretPreimageHex = generatedSecretPreimageHex?.trim()?.takeIf { it.isNotBlank() },
                mlCounterpartyTimelockBlocks = mlCounterpartyTimelockBlocks
            )
        }
    }

    private fun buildOptimisticInputs(inputs: List<BitcoinUtxoInputSpec>): List<DecodedTxInputItem> =
        inputs.mapIndexed { idx, inp ->
            val cleanTxid = inp.txid.trim().lowercase(Locale.US)
            DecodedTxInputItem(
                index = idx,
                inputType = "BTC UTXO",
                sourceOutpoint = if (cleanTxid.isNotBlank()) "${cleanTxid.take(10)}…:${inp.vout}" else "",
                address = inp.address,
                isOwnDerivedAddress = true,
                derivedPathLabel = "${if (inp.addressType == BitcoinAddressType.NATIVE_SEGWIT_BIP84) "84'" else "49'"}/${inp.chainType.pathBranch}/${inp.keyIndex}",
                coinAtoms = BigInteger.valueOf(inp.valueSats),
                coinSymbol = "BTC",
                coinDecimals = 8,
                sourceTxId = cleanTxid,
                sourceVout = inp.vout,
                sequence = BitcoinCryptoEngine.RBF_SEQUENCE
            )
        }

    private fun buildOptimisticOutputs(
        plan: PreparedBitcoinSendPlan,
        isSelfTransfer: Boolean
    ): List<DecodedTxOutputItem> =
        plan.outputs.mapIndexed { idx, out ->
            val isOwnOut = isSelfTransfer ||
                (plan.changeAddress.isNotBlank() && out.address.equals(plan.changeAddress, ignoreCase = true)) ||
                plan.selectedInputs.any { it.address.equals(out.address, ignoreCase = true) }
            val outType = when {
                out.address.startsWith("bc1p", ignoreCase = true) -> "V1_P2TR"
                out.address.startsWith("bc1q", ignoreCase = true) && out.address.length > 44 -> "V0_P2WSH"
                out.address.startsWith("bc1q", ignoreCase = true) -> "V0_P2WPKH"
                out.address.startsWith("3") -> "P2SH"
                else -> "P2PKH"
            }
            DecodedTxOutputItem(
                index = idx,
                outputType = outType,
                address = out.address,
                isOwnDerivedAddress = isOwnOut,
                coinAtoms = BigInteger.valueOf(out.amountSats),
                coinSymbol = "BTC",
                coinDecimals = 8
            )
        }

    private fun buildOptimisticRbfMeta(
        signed: SignedBitcoinTransactionResult,
        outputs: List<BitcoinTxOutputSpec>
    ): BtcRbfMetadata {
        val rate = if (signed.vsizeBytes > 0L && signed.feeSats > 0L) {
            signed.feeSats.toDouble() / signed.vsizeBytes.toDouble()
        } else 0.0
        val hasBadOutput = outputs.isEmpty() || outputs.any {
            it.address.isBlank() || it.amountSats < DUST_THRESHOLD_SATS
        }
        return BtcRbfMetadata(
            isRbfSignaled = true,
            vsizeBytes = signed.vsizeBytes,
            feeRateSatPerVb = rate,
            allInputsOwn = true,
            canRbfBump = signed.vsizeBytes > 0L && !hasBadOutput
        )
    }

    suspend fun signAndBroadcastBtcSend(
        vaultManager: WalletVaultManager,
        plan: PreparedBitcoinSendPlan,
        persistenceStore: HtlcSwapPersistenceStore? = null,
        unlockedCipher: Cipher? = null
    ): Result<BroadcastBitcoinOutcome> = withContext(Dispatchers.IO) {
        val signed = vaultManager.withDecryptedSecret(
            expectedAccountId = plan.accountId.takeIf { it.isNotBlank() },
            unlockedCipher = unlockedCipher
        ) { mnemonic, passphrase ->
            BitcoinCryptoEngine.buildAndSignTransaction(
                mnemonic = mnemonic,
                passphrase = passphrase,
                inputs = plan.selectedInputs,
                outputs = plan.outputs
            )
        }.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        // P0-2: Durably persist Bitcoin P2WSH HTLC contract & witnessScriptHex BEFORE broadcasting
        // so app crashes/dismissals/timeouts never lose the witness script required for CSV refund.
        val htlcSpec = plan.htlcContractSpec
        val p2wshVout = if (htlcSpec != null) {
            plan.outputs.indexOfFirst { it.address.equals(htlcSpec.p2wshAddress, ignoreCase = true) }.coerceAtLeast(0)
        } else 0
        var persistedSwapId: String? = null
        if (htlcSpec != null && persistenceStore != null) {
            val swapId = HtlcSwapPersistenceStore.buildSwapId(
                chainLeg = HtlcSwapChainLeg.BITCOIN,
                secretHashHex = htlcSpec.secretHashHex,
                fundingTxId = signed.txid
            )
            val preBroadcastRecord = PersistedHtlcSwapRecord(
                swapId = swapId,
                chainLeg = HtlcSwapChainLeg.BITCOIN,
                role = plan.htlcSwapRole,
                status = HtlcSwapLifecycleStatus.PREPARED_PRE_BROADCAST,
                secretPreimageHex = plan.htlcSecretPreimageHex.orEmpty(),
                secretHashHex = htlcSpec.secretHashHex,
                assetSymbol = "BTC",
                amountDisplay = "${formatBtc(plan.amountSats)} BTC",
                amountBaseUnits = plan.amountSats.toString(),
                mlRefundTimelockBlocks = plan.mlCounterpartyTimelockBlocks ?: 0L,
                p2wshAddress = htlcSpec.p2wshAddress,
                witnessScriptHex = htlcSpec.witnessScriptHex,
                spendPubKeyHex = htlcSpec.spendPubKeyHex,
                refundPubKeyHex = htlcSpec.refundPubKeyHex,
                refundCsvBlocks = htlcSpec.refundCsvBlocks,
                fundingTxId = signed.txid,
                fundingVout = p2wshVout,
                accountId = plan.accountId
            )
            persistenceStore.upsertBeforeBroadcast(preBroadcastRecord).getOrElse { persistErr ->
                return@withContext Result.failure(
                    IllegalStateException(
                        "Refused to broadcast Bitcoin P2WSH HTLC because witness script could not be durably persisted: ${persistErr.message}",
                        persistErr
                    )
                )
            }
            persistedSwapId = swapId
        }

        val broadcastTxid = esplora.broadcastRawTx(signed.rawTxHex).getOrElse { err ->
            persistedSwapId?.let { id -> persistenceStore?.markBroadcastFailed(id) }
            return@withContext Result.failure(err)
        }

        val effectiveTxid = broadcastTxid.ifBlank { signed.txid }
        // P1-4: Immediately mark broadcast inputs pending-spent so rapid consecutive sends cannot
        // reselect the same UTXOs and accidentally RBF-replace this in-flight transaction.
        pendingSpentTracker.markBtcSpent(
            accountId = plan.accountId,
            inputs = plan.selectedInputs,
            spendingTxId = effectiveTxid
        )
        if (persistedSwapId != null && persistenceStore != null) {
            persistenceStore.markBroadcasted(
                swapId = persistedSwapId,
                fundingTxId = effectiveTxid,
                fundingVout = p2wshVout
            )
        }
        val isHtlc = plan.htlcContractSpec != null
        val isSelfTransfer = !isHtlc && (
            plan.isSelfTransfer ||
                plan.outputs.all { out ->
                    (plan.changeAddress.isNotBlank() && out.address.equals(plan.changeAddress, ignoreCase = true)) ||
                        plan.selectedInputs.any { inp -> inp.address.equals(out.address, ignoreCase = true) }
                }
            )
        val optimisticAction = when {
            isHtlc -> WalletTxActionType.BTC_HTLC_SWAP
            isSelfTransfer -> WalletTxActionType.SELF_TRANSFER
            else -> WalletTxActionType.BTC_SENT
        }
        val optimisticNetSats = if (isSelfTransfer) -signed.feeSats else -(plan.amountSats + signed.feeSats)
        val optimistic = TransactionDetailRecord(
            txId = effectiveTxid,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = System.currentTimeMillis(),
            actionType = optimisticAction,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = plan.recipientAddress,
            inputs = buildOptimisticInputs(plan.selectedInputs),
            outputs = buildOptimisticOutputs(plan, isSelfTransfer),
            dexMeta = plan.htlcContractSpec?.let { spec ->
                DecodedDexTxMeta(
                    orderId = "BTC P2WSH ${spec.secretHashHex.take(12)}…",
                    actionSummary = "Funded Bitcoin HTLC (${spec.refundCsvBlocks} BTC blocks CSV)",
                    giveAssetLabel = "${formatBtc(plan.amountSats)} BTC",
                    askAssetLabel = "Mintlayer ML Atomic Swap"
                )
            },
            memoOrNote = "Broadcast to Bitcoin Mainnet mempool (${plan.feeRateSatPerVb} sat/vB, ${signed.vsizeBytes} vB)",
            assetSymbol = "BTC",
            btcNetSats = optimisticNetSats,
            btcFeeSats = signed.feeSats,
            btcRbfMeta = buildOptimisticRbfMeta(signed, plan.outputs)
        )

        Result.success(
            BroadcastBitcoinOutcome(
                txid = effectiveTxid,
                rawTxHex = signed.rawTxHex,
                optimisticRecord = optimistic,
                htlcContractSpec = plan.htlcContractSpec
            )
        )
    }

    suspend fun signAndBroadcastBtcRbfBump(
        vaultManager: WalletVaultManager,
        plan: PreparedBitcoinSendPlan,
        persistenceStore: HtlcSwapPersistenceStore? = null,
        unlockedCipher: Cipher? = null
    ): Result<BroadcastBitcoinOutcome> = withContext(Dispatchers.IO) {
        val cleanReplacedTxId = plan.replacedTxId?.trim()?.lowercase(Locale.US).orEmpty()
        if (!plan.isRbfReplacement || !HEX_64_REGEX.matches(cleanReplacedTxId)) {
            return@withContext Result.failure(
                IllegalArgumentException("Expected a prepared Bitcoin RBF replacement plan with a valid replacedTxId.")
            )
        }
        val signed = vaultManager.withDecryptedSecret(
            expectedAccountId = plan.accountId.takeIf { it.isNotBlank() },
            unlockedCipher = unlockedCipher
        ) { mnemonic, passphrase ->
            BitcoinCryptoEngine.buildAndSignTransaction(
                mnemonic = mnemonic,
                passphrase = passphrase,
                inputs = plan.selectedInputs,
                outputs = plan.outputs
            )
        }.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val broadcastTxid = esplora.broadcastRawTx(signed.rawTxHex).getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val effectiveTxid = broadcastTxid.ifBlank { signed.txid }

        pendingSpentTracker.markBtcSpent(
            accountId = plan.accountId,
            inputs = plan.selectedInputs,
            spendingTxId = effectiveTxid
        )

        var matchedHtlcRecord: PersistedHtlcSwapRecord? = null
        if (persistenceStore != null) {
            val matchingHtlcRecords = persistenceStore.listActive()
                .filter { rec ->
                    rec.chainLeg == HtlcSwapChainLeg.BITCOIN &&
                        rec.fundingTxId.equals(cleanReplacedTxId, ignoreCase = true)
                }
            for (rec in matchingHtlcRecords) {
                val newFundingVout = plan.outputs.indexOfFirst { out ->
                    rec.p2wshAddress.isNotBlank() && out.address.equals(rec.p2wshAddress, ignoreCase = true)
                }
                if (newFundingVout >= 0) {
                    persistenceStore.updateStatus(
                        swapId = rec.swapId,
                        status = HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL,
                        fundingTxId = effectiveTxid,
                        fundingVout = newFundingVout
                    )
                    matchedHtlcRecord = rec.copy(fundingTxId = effectiveTxid, fundingVout = newFundingVout)
                }
            }
        }

        val isHtlc = matchedHtlcRecord != null || plan.htlcContractSpec != null
        val isSelfTransfer = !isHtlc && (
            plan.isSelfTransfer ||
                plan.outputs.all { out ->
                    (plan.changeAddress.isNotBlank() && out.address.equals(plan.changeAddress, ignoreCase = true)) ||
                        plan.selectedInputs.any { inp -> inp.address.equals(out.address, ignoreCase = true) }
                }
            )
        val optimisticAction = when {
            isHtlc -> WalletTxActionType.BTC_HTLC_SWAP
            isSelfTransfer -> WalletTxActionType.SELF_TRANSFER
            else -> WalletTxActionType.BTC_SENT
        }
        val optimisticNetSats = if (isSelfTransfer) -signed.feeSats else -(plan.amountSats + signed.feeSats)
        val optimistic = TransactionDetailRecord(
            txId = effectiveTxid,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = System.currentTimeMillis(),
            actionType = optimisticAction,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = plan.recipientAddress,
            inputs = buildOptimisticInputs(plan.selectedInputs),
            outputs = buildOptimisticOutputs(plan, isSelfTransfer),
            dexMeta = matchedHtlcRecord?.let { rec ->
                DecodedDexTxMeta(
                    orderId = "BTC P2WSH ${rec.secretHashHex.take(12)}…",
                    actionSummary = "RBF-Bumped Bitcoin HTLC Funding (${rec.refundCsvBlocks} BTC blocks CSV)",
                    giveAssetLabel = rec.amountDisplay.ifBlank { "${formatBtc(plan.amountSats)} BTC" },
                    askAssetLabel = "Mintlayer ML Atomic Swap"
                )
            },
            memoOrNote = "RBF Replacement (${plan.feeRateSatPerVb} sat/vB, ${signed.vsizeBytes} vB; replaced ${cleanReplacedTxId.take(12)}…)",
            assetSymbol = "BTC",
            btcNetSats = optimisticNetSats,
            btcFeeSats = signed.feeSats,
            btcRbfMeta = buildOptimisticRbfMeta(signed, plan.outputs)
        )

        Result.success(
            BroadcastBitcoinOutcome(
                txid = effectiveTxid,
                rawTxHex = signed.rawTxHex,
                optimisticRecord = optimistic,
                htlcContractSpec = plan.htlcContractSpec,
                replacedTxId = cleanReplacedTxId
            )
        )
    }

    private data class VerifiedHtlcOutpoint(
        val parsedHtlc: ParsedBtcHtlcScript,
        val fundingTxJson: JSONObject
    )

    /**
     * P1-3: Cross-verifies `htlcTxid:htlcVout` against live Esplora transaction data BEFORE signing
     * a Bitcoin P2WSH HTLC Claim or Refund:
     *  1. Parses [witnessScriptHex] strictly (fails closed on malformed/unsupported scripts).
     *  2. Derives expected P2WSH `scriptpubkey` (`0020<sha256(witnessScript)>`) and `bc1q...` address.
     *  3. Fetches `/tx/{txid}` and `/tx/{txid}/outspend/{vout}` via [esplora] (falling back to
     *     `/address/{p2wsh}/txs` when a port does not implement those endpoints) and confirms
     *     `htlcTxid:htlcVout` exists, is not already spent, has `scriptpubkey == P2WSH(witnessScript)`,
     *     and `value == htlcAmountSats`.
     */
    internal suspend fun verifyBtcHtlcOutpointViaEsplora(
        htlcTxid: String,
        htlcVout: Int,
        htlcAmountSats: Long,
        witnessScriptHex: String
    ): Result<ParsedBtcHtlcScript> =
        verifyBtcHtlcOutpointDetailedViaEsplora(
            htlcTxid = htlcTxid,
            htlcVout = htlcVout,
            htlcAmountSats = htlcAmountSats,
            witnessScriptHex = witnessScriptHex
        ).map { it.parsedHtlc }

    private suspend fun verifyBtcHtlcOutpointDetailedViaEsplora(
        htlcTxid: String,
        htlcVout: Int,
        htlcAmountSats: Long,
        witnessScriptHex: String
    ): Result<VerifiedHtlcOutpoint> {
        val cleanTxid = htlcTxid.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
        val cleanScript = witnessScriptHex.trim().removePrefix("0x").removePrefix("0X")
        val parsedHtlc = BitcoinCryptoEngine.parseHtlcWitnessScript(cleanScript)
            ?: return Result.failure(
                IllegalArgumentException(
                    "Malformed or unsupported Bitcoin P2WSH HTLC witness script; refusing to sign or broadcast."
                )
            )
        val expectedSpkHex = runCatching { BitcoinCryptoEngine.p2wshScriptPubKeyHex(cleanScript) }
            .getOrElse { err -> return Result.failure(err) }
            .lowercase(Locale.US)
        val expectedP2wshAddress = runCatching { BitcoinCryptoEngine.p2wshAddressFromWitnessScript(cleanScript) }
            .getOrElse { err -> return Result.failure(err) }

        var fundingTx: JSONObject? = null
        var alreadySpentByTxid: String? = null

        val directTxRes = esplora.fetchTxJsonResult(cleanTxid)
        if (directTxRes.isSuccess) {
            fundingTx = directTxRes.getOrThrow()
            val outspendRes = esplora.fetchTxOutspendResult(cleanTxid, htlcVout)
            if (outspendRes.isSuccess) {
                if (outspendRes.getOrThrow()) {
                    alreadySpentByTxid = "on-chain spend"
                }
            } else {
                val outspendErr = outspendRes.exceptionOrNull()
                if (outspendErr is UnsupportedOperationException) {
                    val txs = esplora.fetchAddressTxsResult(expectedP2wshAddress).getOrElse { err ->
                        return Result.failure(
                            IOException(
                                "Unable to verify Bitcoin HTLC spend status ($cleanTxid:$htlcVout) via Esplora: ${err.message}",
                                err
                            )
                        )
                    }
                    for (i in 0 until txs.length()) {
                        val txObj = txs.optJSONObject(i) ?: continue
                        val txid = txObj.optString("txid", "").trim().lowercase(Locale.US)
                        val vinArr = txObj.optJSONArray("vin") ?: continue
                        for (j in 0 until vinArr.length()) {
                            val vin = vinArr.optJSONObject(j) ?: continue
                            val prevTxid = vin.optString("txid", "").trim().lowercase(Locale.US)
                            val prevVout = vin.optInt("vout", -1)
                            if (prevTxid == cleanTxid && prevVout == htlcVout) {
                                alreadySpentByTxid = txid.ifBlank { "unknown" }
                            }
                        }
                    }
                } else {
                    return Result.failure(
                        IOException(
                            "Unable to verify Bitcoin HTLC outspend status ($cleanTxid:$htlcVout) via Esplora: ${outspendErr?.message}",
                            outspendErr
                        )
                    )
                }
            }
        } else {
            val directErr = directTxRes.exceptionOrNull()
            if (directErr !is UnsupportedOperationException) {
                return Result.failure(
                    IOException(
                        "Unable to verify Bitcoin HTLC outpoint ($cleanTxid:$htlcVout) via Esplora before signing: ${directErr?.message}",
                        directErr
                    )
                )
            }
            val txs = esplora.fetchAddressTxsResult(expectedP2wshAddress).getOrElse { err ->
                return Result.failure(
                    IOException(
                        "Unable to verify Bitcoin HTLC outpoint ($cleanTxid:$htlcVout) via Esplora before signing: ${err.message}",
                        err
                    )
                )
            }
            for (i in 0 until txs.length()) {
                val txObj = txs.optJSONObject(i) ?: continue
                val txid = txObj.optString("txid", "").trim().lowercase(Locale.US)
                if (txid == cleanTxid) {
                    fundingTx = txObj
                }
                val vinArr = txObj.optJSONArray("vin")
                if (vinArr != null) {
                    for (j in 0 until vinArr.length()) {
                        val vin = vinArr.optJSONObject(j) ?: continue
                        val prevTxid = vin.optString("txid", "").trim().lowercase(Locale.US)
                        val prevVout = vin.optInt("vout", -1)
                        if (prevTxid == cleanTxid && prevVout == htlcVout) {
                            alreadySpentByTxid = txid.ifBlank { "unknown" }
                        }
                    }
                }
            }
        }

        val resolvedFundingTx = fundingTx ?: return Result.failure(
            IllegalStateException(
                "Bitcoin HTLC funding transaction $cleanTxid was not found at expected P2WSH address $expectedP2wshAddress."
            )
        )
        if (alreadySpentByTxid != null) {
            return Result.failure(
                IllegalStateException(
                    "Bitcoin HTLC outpoint $cleanTxid:$htlcVout is already spent ($alreadySpentByTxid)."
                )
            )
        }
        val voutArr = resolvedFundingTx.optJSONArray("vout")
        if (voutArr == null || htlcVout < 0 || htlcVout >= voutArr.length()) {
            return Result.failure(
                IllegalArgumentException(
                    "Bitcoin HTLC output index vout=$htlcVout does not exist in funding transaction $cleanTxid."
                )
            )
        }
        val voutObj = voutArr.optJSONObject(htlcVout)
            ?: return Result.failure(IllegalArgumentException("Missing vout[$htlcVout] in funding transaction $cleanTxid."))

        val actualSpkHex = voutObj.optString("scriptpubkey", "").trim().lowercase(Locale.US)
        if (actualSpkHex != expectedSpkHex) {
            return Result.failure(
                IllegalStateException(
                    "Bitcoin HTLC scriptPubKey mismatch at $cleanTxid:$htlcVout: on-chain output does not match P2WSH(witnessScript)."
                )
            )
        }
        val actualValueSats = voutObj.optLong("value", -1L)
        if (actualValueSats != htlcAmountSats) {
            return Result.failure(
                IllegalStateException(
                    "Bitcoin HTLC amount mismatch at $cleanTxid:$htlcVout: on-chain output holds $actualValueSats sats, not $htlcAmountSats sats."
                )
            )
        }
        return Result.success(VerifiedHtlcOutpoint(parsedHtlc, resolvedFundingTx))
    }

    suspend fun signAndBroadcastBtcHtlcClaim(
        vaultManager: WalletVaultManager,
        htlcTxid: String,
        htlcVout: Int,
        htlcAmountSats: Long,
        witnessScriptHex: String,
        secretPreimageHex: String,
        destinationAddress: String,
        feeRateSatPerVb: Int,
        expectedAccountId: String = "",
        persistenceStore: HtlcSwapPersistenceStore? = null,
        unlockedCipher: Cipher? = null
    ): Result<BroadcastBitcoinOutcome> = withContext(Dispatchers.IO) {
        val cleanTxid = htlcTxid.trim().removePrefix("0x").removePrefix("0X").lowercase()
        val cleanDest = destinationAddress.trim()
        val cleanScript = witnessScriptHex.trim().removePrefix("0x").removePrefix("0X")
        val cleanPreimage = secretPreimageHex.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)

        if (cleanTxid.length != 64 || !cleanTxid.all { it in '0'..'9' || it in 'a'..'f' }) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid 64-hex Bitcoin HTLC funding txid."))
        }
        if (htlcVout < 0) {
            return@withContext Result.failure(IllegalArgumentException("Bitcoin HTLC output index (vout) must be >= 0."))
        }
        if (cleanPreimage.length != 64 || !cleanPreimage.all { it in '0'..'9' || it in 'a'..'f' }) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid 32-byte (64-hex) HTLC secret preimage."))
        }
        if (!BitcoinCryptoEngine.isValidMainnetAddress(cleanDest)) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid Bitcoin Mainnet destination address."))
        }
        if (htlcAmountSats !in DUST_THRESHOLD_SATS..MAX_BTC_SATS) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Bitcoin HTLC amount ($htlcAmountSats sats)."))
        }
        if (feeRateSatPerVb > MAX_FEE_RATE_SAT_PER_VB) {
            return@withContext Result.failure(IllegalArgumentException("Fee rate ($feeRateSatPerVb sat/vB) exceeds safety cap ($MAX_FEE_RATE_SAT_PER_VB sat/vB)."))
        }
        val feeSats = estimateHtlcSpendFeeSats(isRefund = false, feeRateSatPerVb = feeRateSatPerVb)
        if (feeSats > MAX_ABSOLUTE_BTC_FEE_SATS) {
            return@withContext Result.failure(
                IllegalArgumentException("HTLC claim fee ($feeSats sats) exceeds safety ceiling ($MAX_ABSOLUTE_BTC_FEE_SATS sats).")
            )
        }
        if (htlcAmountSats - feeSats < DUST_THRESHOLD_SATS) {
            return@withContext Result.failure(
                IllegalArgumentException("HTLC amount ($htlcAmountSats sats) is too small to cover claim fee ($feeSats sats) above dust.")
            )
        }
        // P1-3: Fail closed on witness script parsing AND Esplora outpoint scriptPubKey/value cross-check
        // BEFORE decrypting vault or revealing preimage on the network.
        val verifiedHtlc = verifyBtcHtlcOutpointViaEsplora(
            htlcTxid = cleanTxid,
            htlcVout = htlcVout,
            htlcAmountSats = htlcAmountSats,
            witnessScriptHex = cleanScript
        ).getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val preimageBytes = NativeMintlayerCryptoEngine.hexToBytes(cleanPreimage)
        val hashMatches = try {
            MintlayerHtlcSwapEngine.preimageMatchesSecretHash(preimageBytes, verifiedHtlc.secretHashHex)
        } finally {
            preimageBytes.fill(0)
        }
        if (!hashMatches) {
            return@withContext Result.failure(
                IllegalArgumentException("Secret preimage hash does not match the Bitcoin HTLC witness script hash lock.")
            )
        }

        val signed = vaultManager.withDecryptedSecret(
            expectedAccountId = expectedAccountId.takeIf { it.isNotBlank() },
            unlockedCipher = unlockedCipher
        ) { mnemonic, passphrase ->
            BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
                mnemonic = mnemonic,
                passphrase = passphrase,
                htlcTxid = cleanTxid,
                htlcVout = htlcVout,
                htlcAmountSats = htlcAmountSats,
                witnessScriptHex = cleanScript,
                secretPreimageHex = cleanPreimage,
                signerChainType = HdChainType.EXTERNAL,
                signerKeyIndex = 0,
                destinationAddress = cleanDest,
                feeSats = feeSats
            )
        }.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val broadcastTxid = esplora.broadcastRawTx(signed.rawTxHex).getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val effectiveTxid = broadcastTxid.ifBlank { signed.txid }
        pendingSpentTracker.markSpent(
            chain = PendingSpentChain.BITCOIN,
            accountId = expectedAccountId,
            outpoints = listOf(PendingOutpoint(cleanTxid, htlcVout)),
            spendingTxId = effectiveTxid
        )
        if (persistenceStore != null) {
            persistenceStore.findBySecretHash(verifiedHtlc.secretHashHex)
                .filter { rec ->
                    rec.chainLeg == HtlcSwapChainLeg.BITCOIN &&
                        (rec.fundingTxId.isBlank() || (rec.fundingTxId.equals(cleanTxid, ignoreCase = true) && rec.fundingVout == htlcVout))
                }
                .forEach { rec ->
                    persistenceStore.markSettlementBroadcasted(
                        swapId = rec.swapId,
                        isClaim = true,
                        settlementTxId = effectiveTxid
                    )
                }
        }
        val optimistic = TransactionDetailRecord(
            txId = effectiveTxid,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = System.currentTimeMillis(),
            actionType = WalletTxActionType.BTC_HTLC_SWAP,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = cleanDest,
            dexMeta = DecodedDexTxMeta(
                orderId = "BTC HTLC CLAIM",
                actionSummary = "Claimed Bitcoin P2WSH HTLC (Secret Revealed)",
                giveAssetLabel = "${formatBtc(htlcAmountSats - feeSats)} BTC",
                askAssetLabel = "Settled to $cleanDest"
            ),
            memoOrNote = "Broadcast Bitcoin HTLC Claim to Mainnet mempool",
            assetSymbol = "BTC",
            btcNetSats = htlcAmountSats - feeSats,
            btcFeeSats = feeSats
        )
        Result.success(BroadcastBitcoinOutcome(effectiveTxid, signed.rawTxHex, optimistic))
    }

    suspend fun signAndBroadcastBtcHtlcRefund(
        vaultManager: WalletVaultManager,
        htlcTxid: String,
        htlcVout: Int,
        htlcAmountSats: Long,
        witnessScriptHex: String,
        refundCsvBlocks: Int,
        destinationAddress: String,
        feeRateSatPerVb: Int,
        expectedAccountId: String = "",
        persistenceStore: HtlcSwapPersistenceStore? = null,
        unlockedCipher: Cipher? = null
    ): Result<BroadcastBitcoinOutcome> = withContext(Dispatchers.IO) {
        val cleanTxid = htlcTxid.trim().removePrefix("0x").removePrefix("0X").lowercase()
        val cleanDest = destinationAddress.trim()
        val cleanScript = witnessScriptHex.trim().removePrefix("0x").removePrefix("0X")

        if (cleanTxid.length != 64 || !cleanTxid.all { it in '0'..'9' || it in 'a'..'f' }) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid 64-hex Bitcoin HTLC funding txid."))
        }
        if (htlcVout < 0) {
            return@withContext Result.failure(IllegalArgumentException("Bitcoin HTLC output index (vout) must be >= 0."))
        }
        if (refundCsvBlocks !in 1..65_535) {
            return@withContext Result.failure(IllegalArgumentException("CSV refund timelock must be between 1 and 65,535 BTC blocks."))
        }
        if (!BitcoinCryptoEngine.isValidMainnetAddress(cleanDest)) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid Bitcoin Mainnet destination address."))
        }
        if (htlcAmountSats !in DUST_THRESHOLD_SATS..MAX_BTC_SATS) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Bitcoin HTLC amount ($htlcAmountSats sats)."))
        }
        if (feeRateSatPerVb > MAX_FEE_RATE_SAT_PER_VB) {
            return@withContext Result.failure(IllegalArgumentException("Fee rate ($feeRateSatPerVb sat/vB) exceeds safety cap ($MAX_FEE_RATE_SAT_PER_VB sat/vB)."))
        }
        val feeSats = estimateHtlcSpendFeeSats(isRefund = true, feeRateSatPerVb = feeRateSatPerVb)
        if (feeSats > MAX_ABSOLUTE_BTC_FEE_SATS) {
            return@withContext Result.failure(
                IllegalArgumentException("HTLC refund fee ($feeSats sats) exceeds safety ceiling ($MAX_ABSOLUTE_BTC_FEE_SATS sats).")
            )
        }
        if (htlcAmountSats - feeSats < DUST_THRESHOLD_SATS) {
            return@withContext Result.failure(
                IllegalArgumentException("HTLC amount ($htlcAmountSats sats) is too small to cover refund fee ($feeSats sats) above dust.")
            )
        }
        // P1-3: Fail closed on witness script parsing AND Esplora outpoint scriptPubKey/value cross-check
        // BEFORE decrypting vault or signing/broadcasting refund.
        val verified = verifyBtcHtlcOutpointDetailedViaEsplora(
            htlcTxid = cleanTxid,
            htlcVout = htlcVout,
            htlcAmountSats = htlcAmountSats,
            witnessScriptHex = cleanScript
        ).getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val verifiedHtlc = verified.parsedHtlc
        if (refundCsvBlocks < verifiedHtlc.refundCsvBlocks) {
            return@withContext Result.failure(
                IllegalArgumentException(
                    "Refund nSequence ($refundCsvBlocks blocks) is smaller than the HTLC script CSV timelock (${verifiedHtlc.refundCsvBlocks} blocks)."
                )
            )
        }

        // F5.1: Enforce on-chain CSV block maturity check when Esplora status metadata is present
        // BEFORE decrypting vault or broadcasting (fail closed on unconfirmed / immature / missing tip).
        val statusObj = verified.fundingTxJson.optJSONObject("status")
        if (statusObj != null) {
            val confirmed = statusObj.optBoolean("confirmed", false)
            if (!confirmed) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Bitcoin HTLC funding transaction is still unconfirmed in mempool; CSV refund timelock (${verifiedHtlc.refundCsvBlocks} blocks) has not started."
                    )
                )
            }
            val blockHeight = statusObj.optLong("block_height", -1L)
            if (blockHeight > 0L) {
                val tipHeight = esplora.fetchChainTipHeight()
                if (tipHeight == null || tipHeight <= 0L) {
                    return@withContext Result.failure(
                        IOException(
                            "Unable to verify Bitcoin chain tip height for CSV refund maturity (${verifiedHtlc.refundCsvBlocks} blocks required)."
                        )
                    )
                }
                val confirmations = (tipHeight - blockHeight + 1L).coerceAtLeast(0L)
                val requiredCsv = refundCsvBlocks.toLong().coerceAtLeast(verifiedHtlc.refundCsvBlocks.toLong())
                if (confirmations < requiredCsv) {
                    val remaining = requiredCsv - confirmations
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Bitcoin HTLC CSV refund timelock not yet matured ($confirmations/$requiredCsv confirmations; $remaining block(s) remaining)."
                        )
                    )
                }
            }
        }

        val signed = vaultManager.withDecryptedSecret(
            expectedAccountId = expectedAccountId.takeIf { it.isNotBlank() },
            unlockedCipher = unlockedCipher
        ) { mnemonic, passphrase ->
            BitcoinCryptoEngine.buildAndSignBtcHtlcRefund(
                mnemonic = mnemonic,
                passphrase = passphrase,
                htlcTxid = cleanTxid,
                htlcVout = htlcVout,
                htlcAmountSats = htlcAmountSats,
                witnessScriptHex = cleanScript,
                refundCsvBlocks = refundCsvBlocks,
                signerChainType = HdChainType.EXTERNAL,
                signerKeyIndex = 0,
                destinationAddress = cleanDest,
                feeSats = feeSats
            )
        }.getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val broadcastTxid = esplora.broadcastRawTx(signed.rawTxHex).getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val effectiveTxid = broadcastTxid.ifBlank { signed.txid }
        pendingSpentTracker.markSpent(
            chain = PendingSpentChain.BITCOIN,
            accountId = expectedAccountId,
            outpoints = listOf(PendingOutpoint(cleanTxid, htlcVout)),
            spendingTxId = effectiveTxid
        )
        if (persistenceStore != null) {
            persistenceStore.findBySecretHash(verifiedHtlc.secretHashHex)
                .filter { rec ->
                    rec.chainLeg == HtlcSwapChainLeg.BITCOIN &&
                        (rec.fundingTxId.isBlank() || (rec.fundingTxId.equals(cleanTxid, ignoreCase = true) && rec.fundingVout == htlcVout))
                }
                .forEach { rec ->
                    persistenceStore.markSettlementBroadcasted(
                        swapId = rec.swapId,
                        isClaim = false,
                        settlementTxId = effectiveTxid
                    )
                }
        }
        val optimistic = TransactionDetailRecord(
            txId = effectiveTxid,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = System.currentTimeMillis(),
            actionType = WalletTxActionType.BTC_HTLC_SWAP,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = cleanDest,
            dexMeta = DecodedDexTxMeta(
                orderId = "BTC HTLC REFUND",
                actionSummary = "Refunded Expired Bitcoin HTLC ($refundCsvBlocks CSV blocks)",
                giveAssetLabel = "${formatBtc(htlcAmountSats - feeSats)} BTC",
                askAssetLabel = "Refunded to $cleanDest"
            ),
            memoOrNote = "Broadcast Bitcoin HTLC Refund to Mainnet mempool",
            assetSymbol = "BTC",
            btcNetSats = htlcAmountSats - feeSats,
            btcFeeSats = feeSats
        )
        Result.success(BroadcastBitcoinOutcome(effectiveTxid, signed.rawTxHex, optimistic))
    }

    private data class BtcBranchResult(
        val addresses: List<DerivedBtcAddressState>,
        val nextUnusedIndex: Int,
        val transientErrorCount: Int = 0
    )

    private suspend fun scanBtcBranch(
        sessionEsplora: BitcoinEsploraPort,
        encodedXpub: String,
        addressType: BitcoinAddressType,
        chainType: HdChainType
    ): BtcBranchResult = coroutineScope {
        val discovered = ArrayList<DerivedBtcAddressState>()
        var idx = 0
        var consecutiveUnused = 0
        var lastUsed = -1
        var transientErrors = 0
        var consecutiveErrors = 0

        while (consecutiveUnused < gapLimit && idx < maxIndicesPerBranch) {
            val batchCount = minOf(5, gapLimit - consecutiveUnused, maxIndicesPerBranch - idx).coerceAtLeast(1)
            val specs = (0 until batchCount).map { off ->
                val i = idx + off
                i to BitcoinCryptoEngine.deriveAddressFromAccountXpub(encodedXpub, addressType, chainType, i)
            }
            val stats = specs.map { (i, addr) ->
                async { Triple(i, addr, sessionEsplora.fetchAddressStats(addr)) }
            }.awaitAll()

            for ((i, addr, st) in stats) {
                if (st == null) {
                    // P1-17: Never treat transient Esplora/429 failure as an unused zero-balance address.
                    transientErrors++
                    consecutiveErrors++
                    continue
                }
                consecutiveErrors = 0
                val state = DerivedBtcAddressState(
                    address = addr,
                    addressType = addressType,
                    chainType = chainType,
                    index = i,
                    confirmedSats = st.confirmedBalanceSats,
                    unconfirmedDeltaSats = st.mempoolDeltaSats,
                    txCount = st.totalTxCount
                )
                discovered.add(state)
                if (state.isUsed) {
                    lastUsed = i
                    consecutiveUnused = 0
                } else {
                    consecutiveUnused++
                }
            }
            if (consecutiveErrors >= 3) break
            idx += batchCount
        }
        BtcBranchResult(
            addresses = discovered,
            nextUnusedIndex = (lastUsed + 1).coerceAtLeast(0),
            transientErrorCount = transientErrors
        )
    }

    internal fun parseEsploraTx(
        txObj: JSONObject,
        ownMap: Map<String, DerivedBtcAddressState>,
        chainTipHeight: Long
    ): TransactionDetailRecord? {
        val txid = txObj.optString("txid", "").trim()
        if (txid.isBlank()) return null

        val statusObj = txObj.optJSONObject("status")
        val confirmed = statusObj?.optBoolean("confirmed", false) ?: false
        val blockHeight = statusObj?.optLong("block_height", -1L)?.takeIf { it > 0L }
        val blockHash = statusObj?.optString("block_hash", "")?.takeIf { it.isNotBlank() }
        val blockTimeSec = statusObj?.optLong("block_time", 0L) ?: 0L
        val timestampMs = if (blockTimeSec > 0L) blockTimeSec * 1000L else System.currentTimeMillis()
        val confirmations = if (confirmed && blockHeight != null && chainTipHeight >= blockHeight) {
            (chainTipHeight - blockHeight + 1L)
        } else if (confirmed) 1L else 0L
        val feeSats = txObj.optLong("fee", 0L).coerceIn(0L, MAX_BTC_SATS)

        val decodedInputs = ArrayList<DecodedTxInputItem>()
        var ownInSats = 0L
        var firstExternalInputAddr = ""
        val vinArr = txObj.optJSONArray("vin") ?: JSONArray()
        for (i in 0 until vinArr.length()) {
            val vin = vinArr.optJSONObject(i) ?: continue
            val prevout = vin.optJSONObject("prevout")
            val addr = if (prevout == null || prevout.isNull("scriptpubkey_address")) {
                ""
            } else {
                prevout.optString("scriptpubkey_address", "").trim()
            }
            val rawSats = prevout?.optLong("value", 0L) ?: 0L
            val sats = if (rawSats in 0L..MAX_BTC_SATS) rawSats else 0L
            val ownState = ownMap[addr.lowercase(Locale.US)]
            if (ownState != null) {
                ownInSats = runCatching { Math.addExact(ownInSats, sats) }.getOrDefault(MAX_BTC_SATS)
            } else if (firstExternalInputAddr.isBlank() && addr.isNotBlank()) firstExternalInputAddr = addr

            val rawVinTxid = vin.optString("txid", "").trim()
            val sourceTxId = rawVinTxid.lowercase(Locale.US)
            val sourceVout = vin.optInt("vout", -1)
            val rawSeq = if (vin.has("sequence") && !vin.isNull("sequence")) {
                vin.optLong("sequence", 0xFFFFFFFFL)
            } else {
                0xFFFFFFFFL
            }
            val sequence = rawSeq and 0xFFFFFFFFL
            decodedInputs.add(
                DecodedTxInputItem(
                    index = i,
                    inputType = "BTC UTXO",
                    sourceOutpoint = "${rawVinTxid.take(10)}…:${sourceVout.coerceAtLeast(0)}",
                    address = addr,
                    isOwnDerivedAddress = ownState != null,
                    derivedPathLabel = ownState?.shortPath,
                    coinAtoms = BigInteger.valueOf(sats),
                    coinSymbol = "BTC",
                    coinDecimals = 8,
                    sourceTxId = sourceTxId,
                    sourceVout = sourceVout,
                    sequence = sequence
                )
            )
        }

        val decodedOutputs = ArrayList<DecodedTxOutputItem>()
        var ownOutSats = 0L
        var firstExternalOutputAddr = ""
        val voutArr = txObj.optJSONArray("vout") ?: JSONArray()
        for (i in 0 until voutArr.length()) {
            val vout = voutArr.optJSONObject(i) ?: continue
            val addr = if (vout.isNull("scriptpubkey_address")) {
                ""
            } else {
                vout.optString("scriptpubkey_address", "").trim()
            }
            val spkType = vout.optString("scriptpubkey_type", "p2wpkh")
            val rawSats = vout.optLong("value", 0L)
            val sats = if (rawSats in 0L..MAX_BTC_SATS) rawSats else 0L
            val ownState = ownMap[addr.lowercase(Locale.US)]
            if (ownState != null) {
                ownOutSats = runCatching { Math.addExact(ownOutSats, sats) }.getOrDefault(MAX_BTC_SATS)
            } else if (firstExternalOutputAddr.isBlank() && addr.isNotBlank()) firstExternalOutputAddr = addr

            decodedOutputs.add(
                DecodedTxOutputItem(
                    index = i,
                    outputType = spkType.uppercase(Locale.US),
                    address = addr,
                    isOwnDerivedAddress = ownState != null,
                    derivedPathLabel = ownState?.shortPath,
                    coinAtoms = BigInteger.valueOf(sats),
                    coinSymbol = "BTC",
                    coinDecimals = 8
                )
            )
        }

        val netSats = ownOutSats - ownInSats
        val isBtcSelfTransfer = ownInSats > 0L && ownOutSats > 0L &&
            decodedOutputs.isNotEmpty() &&
            decodedOutputs.all {
                it.isOwnDerivedAddress || (it.address.isBlank() && it.coinAtoms == BigInteger.ZERO)
            }
        val actionType = when {
            isBtcSelfTransfer -> WalletTxActionType.SELF_TRANSFER
            netSats >= 0L -> WalletTxActionType.BTC_RECEIVED
            else -> WalletTxActionType.BTC_SENT
        }
        val userFeeSats = if (ownInSats > 0L) feeSats else 0L
        val counterparty = when {
            isBtcSelfTransfer -> decodedOutputs.firstOrNull { it.isOwnDerivedAddress }?.address
                ?: decodedOutputs.firstOrNull()?.address.orEmpty()
            netSats < 0L -> firstExternalOutputAddr.ifBlank { firstExternalInputAddr }
            else -> firstExternalInputAddr.ifBlank { firstExternalOutputAddr }
        }

        val weight = txObj.optLong("weight", 0L).coerceAtLeast(0L)
        val vsizeBytes = if (weight > 0L) (weight + 3L) / 4L else 0L
        val feeRateSatPerVb = if (vsizeBytes > 0L && feeSats > 0L) {
            feeSats.toDouble() / vsizeBytes.toDouble()
        } else {
            0.0
        }
        val isRbfSignaled = decodedInputs.isNotEmpty() && decodedInputs.any { it.sequence < 0xFFFFFFFEL }
        val allInputsOwn = decodedInputs.isNotEmpty() && decodedInputs.all {
            it.isOwnDerivedAddress &&
                HEX_64_REGEX.matches(it.sourceTxId) &&
                it.sourceVout >= 0 &&
                it.coinAtoms > BigInteger.ZERO
        }
        val hasUnaddressableOrSubDustOutput = decodedOutputs.isEmpty() || decodedOutputs.any {
            it.address.isBlank() || it.coinAtoms < BigInteger.valueOf(DUST_THRESHOLD_SATS)
        }
        val canRbfBump = !confirmed &&
            isRbfSignaled &&
            allInputsOwn &&
            vsizeBytes > 0L &&
            !hasUnaddressableOrSubDustOutput

        return TransactionDetailRecord(
            txId = txid,
            status = if (confirmed) WalletTxConfirmationStatus.CONFIRMED else WalletTxConfirmationStatus.MEMPOOL,
            confirmations = confirmations,
            blockHeight = blockHeight,
            blockId = blockHash,
            timestampMs = timestampMs,
            actionType = actionType,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            counterpartyPrimary = counterparty,
            inputs = decodedInputs,
            outputs = decodedOutputs,
            assetSymbol = "BTC",
            btcNetSats = netSats,
            btcFeeSats = userFeeSats,
            btcRbfMeta = BtcRbfMetadata(
                isRbfSignaled = isRbfSignaled,
                vsizeBytes = vsizeBytes,
                feeRateSatPerVb = feeRateSatPerVb,
                allInputsOwn = allInputsOwn,
                canRbfBump = canRbfBump
            )
        )
    }

    companion object {
        const val DUST_THRESHOLD_SATS = 546L
        const val MAX_BTC_SATS = 2_100_000_000_000_000L
        const val MAX_FEE_RATE_SAT_PER_VB = 10_000
        const val MAX_ABSOLUTE_BTC_FEE_SATS = 1_000_000L // 0.01 BTC default absolute fee safety cap
        const val MAX_FEE_TO_AMOUNT_RATIO = 0.25         // 25% fee-to-send hard safety ceiling without explicit override
        const val WARN_FEE_TO_AMOUNT_RATIO = 0.10        // 10% fee-to-send warning threshold
        const val DEFAULT_MAX_INDICES_PER_BRANCH = 1_000 // Safe gap-limit discovery ceiling (lifted from 100)

        // Canonical P2-12 Bitcoin P2WSH HTLC spend vByte/min-fee constants shared across engine & UI previews.
        const val HTLC_CLAIM_ESTIMATED_VBYTES = 180
        const val HTLC_REFUND_ESTIMATED_VBYTES = 170
        const val HTLC_MIN_FEE_SATS = 250L

        private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")

        fun estimateHtlcSpendFeeSats(isRefund: Boolean, feeRateSatPerVb: Double): Long {
            val safeRate = if (feeRateSatPerVb.isFinite()) {
                feeRateSatPerVb.coerceIn(1.0, MAX_FEE_RATE_SAT_PER_VB.toDouble())
            } else {
                1.0
            }
            val vbytes = if (isRefund) HTLC_REFUND_ESTIMATED_VBYTES else HTLC_CLAIM_ESTIMATED_VBYTES
            return kotlin.math.ceil(vbytes.toDouble() * safeRate).toLong().coerceAtLeast(HTLC_MIN_FEE_SATS)
        }

        fun estimateHtlcSpendFeeSats(isRefund: Boolean, feeRateSatPerVb: Int): Long =
            estimateHtlcSpendFeeSats(isRefund = isRefund, feeRateSatPerVb = feeRateSatPerVb.toDouble())

        fun formatBtc(sats: Long): String =
            BigDecimal.valueOf(sats)
                .movePointLeft(8)
                .setScale(8)
                .toPlainString()
                .trimEnd('0')
                .let { if (it.endsWith(".")) "${it}00" else it }
    }
}
