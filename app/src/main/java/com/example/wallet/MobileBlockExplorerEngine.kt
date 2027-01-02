package com.example.wallet

import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.remote.MintlayerApiV2Client
import java.math.BigDecimal
import java.math.BigInteger
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class ExplorerQueryKind(val label: String, val shortBadge: String) {
    BLOCK_HEIGHT("Block Height", "BLOCK #"),
    HEX_HASH("Tx ID / Block Hash", "HASH"),
    ADDRESS("Mintlayer Address (mtc1)", "ADDRESS"),
    STAKING_POOL("Staking Pool (mpool1)", "POOL"),
    DELEGATION("Delegation (mdelg1)", "DELEGATION"),
    TOKEN("MLS-01 Token (mmltk1)", "TOKEN"),
    DEX_ORDER("Native DEX Order (mordr1)", "DEX ORDER"),
    INVALID("Unknown / Invalid Format", "INVALID")
}

data class ExplorerQueryClassification(
    val normalizedQuery: String,
    val kind: ExplorerQueryKind,
    val isValid: Boolean,
    val validationHint: String
)

data class ExplorerChainPulse(
    val tipHeight: Long = 0L,
    val tipBlockId: String = "",
    val latestBlockTimestampMs: Long = 0L,
    val circulatingSupplyMl: Double = 0.0,
    val stakedSupplyMl: Double = 0.0,
    val burnedSupplyMl: Double = 0.0,
    val premintedSupplyMl: Double = 0.0,
    val mempoolPendingCount: Int = 0,
    val syncedAtMs: Long = 0L
) {
    val stakedPercentOfCirculating: Double
        get() = if (circulatingSupplyMl > 0.0) {
            ((stakedSupplyMl / circulatingSupplyMl) * 100.0).coerceIn(0.0, 100.0)
        } else 0.0
}

data class ExplorerBlockSummary(
    val height: Long,
    val blockId: String,
    val previousBlockId: String,
    val merkleRoot: String,
    val timestampMs: Long,
    val minerPoolId: String,
    val rewardDestination: String,
    val txCount: Int,
    val totalFeeAtoms: BigInteger,
    val transactionIds: List<String> = emptyList(),
    val transactions: List<TransactionDetailRecord> = emptyList()
) {
    val totalFeeMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalFeeAtoms)
}

sealed class ExplorerEntityResult {
    data class Block(val block: ExplorerBlockSummary) : ExplorerEntityResult()
    data class Transaction(val tx: TransactionDetailRecord) : ExplorerEntityResult()
    data class Address(
        val address: String,
        val spendableMl: Double,
        val lockedMl: Double,
        val txCount: Int,
        val recentTxIds: List<String>,
        val utxoSummaryLines: List<String>,
        val isTxHistoryTruncated: Boolean = false
    ) : ExplorerEntityResult()

    data class Pool(
        val poolId: String,
        val pledgeMl: Double,
        val stakerBalanceMl: Double,
        val marginRatioPercent: Double,
        val costPerBlockMl: Double,
        val decommissionDestination: String,
        val vrfPublicKey: String,
        val isDecommissioned: Boolean,
        val creationBlockHeight: Long?,
        val delegationsBalanceMl: Double = 0.0,
        val totalPoolBalanceMl: Double = stakerBalanceMl + delegationsBalanceMl
    ) : ExplorerEntityResult()

    data class Delegation(
        val delegationId: String,
        val poolId: String,
        val spendDestination: String,
        val balanceMl: Double,
        val nextNonce: Long,
        val creationBlockHeight: Long?
    ) : ExplorerEntityResult()

    data class Token(
        val tokenId: String,
        val symbol: String,
        val decimals: Int,
        val circulatingSupply: String,
        val totalSupplyType: String,
        val authorityAddress: String,
        val isFrozen: Boolean,
        val metadataUri: String
    ) : ExplorerEntityResult()

    data class DexOrder(
        val orderId: String,
        val giveCurrencyLabel: String,
        val askCurrencyLabel: String,
        val initiallyGiven: String,
        val remainingGive: String,
        val initiallyAsked: String,
        val remainingAsk: String,
        val concludeDestination: String,
        val nextNonce: Long,
        val fillPercent: Double,
        val isFrozen: Boolean = false,
        val isConcluded: Boolean = false,
        val isFilledUnconcluded: Boolean = false,
        val askDecimals: Int? = null,
        val giveDecimals: Int? = null,
        val nonceDisplay: String = nextNonce.toString()
    ) : ExplorerEntityResult()
}

/**
 * Phase 5 Built-In Mobile Block Explorer Engine backed exclusively by Mintlayer Mainnet API v2
 * (`https://api-server.mintlayer.org/api/v2`). Reuses [TransactionDetailRecord] directly so
 * any arbitrary `tx_id` lookup opens the shared Phase 2 `TransactionDetailBottomSheet`.
 */
class MobileBlockExplorerEngine(
    private val apiClient: MintlayerApiV2Client,
    private val historyEngine: WalletTransactionHistoryEngine = WalletTransactionHistoryEngine(apiClient)
) {

    suspend fun fetchChainPulseAndRecentBlocks(
        recentBlockCount: Int = 8,
        mempoolCountHint: Int = 0
    ): Pair<ExplorerChainPulse, List<ExplorerBlockSummary>> = withContext(Dispatchers.IO) {
        val (tipJson, statsJson) = coroutineScope {
            val t = async { apiClient.fetchChainTipJson() }
            val s = async { apiClient.fetchCoinStatisticsJson() }
            t.await() to s.await()
        }

        val tipHeight = tipJson?.optLong("block_height", 0L) ?: 0L
        val tipBlockId = tipJson?.optString("block_id", "").orEmpty().trim()

        val circulating = parseDecimalObj(statsJson?.optJSONObject("circulating_supply"))
        val staked = parseDecimalObj(statsJson?.optJSONObject("staked"))
        val burned = parseDecimalObj(statsJson?.optJSONObject("burned"))
        val preminted = parseDecimalObj(statsJson?.optJSONObject("preminted"))

        val blocks = ArrayList<ExplorerBlockSummary>()
        if (tipHeight > 0L && tipBlockId.length == 64) {
            // Walk back via previous_block_id (single sequential chain or parallel height lookups)
            val count = recentBlockCount.coerceIn(1, 15)
            val heights = (0 until count).map { (tipHeight - it).coerceAtLeast(0L) }
            val fetched = coroutineScope {
                heights.mapIndexed { idx, h ->
                    async {
                        val bId = if (idx == 0) tipBlockId else apiClient.fetchBlockIdAtHeight(h)
                        if (bId != null) {
                            val bJson = apiClient.fetchBlockDetailJson(bId)
                            if (bJson != null) parseBlockJson(bId, bJson, tipHeight) else null
                        } else null
                    }
                }.awaitAll()
            }
            blocks.addAll(fetched.filterNotNull().sortedByDescending { it.height })
        }

        val latestTs = blocks.firstOrNull()?.timestampMs ?: System.currentTimeMillis()
        val pulse = ExplorerChainPulse(
            tipHeight = tipHeight,
            tipBlockId = tipBlockId,
            latestBlockTimestampMs = latestTs,
            circulatingSupplyMl = circulating,
            stakedSupplyMl = staked,
            burnedSupplyMl = burned,
            premintedSupplyMl = preminted,
            mempoolPendingCount = mempoolCountHint,
            syncedAtMs = System.currentTimeMillis()
        )
        pulse to blocks
    }

    suspend fun lookupUniversalEntity(
        rawQuery: String,
        ownWalletSnapshot: NonCustodialWalletSnapshot? = null
    ): Result<ExplorerEntityResult> = withContext(Dispatchers.IO) {
        val classification = classifyQuery(rawQuery)
        if (!classification.isValid) {
            return@withContext Result.failure(IllegalArgumentException(classification.validationHint))
        }
        val q = classification.normalizedQuery
        val tipHeight = apiClient.fetchChainTipHeight() ?: ownWalletSnapshot?.chainTipHeight ?: 0L

        when (classification.kind) {
            ExplorerQueryKind.BLOCK_HEIGHT -> {
                val height = q.toLongOrNull()
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid block height."))
                val (idStatus, blockId) = apiClient.fetchBlockIdAtHeightWithStatus(height)
                if (blockId == null) {
                    return@withContext Result.failure(
                        IllegalStateException(formatApiFailure(idStatus, "Block #$height not found on Mainnet."))
                    )
                }
                val (blockStatus, blockJson) = apiClient.fetchBlockDetailWithStatus(blockId)
                if (blockJson == null) {
                    return@withContext Result.failure(
                        IllegalStateException(formatApiFailure(blockStatus, "Unable to load block #$height details."))
                    )
                }
                Result.success(ExplorerEntityResult.Block(parseBlockJson(blockId, blockJson, tipHeight)))
            }

            ExplorerQueryKind.HEX_HASH -> {
                // Try Transaction lookup first, then Block lookup; surface HTTP 503/429 cleanly instead of "not found"
                val (txStatus, txJson) = apiClient.fetchTransactionDetailWithStatus(q)
                if (txJson != null) {
                    val rec = parseStandaloneTransactionJson(
                        txId = q,
                        json = txJson,
                        ownSnapshot = ownWalletSnapshot,
                        chainTipHeight = tipHeight
                    )
                    return@withContext Result.success(ExplorerEntityResult.Transaction(rec))
                }
                if (isTransientApiStatus(txStatus)) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            formatApiFailure(txStatus, "No Mainnet transaction or block found for ${q.take(16)}….")
                        )
                    )
                }
                val (blockStatus, blockJson) = apiClient.fetchBlockDetailWithStatus(q)
                if (blockJson != null) {
                    return@withContext Result.success(ExplorerEntityResult.Block(parseBlockJson(q, blockJson, tipHeight)))
                }
                Result.failure(
                    IllegalStateException(
                        formatApiFailure(blockStatus, "No Mainnet transaction or block found for ${q.take(16)}….")
                    )
                )
            }

            ExplorerQueryKind.ADDRESS -> {
                val (httpStatus, addrJson) = apiClient.fetchAddressDetailWithStatus(q)
                if (addrJson == null) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            formatApiFailure(httpStatus, "Address not found or has zero on-chain history.")
                        )
                    )
                }
                val spendable = parseDecimalObj(addrJson.optJSONObject("coin_balance"))
                val locked = parseDecimalObj(addrJson.optJSONObject("locked_coin_balance"))
                val isTruncated = addrJson.optBoolean("truncated", false)
                val txArr = addrJson.optJSONArray("transaction_history") ?: JSONArray()
                val txIds = (0 until txArr.length()).mapNotNull { i -> txArr.optString(i, "").trim().takeIf { it.isNotBlank() } }
                val utxos = apiClient.fetchSpendableUtxosForSigning(q)
                val utxoLines = utxos.take(15).map { u ->
                    val amt = if (u.isTokenV1) "${u.rawTokenDecimal?.toPlainString() ?: u.rawTokenAtoms} ${u.tokenId.take(12)}…"
                    else "${String.format(Locale.US, "%,.4f", MintlayerNetwork.atomsBigIntegerToDecimalMl(u.coinAtoms))} ML"
                    "${u.outpoint.sourceId.take(12)}…:${u.outpoint.index} • $amt"
                }
                Result.success(
                    ExplorerEntityResult.Address(
                        address = q,
                        spendableMl = spendable,
                        lockedMl = locked,
                        txCount = txIds.size,
                        recentTxIds = txIds.take(20),
                        utxoSummaryLines = utxoLines,
                        isTxHistoryTruncated = isTruncated
                    )
                )
            }

            ExplorerQueryKind.STAKING_POOL -> {
                val (poolStatus, obj) = apiClient.fetchPoolDetailWithStatus(q)
                if (obj == null) {
                    return@withContext Result.failure(
                        IllegalStateException(formatApiFailure(poolStatus, "Staking pool $q not found on Mainnet."))
                    )
                }
                val hasStakerBalanceField = obj.has("staker_balance") && !obj.isNull("staker_balance")
                val hasPledgeField = obj.has("pledge") && !obj.isNull("pledge")
                val hasDelegationsField = obj.has("delegations_balance") && !obj.isNull("delegations_balance")
                val hasBalanceField = obj.has("balance") && !obj.isNull("balance")
                val stakerBal = when {
                    hasStakerBalanceField -> parseDecimalObj(obj.optJSONObject("staker_balance"))
                    hasPledgeField -> parseDecimalObj(obj.optJSONObject("pledge"))
                    else -> 0.0
                }
                val pledge = if (hasPledgeField) {
                    parseDecimalObj(obj.optJSONObject("pledge"))
                } else {
                    stakerBal
                }
                val delegationsBal = if (hasDelegationsField) {
                    parseDecimalObj(obj.optJSONObject("delegations_balance"))
                } else {
                    0.0
                }
                val totalPoolBal = if (hasBalanceField) {
                    parseDecimalObj(obj.optJSONObject("balance"))
                } else {
                    stakerBal + delegationsBal
                }
                val cost = parseDecimalObj(obj.optJSONObject("cost_per_block"))
                val rawMarginStr = obj.optString("margin_ratio_per_thousand", "").trim()
                val marginPct = if (rawMarginStr.endsWith("%")) {
                    rawMarginStr.removeSuffix("%").trim().toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
                } else {
                    val rawMargin = rawMarginStr.toDoubleOrNull()
                        ?: obj.optDouble("margin_ratio_per_thousand", 0.0).takeIf { !it.isNaN() }
                        ?: 0.0
                    val scaled = if (rawMargin <= 1.0 && rawMarginStr.contains('.')) {
                        rawMargin * 100.0
                    } else {
                        rawMargin / 10.0
                    }
                    scaled.coerceIn(0.0, 100.0)
                }
                Result.success(
                    ExplorerEntityResult.Pool(
                        poolId = q,
                        pledgeMl = pledge,
                        stakerBalanceMl = stakerBal,
                        marginRatioPercent = marginPct,
                        costPerBlockMl = cost,
                        decommissionDestination = obj.optString("decommission_destination", ""),
                        vrfPublicKey = obj.optString("vrf_public_key", ""),
                        isDecommissioned = obj.optBoolean("decommissioned", false),
                        creationBlockHeight = obj.optLong("creation_block_height", -1L).takeIf { it >= 0L },
                        delegationsBalanceMl = delegationsBal,
                        totalPoolBalanceMl = totalPoolBal
                    )
                )
            }

            ExplorerQueryKind.DELEGATION -> {
                val (dlgStatus, obj) = apiClient.fetchDelegationDetailWithStatus(q)
                if (obj == null) {
                    return@withContext Result.failure(
                        IllegalStateException(formatApiFailure(dlgStatus, "Delegation $q not found on Mainnet."))
                    )
                }
                val bal = parseDecimalObj(obj.optJSONObject("balance"))
                val nonce = obj.optString("next_nonce", "").toLongOrNull() ?: obj.optLong("next_nonce", 0L)
                Result.success(
                    ExplorerEntityResult.Delegation(
                        delegationId = q,
                        poolId = obj.optString("pool_id", ""),
                        spendDestination = obj.optString("spend_destination", ""),
                        balanceMl = bal,
                        nextNonce = nonce,
                        creationBlockHeight = obj.optLong("creation_block_height", -1L).takeIf { it >= 0L }
                    )
                )
            }

            ExplorerQueryKind.TOKEN -> {
                val (tokStatus, obj) = apiClient.fetchTokenDetailWithStatus(q)
                if (obj == null) {
                    return@withContext Result.failure(
                        IllegalStateException(formatApiFailure(tokStatus, "Token $q not found on Mainnet."))
                    )
                }
                val symbol = extractTextOrDecodedHex(obj, "token_ticker")
                    .ifBlank { extractTextOrDecodedHex(obj, "symbol") }
                    .ifBlank { "MLS-01" }
                val decimals = obj.optInt("number_of_decimals", 11)
                val circ = obj.optJSONObject("circulating_supply")?.optString("decimal", "0").orEmpty()
                    .ifBlank { obj.optString("circulating_supply", "0") }
                val supplyType = obj.optJSONObject("total_supply")?.optString("type", "Unknown").orEmpty()
                    .ifBlank { obj.optString("total_supply", "Unknown") }
                val metaUri = extractTextOrDecodedHex(obj, "metadata_uri")
                Result.success(
                    ExplorerEntityResult.Token(
                        tokenId = q,
                        symbol = symbol,
                        decimals = decimals,
                        circulatingSupply = circ,
                        totalSupplyType = supplyType,
                        authorityAddress = obj.optString("authority", ""),
                        isFrozen = obj.optBoolean("frozen", false),
                        metadataUri = metaUri
                    )
                )
            }

            ExplorerQueryKind.DEX_ORDER -> {
                val (ordStatus, obj) = apiClient.fetchOrderDetailWithStatus(q)
                if (obj == null) {
                    return@withContext Result.failure(
                        IllegalStateException(formatApiFailure(ordStatus, "DEX order $q not found on Mainnet."))
                    )
                }
                val giveCurr = obj.optJSONObject("give_currency")
                val askCurr = obj.optJSONObject("ask_currency")
                val giveLabel = if (giveCurr?.optString("type", "").equals("Coin", ignoreCase = true)) "ML"
                else giveCurr?.optString("token_id", "MLS-01").orEmpty().ifBlank { "MLS-01" }
                val askLabel = if (askCurr?.optString("type", "").equals("Coin", ignoreCase = true)) "ML"
                else askCurr?.optString("token_id", "MLS-01").orEmpty().ifBlank { "MLS-01" }
                val initGiveObj = obj.optJSONObject("initially_given")?.let { it.optJSONObject("amount") ?: it }
                val remGiveObj = obj.optJSONObject("give_balance")?.let { it.optJSONObject("amount") ?: it }
                val initAskObj = obj.optJSONObject("initially_asked")?.let { it.optJSONObject("amount") ?: it }
                val remAskObj = obj.optJSONObject("ask_balance")?.let { it.optJSONObject("amount") ?: it }
                val initGive = initGiveObj?.optString("decimal", "0").orEmpty().ifBlank { "0" }
                val remGive = remGiveObj?.optString("decimal", "0").orEmpty().ifBlank { "0" }
                val initAsk = initAskObj?.optString("decimal", "0").orEmpty().ifBlank { "0" }
                val remAsk = remAskObj?.optString("decimal", "0").orEmpty().ifBlank { "0" }
                val initGiveAtoms = initGiveObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                val remGiveAtoms = remGiveObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                val initAskAtoms = initAskObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                val remAskAtoms = remAskObj?.optString("atoms", "")?.trim()?.toBigIntegerOrNull()
                val initGVal = initGive.toDoubleOrNull() ?: 0.0
                val remGVal = remGive.toDoubleOrNull() ?: 0.0
                val initAVal = initAsk.toDoubleOrNull() ?: 0.0
                val remAVal = remAsk.toDoubleOrNull() ?: 0.0
                val isAskExhausted = (remAskAtoms != null && initAskAtoms != null && initAskAtoms > java.math.BigInteger.ZERO && remAskAtoms <= java.math.BigInteger.ZERO) ||
                    (remAskAtoms == null && initAVal > 0.0 && remAVal <= 0.0)
                val isGiveExhausted = (remGiveAtoms != null && initGiveAtoms != null && initGiveAtoms > java.math.BigInteger.ZERO && remGiveAtoms <= java.math.BigInteger.ZERO) ||
                    (remGiveAtoms == null && initGVal > 0.0 && remGVal <= 0.0)
                val fillPct = when {
                    isAskExhausted -> 100.0
                    initGiveAtoms != null && initGiveAtoms > java.math.BigInteger.ZERO &&
                        remGiveAtoms != null && remGiveAtoms in java.math.BigInteger.ZERO..initGiveAtoms -> {
                        ((initGiveAtoms - remGiveAtoms).toDouble() / initGiveAtoms.toDouble() * 100.0)
                            .coerceIn(0.0, 100.0)
                    }
                    initGVal > 0.0 -> (((initGVal - remGVal) / initGVal) * 100.0).coerceIn(0.0, 100.0)
                    else -> 0.0
                }
                val nonceDisplay = MintlayerApiV2Client.parseOrderNonceDisplayString(obj, 0L)
                val nonce = nonceDisplay.toLongOrNull() ?: 0L
                val isFrozen = MintlayerApiV2Client.isOrderFrozen(obj)
                val isConcluded = MintlayerApiV2Client.isOrderConcluded(obj)
                val isFilledUnconcluded = !isConcluded && !isFrozen && (isAskExhausted || isGiveExhausted)
                val askDecimals = MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(obj, "ask_decimals")
                val giveDecimals = MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(obj, "give_decimals")

                Result.success(
                    ExplorerEntityResult.DexOrder(
                        orderId = q,
                        giveCurrencyLabel = giveLabel,
                        askCurrencyLabel = askLabel,
                        initiallyGiven = initGive,
                        remainingGive = remGive,
                        initiallyAsked = initAsk,
                        remainingAsk = remAsk,
                        concludeDestination = obj.optString("conclude_destination", ""),
                        nextNonce = nonce,
                        fillPercent = fillPct,
                        isFrozen = isFrozen,
                        isConcluded = isConcluded,
                        isFilledUnconcluded = isFilledUnconcluded,
                        askDecimals = askDecimals,
                        giveDecimals = giveDecimals,
                        nonceDisplay = nonceDisplay
                    )
                )
            }

            ExplorerQueryKind.INVALID -> Result.failure(IllegalArgumentException(classification.validationHint))
        }
    }

    internal fun parseBlockJson(blockId: String, json: JSONObject, tipHeight: Long = 0L): ExplorerBlockSummary {
        val height = json.optLong("height", 0L)
        val header = json.optJSONObject("header")
        val prevId = header?.optString("previous_block_id", "").orEmpty()
        val merkle = header?.optString("merkle_root", "").orEmpty()
        val tsSec = header?.optJSONObject("timestamp")?.optLong("timestamp", 0L)
            ?: header?.optLong("timestamp", 0L)
            ?: 0L
        val tsMs = if (tsSec > 0L) tsSec * 1000L else System.currentTimeMillis()

        val body = json.optJSONObject("body")
        val rewardArr = body?.optJSONArray("reward") ?: JSONArray()
        var minerPoolId = ""
        var rewardDest = ""
        for (i in 0 until rewardArr.length()) {
            val r = rewardArr.optJSONObject(i) ?: continue
            if (minerPoolId.isBlank()) minerPoolId = r.optString("pool_id", "").trim()
            if (rewardDest.isBlank()) rewardDest = r.optString("destination", "").trim()
        }

        val txArr = body?.optJSONArray("transactions") ?: JSONArray()
        var totalFeeAtoms = BigInteger.ZERO
        val txIds = ArrayList<String>(txArr.length())
        val parsedTxs = ArrayList<TransactionDetailRecord>(txArr.length())

        for (i in 0 until txArr.length()) {
            val txObj = txArr.optJSONObject(i) ?: continue
            val tid = txObj.optString("id", "").ifBlank { txObj.optString("tx_id", "") }.trim()
            if (tid.isNotBlank()) txIds.add(tid)
            val feeAtoms = parseAtomsObj(txObj.optJSONObject("fee"), txObj.opt("fee"))
            totalFeeAtoms += feeAtoms
            if (tid.isNotBlank()) {
                val enriched = JSONObject(txObj.toString()).apply {
                    if (!has("block_height")) put("block_height", height)
                    if (!has("block_id")) put("block_id", blockId)
                    if (!has("timestamp")) put("timestamp", tsSec)
                }
                parsedTxs.add(
                    parseStandaloneTransactionJson(
                        tid,
                        enriched,
                        ownSnapshot = null,
                        chainTipHeight = tipHeight.coerceAtLeast(height)
                    )
                )
            }
        }

        return ExplorerBlockSummary(
            height = height,
            blockId = blockId,
            previousBlockId = prevId,
            merkleRoot = merkle,
            timestampMs = tsMs,
            minerPoolId = minerPoolId,
            rewardDestination = rewardDest,
            txCount = txArr.length(),
            totalFeeAtoms = totalFeeAtoms,
            transactionIds = txIds,
            transactions = parsedTxs
        )
    }

    internal fun parseStandaloneTransactionJson(
        txId: String,
        json: JSONObject,
        ownSnapshot: NonCustodialWalletSnapshot?,
        chainTipHeight: Long
    ): TransactionDetailRecord {
        return WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = txId,
            json = json,
            ownAddressToPathMap = ownSnapshot?.ownAddressToPathMap ?: emptyMap(),
            chainTipHeight = chainTipHeight,
            tokenHoldingsById = ownSnapshot?.tokenHoldings?.associateBy { it.tokenId.lowercase(Locale.US) } ?: emptyMap()
        )
    }

    private fun isTransientApiStatus(httpStatus: Int): Boolean =
        httpStatus == 503 || httpStatus == 429 || httpStatus in 500..599 || httpStatus == 0

    private fun formatApiFailure(httpStatus: Int, notFoundMessage: String): String = when (httpStatus) {
        503 -> "Mintlayer API v2 is currently catching up / rescanning (HTTP 503). Retry shortly."
        429 -> "Mintlayer API v2 rate limit reached (HTTP 429). Retry in a few seconds."
        in 500..599, 0 -> "Mintlayer API v2 temporarily unreachable (HTTP $httpStatus). Retry shortly."
        else -> notFoundMessage
    }

    private fun extractTextOrDecodedHex(parent: JSONObject, key: String): String {
        val nested = parent.optJSONObject(key)
        if (nested != null) {
            val direct = nested.optString("string", "").trim()
            if (direct.isNotEmpty() && !direct.equals("null", ignoreCase = true)) return direct
            val hexVal = nested.optString("hex", "").trim()
            if (hexVal.isNotEmpty()) {
                decodeHexUtf8OrNull(hexVal)?.let { return it }
            }
        }
        val raw = parent.opt(key)
        if (raw is String) {
            val clean = raw.trim()
            if (clean.isNotEmpty() && !clean.equals("null", ignoreCase = true)) {
                return clean
            }
        }
        return ""
    }

    private fun decodeHexUtf8OrNull(rawHex: String): String? {
        val clean = rawHex.trim().removePrefix("0x").removePrefix("0X")
        if (clean.isEmpty() || clean.length % 2 != 0 || !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return null
        }
        return runCatching {
            val bytes = ByteArray(clean.length / 2)
            for (i in bytes.indices) {
                val hi = Character.digit(clean[i * 2], 16)
                val lo = Character.digit(clean[i * 2 + 1], 16)
                bytes[i] = ((hi shl 4) or lo).toByte()
            }
            val decoded = String(bytes, Charsets.UTF_8).trim()
            decoded.takeIf { it.isNotEmpty() && it.none { ch -> ch == '\uFFFD' || (ch.code < 0x20 && ch != '\t') } }
        }.getOrNull()
    }

    private fun parseDecimalObj(obj: JSONObject?): Double {
        if (obj == null) return 0.0
        obj.optString("decimal", "").trim().toDoubleOrNull()?.let { return it }
        val atoms = obj.optString("atoms", "").trim().toBigIntegerOrNull() ?: return 0.0
        return MintlayerNetwork.atomsBigIntegerToDecimalMl(atoms)
    }

    private fun parseAtomsObj(obj: JSONObject?, raw: Any?): BigInteger {
        if (obj != null) {
            obj.optString("atoms", "").trim().toBigIntegerOrNull()?.let { return it }
            obj.optString("decimal", "").trim().toBigDecimalOrNull()?.let {
                return it.multiply(BigDecimal("100000000000")).toBigInteger()
            }
        }
        val str = raw?.toString()?.trim().orEmpty()
        str.toBigIntegerOrNull()?.let { return it }
        return BigInteger.ZERO
    }

    companion object {
        /**
         * Instant client-side classifier & format validator for the Universal Explorer Search Bar.
         */
        fun classifyQuery(raw: String): ExplorerQueryClassification {
            val clean = raw.trim()
                .removePrefix("mintlayer:")
                .removePrefix("MINTLAYER:")
                .removePrefix("#")
                .trim()
            if (clean.isEmpty()) {
                return ExplorerQueryClassification(
                    normalizedQuery = "",
                    kind = ExplorerQueryKind.INVALID,
                    isValid = false,
                    validationHint = "Enter block height, tx_id, mtc1, mpool1, mdelg1, mmltk1, or mordr1"
                )
            }
            // Numeric block height
            if (clean.all { it.isDigit() } && clean.length <= 10) {
                return ExplorerQueryClassification(
                    normalizedQuery = clean,
                    kind = ExplorerQueryKind.BLOCK_HEIGHT,
                    isValid = true,
                    validationHint = "Valid Mainnet Block Height #$clean"
                )
            }
            // 64-char hex hash (tx_id or block_id)
            val hexNoPrefix = clean.removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
            if (hexNoPrefix.length == 64 && hexNoPrefix.all { it in '0'..'9' || it in 'a'..'f' }) {
                return ExplorerQueryClassification(
                    normalizedQuery = hexNoPrefix,
                    kind = ExplorerQueryKind.HEX_HASH,
                    isValid = true,
                    validationHint = "Valid 64-char Mainnet Tx ID or Block Hash"
                )
            }
            val lower = clean.lowercase(Locale.US)
            val bechKind = when {
                lower.startsWith("mtc1") ||
                    lower.startsWith("mptc1") ||
                    lower.startsWith("mmtc1") ||
                    lower.startsWith("mstc1") ||
                    lower.startsWith("mshc1") ||
                    lower.startsWith("mpkc1") -> ExplorerQueryKind.ADDRESS
                lower.startsWith("mpool1") -> ExplorerQueryKind.STAKING_POOL
                lower.startsWith("mdelg1") -> ExplorerQueryKind.DELEGATION
                lower.startsWith("mmltk1") -> ExplorerQueryKind.TOKEN
                lower.startsWith("mordr1") -> ExplorerQueryKind.DEX_ORDER
                else -> null
            }
            if (bechKind != null) {
                val valid = MintlayerBech32mCodec.validate(lower).isValidMainnet
                return ExplorerQueryClassification(
                    normalizedQuery = lower,
                    kind = bechKind,
                    isValid = valid,
                    validationHint = if (valid) "Valid ${bechKind.label}" else "Invalid Bech32m checksum for ${bechKind.label}"
                )
            }
            return ExplorerQueryClassification(
                normalizedQuery = clean,
                kind = ExplorerQueryKind.INVALID,
                isValid = false,
                validationHint = "Unsupported format — use block #, 64-hex hash, mtc1, mpool1, mdelg1, mmltk1, or mordr1"
            )
        }
    }
}
