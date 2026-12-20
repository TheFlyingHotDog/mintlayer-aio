package com.example.wallet

import com.example.data.remote.MintlayerApiV2Client
import com.example.util.BoundedLruMap
import com.example.util.optCleanString
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fetches, merges, deduplicates, classifies, and chronologically sorts Mintlayer transactions
 * across all discovered external (`0/i`) and internal change (`1/i`) HD addresses, and reconciles
 * live `/api/v2/stream` mempool `tx_seen` events so pending transactions automatically promote
 * from `MEMPOOL` to `CONFIRMED`.
 *
 * Also exposes [decodeTransactionJson] for Phase 5's Built-In Mobile Block Explorer.
 */
class WalletTransactionHistoryEngine(
    private val apiClient: MintlayerApiV2Client? = null
) {
    private val resolvedTokenMetaCache = BoundedLruMap<String, WalletAssetHolding>(maxEntries = 256)

    suspend fun loadMergedWalletHistory(
        snapshot: NonCustodialWalletSnapshot,
        existingMempoolTxs: List<TransactionDetailRecord> = emptyList(),
        maxTransactions: Int = 60
    ): List<TransactionDetailRecord> = withContext(Dispatchers.IO) {
        val client = apiClient ?: return@withContext existingMempoolTxs
        val ownMap = snapshot.ownAddressToPathMap
        val baseTokenMetaMap = snapshot.tokenHoldings.associateBy { it.tokenId.lowercase() }

        val uniqueTxIds = LinkedHashSet<String>()
        // Prioritize pending mempool txs first so they are never truncated past maxTransactions
        // and always get re-queried to automatically promote to CONFIRMED.
        existingMempoolTxs.forEach { pending ->
            val clean = pending.txId.trim().lowercase()
            if (clean.isNotBlank()) uniqueTxIds.add(clean)
        }
        snapshot.mergedTransactionIds.forEach { id ->
            val clean = id.trim().lowercase()
            if (clean.isNotBlank()) uniqueTxIds.add(clean)
        }

        val targetIds = uniqueTxIds.take(maxTransactions)
        val fetchedPairs = ArrayList<Pair<String, JSONObject?>>(targetIds.size)

        coroutineScope {
            targetIds.chunked(6).forEach { chunk ->
                val batch = chunk.map { txId ->
                    async { txId to client.fetchTransactionDetailJson(txId) }
                }.awaitAll()
                fetchedPairs.addAll(batch)
            }
        }

        // P2-7: Resolve actual number_of_decimals & ticker for all historical/unheld MLS-01 tokens
        // referenced in fetched transactions before decoding so custom-decimal tokens never fall back to 10^11.
        val enrichedTokenMetaMap = enrichTokenMetaMap(
            client = client,
            baseTokenMetaMap = baseTokenMetaMap,
            rawTxJsons = fetchedPairs.mapNotNull { it.second }
        )

        val decodedRecords = ArrayList<TransactionDetailRecord>(targetIds.size)
        for ((txId, json) in fetchedPairs) {
            if (json != null) {
                val hasDirectHeight = json.has("block_height") && !json.isNull("block_height") &&
                    (json.optString("block_height", "").trim().toLongOrNull() ?: json.optLong("block_height", -1L)) >= 0L
                val txBlockId = json.optCleanString("block_id")
                    .ifBlank { json.optJSONObject("block")?.optCleanString("id").orEmpty() }
                val hasLockOutput = run {
                    val outs = json.optJSONArray("outputs")
                    var found = false
                    if (outs != null) {
                        for (oi in 0 until outs.length()) {
                            val o = outs.optJSONObject(oi) ?: continue
                            if (o.optCleanString("type").equals("LockThenTransfer", ignoreCase = true) ||
                                o.optJSONObject("lock") != null
                            ) {
                                found = true
                                break
                            }
                        }
                    }
                    found
                }
                val resolvedHeight = if (!hasDirectHeight && hasLockOutput && txBlockId.length == 64) {
                    runCatching { client.fetchBlockHeightById(txBlockId) }.getOrNull()
                } else {
                    null
                }
                decodedRecords.add(
                    decodeTransactionJson(
                        txId = txId,
                        json = json,
                        ownAddressToPathMap = ownMap,
                        chainTipHeight = snapshot.chainTipHeight,
                        tokenHoldingsById = enrichedTokenMetaMap,
                        resolvedBlockHeight = resolvedHeight
                    )
                )
            } else {
                // Keep optimistic/SSE mempool entry alive until indexed or dropped
                existingMempoolTxs.firstOrNull { it.txId.equals(txId, ignoreCase = true) }
                    ?.let { decodedRecords.add(it) }
            }
        }

        mergeAndSortRecords(decodedRecords, existingMempoolTxs)
    }

    /**
     * Decodes a single transaction JSON after resolving actual on-chain `number_of_decimals`
     * via `apiClient.resolveTokenMetadata(tid)` for any unheld MLS-01 token IDs referenced.
     */
    suspend fun decodeTransactionJsonWithMetadata(
        txId: String,
        json: JSONObject,
        ownAddressToPathMap: Map<String, String> = emptyMap(),
        chainTipHeight: Long = 0L,
        tokenHoldingsById: Map<String, WalletAssetHolding> = emptyMap()
    ): TransactionDetailRecord = withContext(Dispatchers.IO) {
        val client = apiClient
        val enriched = if (client != null) {
            enrichTokenMetaMap(client, tokenHoldingsById, listOf(json))
        } else {
            tokenHoldingsById
        }
        val directHeight = json.optString("block_height", "").trim().toLongOrNull()?.takeIf { it >= 0L }
            ?: json.optLong("block_height", -1L).takeIf { it >= 0L }
            ?: json.optJSONObject("block")?.optLong("height", -1L)?.takeIf { it >= 0L }
        val blockIdForHeight = json.optCleanString("block_id")
            .ifBlank { json.optJSONObject("block")?.optCleanString("id").orEmpty() }
        val resolvedBlockHeight = directHeight
            ?: if (client != null && blockIdForHeight.length == 64) {
                runCatching { client.fetchBlockHeightById(blockIdForHeight) }.getOrNull()
            } else {
                null
            }
        decodeTransactionJson(
            txId = txId,
            json = json,
            ownAddressToPathMap = ownAddressToPathMap,
            chainTipHeight = chainTipHeight,
            tokenHoldingsById = enriched,
            resolvedBlockHeight = resolvedBlockHeight
        )
    }

    private suspend fun enrichTokenMetaMap(
        client: MintlayerApiV2Client,
        baseTokenMetaMap: Map<String, WalletAssetHolding>,
        rawTxJsons: Collection<JSONObject>
    ): Map<String, WalletAssetHolding> {
        val merged = LinkedHashMap<String, WalletAssetHolding>(baseTokenMetaMap.size + 8)
        baseTokenMetaMap.forEach { (k, v) -> merged[k.lowercase()] = v }

        val referencedIds = LinkedHashSet<String>()
        rawTxJsons.forEach { collectReferencedTokenIds(it, referencedIds) }

        val uncachedIds = ArrayList<String>()
        for (tid in referencedIds) {
            val lower = tid.lowercase()
            if (merged.containsKey(lower)) continue
            val cached = resolvedTokenMetaCache[lower]
            if (cached != null) {
                merged[lower] = cached
            } else {
                uncachedIds.add(tid)
            }
        }

        if (uncachedIds.isNotEmpty()) {
            coroutineScope {
                uncachedIds.chunked(6).forEach { chunk ->
                    val resolved = chunk.map { tid ->
                        async {
                            tid to runCatching { client.resolveTokenMetadata(tid) }.getOrNull()
                        }
                    }.awaitAll()
                    for ((tid, meta) in resolved) {
                        if (meta != null) {
                            val holding = WalletAssetHolding(
                                tokenId = tid,
                                symbol = meta.symbol.ifBlank { tid.take(10) },
                                decimals = meta.numberOfDecimals.coerceIn(0, 18),
                                spendableAtoms = BigInteger.ZERO,
                                lockedAtoms = BigInteger.ZERO,
                                isNft = false,
                                iconUrl = meta.iconUrl
                            )
                            resolvedTokenMetaCache[tid.lowercase()] = holding
                            merged[tid.lowercase()] = holding
                        }
                    }
                }
            }
        }
        return merged
    }

    private fun collectReferencedTokenIds(json: JSONObject, out: MutableSet<String>) {
        fun addIfTokenId(raw: String?) {
            val clean = raw?.trim().orEmpty()
            if (clean.startsWith("mmltk1", ignoreCase = true) || clean.startsWith("mmls1", ignoreCase = true)) {
                out.add(clean)
            }
        }
        val inputsArr = json.optJSONArray("inputs")
        if (inputsArr != null) {
            for (i in 0 until inputsArr.length()) {
                val item = inputsArr.optJSONObject(i) ?: continue
                val utxoObj = item.optJSONObject("utxo") ?: continue
                val valObj = utxoObj.optJSONObject("value") ?: utxoObj
                val tid = valObj.optCleanString("token_id").ifBlank { utxoObj.optCleanString("token_id") }
                if (valObj.optCleanString("type").equals("TokenV1", ignoreCase = true) && tid.isNotBlank()) {
                    out.add(tid)
                } else {
                    addIfTokenId(tid)
                }
            }
        }
        val outputsArr = json.optJSONArray("outputs")
        if (outputsArr != null) {
            for (i in 0 until outputsArr.length()) {
                val outObj = outputsArr.optJSONObject(i) ?: continue
                val valObj = outObj.optJSONObject("value")
                val tid = valObj?.optCleanString("token_id")?.ifBlank { outObj.optCleanString("token_id") }
                    ?: outObj.optCleanString("token_id")
                if (valObj?.optCleanString("type").equals("TokenV1", ignoreCase = true) && tid.isNotBlank()) {
                    out.add(tid)
                } else {
                    addIfTokenId(tid)
                }
                listOf("give", "give_value", "ask").forEach { key ->
                    val sideObj = outObj.optJSONObject(key)
                    if (sideObj != null) {
                        val sTid = sideObj.optCleanString("token_id")
                        if (sideObj.optCleanString("type").equals("TokenV1", ignoreCase = true) && sTid.isNotBlank()) {
                            out.add(sTid)
                        } else {
                            addIfTokenId(sTid)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private val ATOMS_PER_ML = BigDecimal("100000000000")

        /**
         * Pure, reusable transaction decoder shared between Phase 2 Wallet Activity and Phase 5 Block Explorer.
         * Pass an empty [ownAddressToPathMap] when inspecting an arbitrary transaction in Explorer mode.
         */
        fun decodeTransactionJson(
            txId: String,
            json: JSONObject,
            ownAddressToPathMap: Map<String, String> = emptyMap(),
            chainTipHeight: Long = 0L,
            tokenHoldingsById: Map<String, WalletAssetHolding> = emptyMap(),
            resolvedBlockHeight: Long? = null
        ): TransactionDetailRecord {
            val cleanTxId = json.optString("id", txId).ifBlank { txId }.trim().lowercase()
            val blockObj = json.optJSONObject("block")
            val blockId = json.optCleanString("block_id")
                .ifBlank { blockObj?.optCleanString("id").orEmpty() }
                .takeIf { it.isNotBlank() }
            val directBlockHeight = when {
                json.has("block_height") && !json.isNull("block_height") ->
                    json.optString("block_height", "").trim().toLongOrNull()?.takeIf { it >= 0L }
                        ?: json.optLong("block_height", -1L).takeIf { it >= 0L }
                blockObj != null && blockObj.has("height") && !blockObj.isNull("height") ->
                    blockObj.optString("height", "").trim().toLongOrNull()?.takeIf { it >= 0L }
                        ?: blockObj.optLong("height", -1L).takeIf { it >= 0L }
                else -> null
            }
            val apiConfirmations = MintlayerApiV2Client.parseConfirmationsLong(json)
            val blockHeight = resolvedBlockHeight?.takeIf { it >= 0L }
                ?: directBlockHeight
                ?: if (!blockId.isNullOrBlank() && apiConfirmations > 0L && chainTipHeight > 0L) {
                    (chainTipHeight - apiConfirmations + 1L).coerceAtLeast(0L)
                } else {
                    null
                }
            val rawTs = json.optJSONObject("timestamp")?.let { tsObj ->
                tsObj.optString("timestamp", "").trim().toLongOrNull() ?: tsObj.optLong("timestamp", 0L)
            } ?: json.optString("timestamp", "").trim().toLongOrNull()
                ?: json.optLong("timestamp", 0L)
            val timestampMs = when {
                rawTs > 1_000_000_000_000L -> rawTs
                rawTs > 0L -> rawTs * 1000L
                else -> System.currentTimeMillis()
            }
            val isConfirmed = blockHeight != null || !blockId.isNullOrBlank()
            val status = if (isConfirmed) WalletTxConfirmationStatus.CONFIRMED else WalletTxConfirmationStatus.MEMPOOL
            val confirmations = when {
                blockHeight != null && chainTipHeight >= blockHeight ->
                    (chainTipHeight - blockHeight + 1L).coerceAtLeast(1L)
                apiConfirmations > 0L -> apiConfirmations
                isConfirmed -> 1L
                else -> 0L
            }

            val inputsArr = json.optJSONArray("inputs") ?: JSONArray()
            val outputsArr = json.optJSONArray("outputs") ?: JSONArray()

            val decodedInputs = ArrayList<DecodedTxInputItem>(inputsArr.length())
            val decodedOutputs = ArrayList<DecodedTxOutputItem>(outputsArr.length())

            var totalInputCoins = BigInteger.ZERO
            var totalOutputCoins = BigInteger.ZERO
            var ownInputCoins = BigInteger.ZERO
            var ownOutputCoins = BigInteger.ZERO

            val tokenNetAtoms = LinkedHashMap<String, BigInteger>()
            var hasCreateDelegation = false
            var hasDelegateStaking = false
            var hasWithdrawDelegation = false
            var hasDecommissionPool = false
            var lockBlockCountDetected: Long? = null
            var lockUntilHeightDetected: Long? = null
            var lockForSecondsDetected: Long? = null
            var lockUntilTimeDetected: Long? = null
            var hasCreateOrder = false
            var hasFillOrder = false
            var hasConcludeOrder = false
            var hasFreezeOrder = false
            var hasHtlc = false
            var hasBridgeIntent = false
            var tokenAccountCommandLabel = ""
            var tokenAccountCommandTokenId = ""

            var stakingPoolId = ""
            var stakingDelegationId = ""
            var dexOrderId = ""
            var dexGiveLabel = ""
            var dexAskLabel = ""
            var firstExternalAddr = ""

            for (i in 0 until inputsArr.length()) {
                val item = inputsArr.optJSONObject(i) ?: continue
                val inputObj = item.optJSONObject("input") ?: item
                val utxoObj = item.optJSONObject("utxo")
                val inputType = inputObj.optString("input_type", "")
                    .ifBlank { inputObj.optString("type", "UTXO") }
                    .trim()

                val sourceId = inputObj.optString("source_id", "").trim()
                val outIdx = inputObj.optInt("index", -1)
                val outpointLabel = if (sourceId.isNotBlank() && outIdx >= 0) "${sourceId.take(12)}…:$outIdx" else ""

                val utxoDest = utxoObj?.optString("destination", "")?.trim().orEmpty()
                val accountObj = inputObj.optJSONObject("account")
                    ?: inputObj.optJSONObject("account_spending")
                    ?: item.optJSONObject("account")
                    ?: item.optJSONObject("account_spending")
                val inputDest = utxoDest
                    .ifBlank { inputObj.optString("destination", "").trim() }
                    .ifBlank { accountObj?.optString("destination", "")?.trim().orEmpty() }
                    .ifBlank { accountObj?.optString("authority", "")?.trim().orEmpty() }
                val ownPath = ownAddressToPathMap[inputDest.lowercase()]
                val isOwn = ownPath != null

                var coinAtoms = BigInteger.ZERO
                var tokenId: String? = null
                var tokenAtoms = BigInteger.ZERO
                var inputDlgId: String? = null
                var inputOrdId: String? = null

                if (utxoObj != null) {
                    val valObj = utxoObj.optJSONObject("value") ?: utxoObj
                    val vType = valObj.optString("type", "")
                    val amtObj = valObj.optJSONObject("amount") ?: utxoObj.optJSONObject("amount")
                    val tid = valObj.optString("token_id", "").trim()
                    if (vType.equals("TokenV1", ignoreCase = true) || tid.startsWith("mmltk1", ignoreCase = true)) {
                        tokenId = tid
                        val tokDecimals = tokenHoldingsById[tid.lowercase()]?.decimals ?: 11
                        tokenAtoms = parseAtoms(amtObj, null, decimals = tokDecimals)
                        if (isOwn && tokenAtoms > BigInteger.ZERO) {
                            tokenNetAtoms[tid] = (tokenNetAtoms[tid] ?: BigInteger.ZERO) - tokenAtoms
                        }
                    } else {
                        coinAtoms = parseAtoms(amtObj, null)
                    }
                    if (utxoObj.optString("type", "").contains("Htlc", ignoreCase = true)) {
                        hasHtlc = true
                    }
                    val spentUtxoType = utxoObj.optString("type", "").trim()
                    if (spentUtxoType.equals("CreateStakePool", ignoreCase = true) ||
                        spentUtxoType.equals("ProduceBlockFromStake", ignoreCase = true)
                    ) {
                        hasDecommissionPool = true
                        val spentPoolId = utxoObj.optString("pool_id", "").trim()
                            .ifBlank { utxoObj.optJSONObject("data")?.optString("pool_id", "")?.trim().orEmpty() }
                            .ifBlank { inputObj.optString("pool_id", "").trim() }
                            .ifBlank { item.optString("pool_id", "").trim() }
                        if (spentPoolId.startsWith("mpool1", ignoreCase = true) && stakingPoolId.isBlank()) {
                            stakingPoolId = spentPoolId
                        }
                    }
                }

                val effectiveAccountObj = accountObj ?: inputObj
                val accountContentObj = effectiveAccountObj.optJSONObject("content")
                val effectiveAccountType = effectiveAccountObj.optCleanString("account_type")
                    .ifBlank { effectiveAccountObj.optCleanString("type") }
                    .ifBlank { accountContentObj?.optCleanString("account_type").orEmpty() }
                    .ifBlank { accountContentObj?.optCleanString("type").orEmpty() }
                val candidateAccountDelegId = accountContentObj?.optCleanString("delegation_id")
                    ?.ifBlank { effectiveAccountObj.optCleanString("delegation_id") }
                    ?: effectiveAccountObj.optCleanString("delegation_id")
                val effectiveCommand = effectiveAccountObj.optString("command", "")
                    .ifBlank { inputObj.optString("command", "") }
                    .ifBlank { effectiveAccountObj.optString("type", "") }
                    .ifBlank { effectiveAccountObj.optJSONObject("command")?.optString("type", "").orEmpty() }
                val commandContentObj = effectiveAccountObj.optJSONObject("command") ?: effectiveAccountObj
                when {
                    (inputType.contains("Account", ignoreCase = true) || accountObj != null) &&
                        (effectiveAccountType.contains("Delegation", ignoreCase = true) ||
                            candidateAccountDelegId.isNotBlank()) -> {
                        hasWithdrawDelegation = true
                        inputDlgId = candidateAccountDelegId
                        if (inputDlgId.isNotBlank()) stakingDelegationId = inputDlgId
                        val amtObj = accountContentObj?.optJSONObject("amount")
                            ?: effectiveAccountObj.optJSONObject("amount")
                        val rawAmt = accountContentObj?.opt("amount") ?: effectiveAccountObj.opt("amount")
                        val amt = parseAtoms(amtObj, rawAmt)
                        if (amt > BigInteger.ZERO) coinAtoms = amt
                    }
                    inputType.contains("FillOrder", ignoreCase = true) ||
                        effectiveCommand.contains("FillOrder", ignoreCase = true) -> {
                        hasFillOrder = true
                        inputOrdId = commandContentObj.optString("order_id", "")
                            .ifBlank { effectiveAccountObj.optString("order_id", "") }
                            .ifBlank { inputObj.optString("order_id", "") }
                            .trim()
                        if (inputOrdId.isNotBlank()) dexOrderId = inputOrdId
                    }
                    inputType.contains("FreezeOrder", ignoreCase = true) ||
                        effectiveCommand.contains("FreezeOrder", ignoreCase = true) -> {
                        hasFreezeOrder = true
                        inputOrdId = commandContentObj.optString("order_id", "")
                            .ifBlank { effectiveAccountObj.optString("order_id", "") }
                            .ifBlank { inputObj.optString("order_id", "") }
                            .trim()
                        if (inputOrdId.isNotBlank()) dexOrderId = inputOrdId
                    }
                    inputType.contains("ConcludeOrder", ignoreCase = true) ||
                        effectiveCommand.contains("ConcludeOrder", ignoreCase = true) -> {
                        hasConcludeOrder = true
                        inputOrdId = commandContentObj.optString("order_id", "")
                            .ifBlank { effectiveAccountObj.optString("order_id", "") }
                            .ifBlank { inputObj.optString("order_id", "") }
                            .trim()
                        if (inputOrdId.isNotBlank()) dexOrderId = inputOrdId
                    }
                    else -> {
                        val detectedTokenCmd = classifyTokenAccountCommand(inputType, effectiveCommand)
                        if (detectedTokenCmd != null) {
                            tokenAccountCommandLabel = detectedTokenCmd
                            val cmdTid = commandContentObj.optString("token_id", "")
                                .ifBlank { effectiveAccountObj.optString("token_id", "") }
                                .ifBlank { inputObj.optString("token_id", "") }
                                .trim()
                            if (cmdTid.isNotBlank()) {
                                tokenAccountCommandTokenId = cmdTid
                                if (tokenId.isNullOrBlank()) tokenId = cmdTid
                            }
                        }
                    }
                }

                totalInputCoins += coinAtoms
                if (isOwn) {
                    ownInputCoins += coinAtoms
                } else if (firstExternalAddr.isBlank() && inputDest.startsWith("mtc1", ignoreCase = true)) {
                    firstExternalAddr = inputDest
                }

                decodedInputs.add(
                    DecodedTxInputItem(
                        index = i,
                        inputType = inputType,
                        sourceOutpoint = outpointLabel,
                        address = inputDest,
                        isOwnDerivedAddress = isOwn,
                        derivedPathLabel = ownPath,
                        coinAtoms = coinAtoms,
                        tokenId = tokenId,
                        tokenSymbol = tokenId?.let { tokenHoldingsById[it.lowercase()]?.symbol },
                        tokenAtoms = tokenAtoms,
                        delegationId = inputDlgId,
                        orderId = inputOrdId
                    )
                )
            }

            for (i in 0 until outputsArr.length()) {
                val outObj = outputsArr.optJSONObject(i) ?: continue
                val outType = outObj.optString("type", "Transfer").trim()
                val dest = outObj.optString("destination", "")
                    .ifBlank { outObj.optString("conclude_destination", "") }
                    .ifBlank { outObj.optString("conclude_key", "") }
                    .ifBlank { outObj.optString("spend_key", "") }
                    .trim()
                val ownPath = ownAddressToPathMap[dest.lowercase()]
                val isOwn = ownPath != null

                val explicitValObj = outObj.optJSONObject("value")
                val vType = explicitValObj?.optString("type", "")?.trim().orEmpty()
                val amtObj = explicitValObj?.optJSONObject("amount") ?: outObj.optJSONObject("amount")
                val tid = explicitValObj?.optString("token_id", "")?.ifBlank { outObj.optString("token_id", "") }?.trim()
                    ?: outObj.optString("token_id", "").trim()

                var coinAtoms = BigInteger.ZERO
                var tokenId: String? = null
                var tokenAtoms = BigInteger.ZERO
                if (vType.equals("TokenV1", ignoreCase = true) || tid.startsWith("mmltk1", ignoreCase = true)) {
                    tokenId = tid
                    val tokDecimals = tokenHoldingsById[tid.lowercase()]?.decimals ?: 11
                    tokenAtoms = parseAtoms(amtObj, null, decimals = tokDecimals)
                    if (isOwn && tokenAtoms > BigInteger.ZERO) {
                        tokenNetAtoms[tid] = (tokenNetAtoms[tid] ?: BigInteger.ZERO) + tokenAtoms
                    }
                } else if (vType.isBlank() || vType.equals("Coin", ignoreCase = true)) {
                    coinAtoms = parseAtoms(amtObj, outObj.opt("amount"))
                }

                val poolId = outObj.optString("pool_id", "").trim().takeIf { it.isNotBlank() }
                val dlgId = outObj.optString("delegation_id", "").trim().takeIf { it.isNotBlank() }
                val ordId = outObj.optString("order_id", "").trim().takeIf { it.isNotBlank() }
                val lockObj = outObj.optJSONObject("lock")
                    ?: outObj.optJSONObject("time_lock")
                    ?: outObj.optJSONObject("timelock")
                val lockSummary = extractLockSummary(lockObj)
                if (lockObj != null) {
                    val (parsedLockKind, parsedLockVal) = parseLockTypeAndPositiveValue(lockObj)
                    if (parsedLockVal != null) {
                        when (parsedLockKind) {
                            "ForBlockCount" -> if (lockBlockCountDetected == null) lockBlockCountDetected = parsedLockVal
                            "UntilHeight" -> if (lockUntilHeightDetected == null) lockUntilHeightDetected = parsedLockVal
                            "ForSeconds" -> if (lockForSecondsDetected == null) lockForSecondsDetected = parsedLockVal
                            "UntilTime" -> if (lockUntilTimeDetected == null) lockUntilTimeDetected = parsedLockVal
                        }
                    }
                }

                when {
                    outType.contains("CreateDelegation", ignoreCase = true) -> {
                        hasCreateDelegation = true
                        if (poolId != null) stakingPoolId = poolId
                        if (dlgId != null) stakingDelegationId = dlgId
                    }
                    outType.contains("DelegateStaking", ignoreCase = true) -> {
                        hasDelegateStaking = true
                        if (dlgId != null) stakingDelegationId = dlgId
                    }
                    outType.contains("CreateOrder", ignoreCase = true) -> {
                        hasCreateOrder = true
                        if (ordId != null) dexOrderId = ordId
                        val giveObj = outObj.optJSONObject("give") ?: outObj.optJSONObject("give_value")
                        val askObj = outObj.optJSONObject("ask")
                        dexGiveLabel = summarizeOrderSide(giveObj, tokenHoldingsById)
                        dexAskLabel = summarizeOrderSide(askObj, tokenHoldingsById)
                        if (coinAtoms == BigInteger.ZERO && giveObj != null) {
                            val gType = giveObj.optString("type", "")
                            val gTid = giveObj.optString("token_id", "").trim()
                            if (gType.equals("TokenV1", ignoreCase = true) || gTid.startsWith("mmltk1", ignoreCase = true)) {
                                tokenId = gTid
                                val gDecimals = tokenHoldingsById[gTid.lowercase()]?.decimals ?: 11
                                tokenAtoms = parseAtoms(giveObj.optJSONObject("amount"), giveObj.opt("amount"), decimals = gDecimals)
                            } else if (gType.isBlank() || gType.equals("Coin", ignoreCase = true)) {
                                coinAtoms = parseAtoms(giveObj.optJSONObject("amount"), giveObj.opt("amount"))
                            }
                        }
                    }
                    outType.contains("CreateStakePool", ignoreCase = true) -> {
                        if (poolId != null) stakingPoolId = poolId
                        if (coinAtoms == BigInteger.ZERO) {
                            val dataObj = outObj.optJSONObject("data")
                            val pledgeObj = dataObj?.optJSONObject("pledge")
                                ?: dataObj?.optJSONObject("amount")
                                ?: outObj.optJSONObject("pledge")
                            coinAtoms = parseAtoms(pledgeObj, dataObj?.opt("pledge"))
                        }
                    }
                    outType.contains("Htlc", ignoreCase = true) -> {
                        hasHtlc = true
                    }
                    outType.contains("DataDeposit", ignoreCase = true) -> {
                        val hexData = outObj.optString("data", "")
                        if (hexData.contains("627269646765", ignoreCase = true) ||
                            hexData.contains("65766d", ignoreCase = true)
                        ) {
                            hasBridgeIntent = true
                        }
                    }
                }

                totalOutputCoins += coinAtoms
                if (isOwn) {
                    ownOutputCoins += coinAtoms
                } else if (firstExternalAddr.isBlank() && dest.startsWith("mtc1", ignoreCase = true)) {
                    firstExternalAddr = dest
                }

                decodedOutputs.add(
                    DecodedTxOutputItem(
                        index = i,
                        outputType = outType,
                        address = dest,
                        isOwnDerivedAddress = isOwn,
                        derivedPathLabel = ownPath,
                        coinAtoms = coinAtoms,
                        tokenId = tokenId,
                        tokenSymbol = tokenId?.let { tokenHoldingsById[it.lowercase()]?.symbol },
                        tokenAtoms = tokenAtoms,
                        poolId = poolId,
                        delegationId = dlgId,
                        orderId = ordId,
                        lockSummary = lockSummary
                    )
                )
            }

            // Explicit fee field if provided by API v2, otherwise Mintlayer UTXO invariant sum(in) - sum(out)
            val explicitFeeAtoms = parseAtoms(json.optJSONObject("fee"), json.opt("fee"))
            val computedFeeAtoms = if (explicitFeeAtoms > BigInteger.ZERO) {
                explicitFeeAtoms
            } else if (totalInputCoins >= totalOutputCoins && totalInputCoins > BigInteger.ZERO) {
                totalInputCoins - totalOutputCoins
            } else {
                BigInteger.ZERO
            }

            val netMlDeltaAtoms = if (ownAddressToPathMap.isNotEmpty()) {
                ownOutputCoins - ownInputCoins
            } else {
                totalOutputCoins
            }

            val tokenDeltas = tokenNetAtoms.entries
                .filter { it.value != BigInteger.ZERO }
                .map { (tid, delta) ->
                    val meta = tokenHoldingsById[tid.lowercase()]
                    WalletTxTokenDelta(
                        tokenId = tid,
                        symbol = meta?.symbol ?: tid.take(10),
                        decimals = meta?.decimals ?: 11,
                        netAtoms = delta
                    )
                }

            val actionType = when {
                hasBridgeIntent -> WalletTxActionType.EVM_BRIDGE
                hasHtlc -> WalletTxActionType.HTLC_ATOMIC_SWAP
                hasCreateOrder -> WalletTxActionType.DEX_ORDER_CREATE
                hasFillOrder -> WalletTxActionType.DEX_ORDER_FILL
                hasConcludeOrder || hasFreezeOrder -> WalletTxActionType.DEX_ORDER_CONCLUDE
                hasWithdrawDelegation -> WalletTxActionType.WITHDRAWN_DELEGATION
                hasCreateDelegation || hasDelegateStaking -> WalletTxActionType.STAKED_DELEGATION
                tokenAccountCommandLabel.isNotBlank() -> WalletTxActionType.TOKEN_TRANSFER
                tokenDeltas.isNotEmpty() && ownOutputCoins <= ownInputCoins && (ownInputCoins - ownOutputCoins) <= computedFeeAtoms + BigInteger("1000000000") ->
                    WalletTxActionType.TOKEN_TRANSFER
                ownAddressToPathMap.isNotEmpty() && ownInputCoins > BigInteger.ZERO && ownOutputCoins > BigInteger.ZERO &&
                    decodedOutputs.all { it.isOwnDerivedAddress || it.address.isBlank() } ->
                    WalletTxActionType.SELF_TRANSFER
                ownAddressToPathMap.isNotEmpty() && netMlDeltaAtoms < BigInteger.ZERO -> WalletTxActionType.SENT
                ownAddressToPathMap.isNotEmpty() && netMlDeltaAtoms > BigInteger.ZERO -> WalletTxActionType.RECEIVED
                else -> WalletTxActionType.ON_CHAIN_CONTRACT
            }

            val stakingMeta = if (hasCreateDelegation || hasDelegateStaking || hasWithdrawDelegation || hasDecommissionPool) {
                val maturityNote = if (hasWithdrawDelegation || hasDecommissionPool) {
                    fun formatShortDuration(sec: Long): String {
                        val days = sec / 86_400L
                        val hours = (sec % 86_400L) / 3_600L
                        val mins = (sec % 3_600L) / 60L
                        return when {
                            days > 0L -> "~${days}d ${hours}h"
                            hours > 0L -> "~${hours}h ${mins}m"
                            mins > 0L -> "~${mins}m"
                            else -> "<1m"
                        }
                    }
                    when {
                        lockUntilTimeDetected != null -> {
                            val nowSec = System.currentTimeMillis() / 1000L
                            val remSec = (lockUntilTimeDetected - nowSec).coerceAtLeast(0L)
                            if (remSec == 0L) {
                                "Maturity lock completed — funds spendable"
                            } else {
                                "${formatShortDuration(remSec)} remaining until timestamp lock release"
                            }
                        }
                        lockForSecondsDetected != null -> {
                            val nowSec = System.currentTimeMillis() / 1000L
                            val txTsSec = if (timestampMs > 0L) timestampMs / 1000L else 0L
                            val remSec = if (txTsSec > 0L && isConfirmed) {
                                ((txTsSec + lockForSecondsDetected) - nowSec).coerceAtLeast(0L)
                            } else {
                                lockForSecondsDetected
                            }
                            if (remSec == 0L && isConfirmed) {
                                "Maturity lock completed — funds spendable"
                            } else {
                                "${formatShortDuration(remSec)} remaining (${String.format(java.util.Locale.US, "%,d", lockForSecondsDetected)}s time lock)"
                            }
                        }
                        lockUntilHeightDetected != null -> {
                            val effectiveTip = chainTipHeight.takeIf { it > 0L }
                                ?: if (blockHeight != null && confirmations > 0L) blockHeight + confirmations - 1L else 0L
                            val remBlocks = if (effectiveTip > 0L) {
                                (lockUntilHeightDetected - effectiveTip).coerceAtLeast(0L)
                            } else null
                            val unlockSuffix = " • Unlock #${String.format(java.util.Locale.US, "%,d", lockUntilHeightDetected)}"
                            when {
                                remBlocks == 0L ->
                                    "Maturity lock completed (0 blocks remaining) — funds spendable"
                                remBlocks != null && remBlocks > 0L ->
                                    "~${String.format(java.util.Locale.US, "%,d", remBlocks)} blocks (${formatShortDuration(remBlocks * 120L)}) remaining$unlockSuffix"
                                else ->
                                    "Locked until block #${String.format(java.util.Locale.US, "%,d", lockUntilHeightDetected)} before funds become spendable"
                            }
                        }
                        else -> {
                            val lockBlocks = lockBlockCountDetected ?: 7_200L
                            val effectiveTip = chainTipHeight.takeIf { it > 0L }
                                ?: if (blockHeight != null && confirmations > 0L) blockHeight + confirmations - 1L else 0L
                            val remBlocks = if (blockHeight != null && effectiveTip > 0L) {
                                ((blockHeight + lockBlocks) - effectiveTip).coerceAtLeast(0L)
                            } else null
                            val unlockHeight = blockHeight?.let { it + lockBlocks }
                            when {
                                remBlocks == 0L ->
                                    "Maturity lock completed (0 blocks remaining) — funds spendable"
                                remBlocks != null && remBlocks > 0L -> {
                                    val etaText = formatShortDuration(remBlocks * 120L)
                                    val unlockSuffix = unlockHeight?.let { " • Unlock #${String.format(java.util.Locale.US, "%,d", it)}" }.orEmpty()
                                    "~${String.format(java.util.Locale.US, "%,d", remBlocks)} of ${String.format(java.util.Locale.US, "%,d", lockBlocks)} blocks ($etaText) remaining$unlockSuffix"
                                }
                                blockHeight == null && blockId.isNullOrBlank() ->
                                    "Pending block confirmation — ~${String.format(java.util.Locale.US, "%,d", lockBlocks)}-block maturity cooldown begins once confirmed"
                                blockHeight == null && !blockId.isNullOrBlank() ->
                                    "Confirmed on-chain — ~${String.format(java.util.Locale.US, "%,d", lockBlocks)}-block (${formatShortDuration(lockBlocks * 120L)}) consensus maturity cooldown"
                                else ->
                                    "~${String.format(java.util.Locale.US, "%,d", lockBlocks)} blocks (${formatShortDuration(lockBlocks * 120L)}) consensus maturity cooldown before funds become spendable"
                            }
                        }
                    }
                } else ""
                DecodedStakingTxMeta(
                    poolId = stakingPoolId,
                    delegationId = stakingDelegationId,
                    actionSummary = when {
                        hasDecommissionPool -> "Decommission Staking Pool (LockThenTransfer Maturity Lock)"
                        hasWithdrawDelegation -> "Withdraw From Delegation (LockThenTransfer Maturity Lock)"
                        hasCreateDelegation && hasDelegateStaking -> "Create Delegation & Delegate Stake"
                        hasCreateDelegation -> "Create Delegation ID (mdelg1)"
                        else -> "Delegate ML Stake to Pool"
                    },
                    maturityLockNote = maturityNote
                )
            } else null

            val dexMeta = if (hasCreateOrder || hasFillOrder || hasConcludeOrder || hasFreezeOrder) {
                DecodedDexTxMeta(
                    orderId = dexOrderId,
                    actionSummary = when {
                        hasCreateOrder -> "Create Native DEX Limit Order"
                        hasFillOrder -> "Fill Native DEX Order"
                        hasFreezeOrder -> "Freeze Native DEX Order"
                        else -> "Conclude / Cancel Native DEX Order"
                    },
                    giveAssetLabel = dexGiveLabel,
                    askAssetLabel = dexAskLabel
                )
            } else null

            val counterparty = when {
                stakingPoolId.isNotBlank() -> stakingPoolId
                stakingDelegationId.isNotBlank() -> stakingDelegationId
                dexOrderId.isNotBlank() -> dexOrderId
                tokenAccountCommandTokenId.isNotBlank() -> tokenAccountCommandTokenId
                firstExternalAddr.isNotBlank() -> firstExternalAddr
                else -> decodedOutputs.firstOrNull { it.address.isNotBlank() }?.address.orEmpty()
            }

            val userPaidFeeAtoms = if (ownAddressToPathMap.isNotEmpty() &&
                ownInputCoins == BigInteger.ZERO &&
                decodedInputs.none { it.isOwnDerivedAddress } &&
                !hasWithdrawDelegation &&
                !hasConcludeOrder &&
                !hasFreezeOrder
            ) {
                BigInteger.ZERO
            } else {
                computedFeeAtoms
            }

            val protocolMemo = if (tokenAccountCommandLabel.isNotBlank()) {
                "MLS-01 AccountCommand: $tokenAccountCommandLabel"
            } else {
                ""
            }

            return TransactionDetailRecord(
                txId = cleanTxId,
                status = status,
                confirmations = confirmations,
                blockHeight = blockHeight,
                blockId = blockId,
                timestampMs = timestampMs,
                actionType = actionType,
                netMlDeltaAtoms = netMlDeltaAtoms,
                feeAtoms = userPaidFeeAtoms,
                counterpartyPrimary = counterparty,
                tokenDeltas = tokenDeltas,
                inputs = decodedInputs,
                outputs = decodedOutputs,
                stakingMeta = stakingMeta,
                dexMeta = dexMeta,
                memoOrNote = protocolMemo
            )
        }

        /**
         * Builds a live `MEMPOOL` transaction record when `/api/v2/stream` emits a `tx_seen`
         * event involving one of the user's derived HD `0/i` or `1/i` addresses.
         */
        fun fromMempoolTxIfRelevant(
            txId: String,
            involvedAddresses: List<String>,
            totalOutputMl: Double,
            hasHtlc: Boolean = false,
            hasDexOrder: Boolean = false,
            hasStaking: Boolean = false,
            receivedAtMs: Long = System.currentTimeMillis(),
            ownAddressToPathMap: Map<String, String>
        ): TransactionDetailRecord? {
            if (ownAddressToPathMap.isEmpty()) return null
            val matchedAddrs = involvedAddresses.filter { it.lowercase() in ownAddressToPathMap }
            if (matchedAddrs.isEmpty()) return null
            val amountAtoms = BigDecimal.valueOf(totalOutputMl.coerceAtLeast(0.0))
                .multiply(ATOMS_PER_ML)
                .toBigInteger()
            val actionType = when {
                hasHtlc -> WalletTxActionType.HTLC_ATOMIC_SWAP
                hasDexOrder -> WalletTxActionType.DEX_ORDER_FILL
                hasStaking -> WalletTxActionType.STAKED_DELEGATION
                else -> WalletTxActionType.RECEIVED
            }
            val counterparty = involvedAddresses
                .firstOrNull { it.lowercase() !in ownAddressToPathMap }
                ?: matchedAddrs.first()
            return TransactionDetailRecord(
                txId = txId.lowercase(),
                status = WalletTxConfirmationStatus.MEMPOOL,
                confirmations = 0L,
                blockHeight = null,
                blockId = null,
                timestampMs = receivedAtMs,
                actionType = actionType,
                netMlDeltaAtoms = amountAtoms,
                feeAtoms = BigInteger.ZERO,
                counterpartyPrimary = counterparty,
                memoOrNote = "Detected live in Mintlayer Mempool SSE — awaiting block confirmation"
            )
        }

        /**
         * Merges confirmed & pending records deduplicating by `txId` (confirmed always wins over
         * `MEMPOOL` with the same `txId`), sorting `MEMPOOL` entries at the top followed by newest confirmed.
         */
        fun mergeAndSortRecords(
            primary: List<TransactionDetailRecord>,
            secondary: List<TransactionDetailRecord>
        ): List<TransactionDetailRecord> {
            val byId = LinkedHashMap<String, TransactionDetailRecord>()
            for (item in secondary) {
                val key = item.txId.trim().lowercase()
                if (key.isBlank()) continue
                val existing = byId[key]
                if (existing == null ||
                    (existing.status == WalletTxConfirmationStatus.MEMPOOL && item.status == WalletTxConfirmationStatus.CONFIRMED) ||
                    (existing.status == item.status && existing.inputs.isEmpty() && item.inputs.isNotEmpty())
                ) {
                    byId[key] = item
                }
            }
            for (item in primary) {
                val key = item.txId.trim().lowercase()
                if (key.isBlank()) continue
                val existing = byId[key]
                when {
                    existing == null -> byId[key] = item
                    existing.status == WalletTxConfirmationStatus.MEMPOOL && item.status == WalletTxConfirmationStatus.CONFIRMED ->
                        byId[key] = item
                    // P2-4: On equal status (e.g., live MEMPOOL update in primary vs optimistic MEMPOOL
                    // record in secondary), primary supersedes secondary while preserving rich structured
                    // fields if primary is a sparse SSE placeholder.
                    existing.status == item.status -> {
                        val merged = item.copy(
                            inputs = item.inputs.ifEmpty { existing.inputs },
                            outputs = item.outputs.ifEmpty { existing.outputs },
                            tokenDeltas = item.tokenDeltas.ifEmpty { existing.tokenDeltas },
                            stakingMeta = item.stakingMeta ?: existing.stakingMeta,
                            dexMeta = item.dexMeta ?: existing.dexMeta,
                            btcRbfMeta = item.btcRbfMeta ?: existing.btcRbfMeta
                        )
                        byId[key] = merged
                    }
                    existing.inputs.isEmpty() && item.inputs.isNotEmpty() -> byId[key] = item
                }
            }
            return byId.values.sortedWith(
                compareBy<TransactionDetailRecord> { it.status != WalletTxConfirmationStatus.MEMPOOL }
                    .thenByDescending { it.timestampMs }
                    .thenByDescending { it.blockHeight ?: 0L }
            )
        }

        private fun classifyTokenAccountCommand(inputType: String, command: String): String? {
            val combined = "$inputType $command"
            return when {
                combined.contains("ChangeTokenMetadataUri", ignoreCase = true) -> "Change Token Metadata URI"
                combined.contains("ChangeTokenAuthority", ignoreCase = true) -> "Change Token Authority"
                combined.contains("LockTokenSupply", ignoreCase = true) -> "Lock Token Supply"
                combined.contains("UnmintTokens", ignoreCase = true) -> "Unmint / Burn Tokens"
                combined.contains("MintTokens", ignoreCase = true) -> "Mint Tokens"
                combined.contains("UnfreezeToken", ignoreCase = true) -> "Unfreeze Token"
                combined.contains("FreezeToken", ignoreCase = true) -> "Freeze Token"
                else -> null
            }
        }

        private fun parseAtoms(obj: JSONObject?, raw: Any?, decimals: Int = 11): BigInteger {
            val scale = BigDecimal.TEN.pow(decimals.coerceIn(0, 18))
            if (obj != null) {
                obj.optCleanString("atoms").toBigIntegerOrNull()?.let { return it.max(BigInteger.ZERO) }
                obj.optCleanString("decimal").toBigDecimalOrNull()?.let { dec ->
                    if (dec < BigDecimal.ZERO) return BigInteger.ZERO
                    return dec.multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger().max(BigInteger.ZERO)
                }
            }
            val s = raw?.toString()?.trim().orEmpty()
            s.toBigIntegerOrNull()?.let { return it.max(BigInteger.ZERO) }
            s.toBigDecimalOrNull()?.let { dec ->
                if (dec < BigDecimal.ZERO) return BigInteger.ZERO
                return dec.multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger().max(BigInteger.ZERO)
            }
            return BigInteger.ZERO
        }

        private fun extractPositiveLongFromLockRaw(raw: Any?, depth: Int = 0): Long? {
            if (raw == null || raw == JSONObject.NULL || depth > 3) return null
            return when (raw) {
                is Number -> raw.toLong().takeIf { it > 0L }
                is String -> raw.trim().toLongOrNull()?.takeIf { it > 0L }
                is JSONObject -> {
                    val keys = listOf("count", "block_count", "height", "seconds", "timestamp", "content")
                    for (k in keys) {
                        if (raw.has(k) && !raw.isNull(k)) {
                            val parsed = extractPositiveLongFromLockRaw(raw.opt(k), depth + 1)
                            if (parsed != null) return parsed
                        }
                    }
                    null
                }
                else -> null
            }
        }

        private fun parseLockTypeAndPositiveValue(lockObj: JSONObject): Pair<String, Long?> {
            val lType = lockObj.optCleanString("type")
            if (lType.isNotBlank()) {
                val contentVal = extractPositiveLongFromLockRaw(lockObj.opt("content"))
                val canonical = when {
                    lType.contains("ForBlockCount", ignoreCase = true) -> "ForBlockCount"
                    lType.contains("UntilHeight", ignoreCase = true) -> "UntilHeight"
                    lType.contains("ForSeconds", ignoreCase = true) -> "ForSeconds"
                    lType.contains("UntilTime", ignoreCase = true) -> "UntilTime"
                    else -> lType
                }
                return canonical to contentVal
            }
            val externalVariants = listOf(
                "ForBlockCount" to "ForBlockCount",
                "for_block_count" to "ForBlockCount",
                "UntilHeight" to "UntilHeight",
                "until_height" to "UntilHeight",
                "ForSeconds" to "ForSeconds",
                "for_seconds" to "ForSeconds",
                "UntilTime" to "UntilTime",
                "until_time" to "UntilTime"
            )
            for ((key, canonical) in externalVariants) {
                if (lockObj.has(key) && !lockObj.isNull(key)) {
                    return canonical to extractPositiveLongFromLockRaw(lockObj.opt(key))
                }
            }
            return "" to null
        }

        private fun extractLockSummary(lockObj: JSONObject?): String? {
            if (lockObj == null) return null
            val (canonicalType, numericVal) = parseLockTypeAndPositiveValue(lockObj)
            if (canonicalType.isBlank()) return null
            val displayVal = numericVal?.toString() ?: lockObj.opt("content")?.toString()?.trim().orEmpty()
            return when (canonicalType) {
                "ForBlockCount" -> "Locked for $displayVal blocks"
                "UntilHeight" -> "Locked until block #$displayVal"
                "ForSeconds" -> "Locked for ${displayVal}s"
                "UntilTime" -> {
                    if (numericVal != null && numericVal > 0L) {
                        "Timelocked until ${MintlayerHtlcSwapEngine.formatRfc3339UtcTimestamp(numericVal)}"
                    } else {
                        "Timelocked ($displayVal)"
                    }
                }
                else -> canonicalType
            }
        }

        private fun summarizeOrderSide(
            sideObj: JSONObject?,
            tokenHoldingsById: Map<String, WalletAssetHolding> = emptyMap()
        ): String {
            if (sideObj == null) return ""
            val type = sideObj.optString("type", "Coin")
            val amtObj = sideObj.optJSONObject("amount")
            val isCoin = type.equals("Coin", ignoreCase = true)
            val tid = sideObj.optCleanString("token_id")
            val meta = if (!isCoin && tid.isNotBlank()) tokenHoldingsById[tid.lowercase()] else null
            val decs = if (isCoin) 11 else (meta?.decimals ?: 11)
            val amt = amtObj?.optCleanString("decimal")?.takeIf { it.isNotBlank() }
                ?: amtObj?.optCleanString("atoms")?.toBigIntegerOrNull()?.let {
                    WalletAssetHolding.formatAtomsWithDecimals(it.max(BigInteger.ZERO), decs)
                }.orEmpty()
            return if (isCoin) {
                "$amt ML".trim()
            } else {
                val sym = meta?.symbol?.takeIf { it.isNotBlank() } ?: tid.take(10)
                "$amt $sym".trim()
            }
        }
    }
}
