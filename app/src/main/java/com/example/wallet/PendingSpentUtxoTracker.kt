package com.example.wallet

import java.util.Locale

enum class PendingSpentChain {
    BITCOIN,
    MINTLAYER
}

data class PendingOutpoint(
    val txId: String,
    val outputIndex: Int
) {
    val canonicalKey: String
        get() = canonicalOutpointKey(txId, outputIndex)

    companion object {
        fun canonicalOutpointKey(txId: String, outputIndex: Int): String =
            "${txId.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)}:$outputIndex"
    }
}

data class PendingSpentEntry(
    val outpointKey: String,
    val chain: PendingSpentChain,
    val accountId: String,
    val spendingTxId: String,
    val markedAtMs: Long,
    val expiresAtMs: Long
)

/**
 * Thread-safe tracker of locally broadcast spent UTXO outpoints (Bitcoin & Mintlayer) with TTL
 * expiration and live chain-UTXO reconciliation (P1-4).
 *
 * Security / funds-safety invariants:
 *  1. Immediately after a Bitcoin or Mintlayer transaction broadcast succeeds, its spent outpoints
 *     are recorded so consecutive sends before Esplora / API v2 mempool indexing catches up cannot
 *     reselect the same inputs (preventing accidental BIP-125 RBF replacement on Bitcoin and
 *     mempool double-spend conflicts on Mintlayer).
 *  2. Entries are only recorded AFTER broadcast succeeds, so failed broadcasts never lock UTXOs.
 *  3. On each full wallet sync, outpoints no longer present in the chain UTXO set are evicted
 *     (reconciled), while entries older than [ttlMs] automatically expire so a dropped mempool tx
 *     never permanently freezes funds.
 */
class PendingSpentUtxoTracker(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val entries = LinkedHashMap<Pair<PendingSpentChain, String>, PendingSpentEntry>()

    fun markSpent(
        chain: PendingSpentChain,
        accountId: String,
        outpoints: Collection<PendingOutpoint>,
        spendingTxId: String = ""
    ) = synchronized(lock) {
        val now = clockMs()
        pruneExpiredLocked(now)
        val cleanAccount = accountId.trim()
        val cleanSpendingTx = spendingTxId.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
        val effectiveTtl = ttlMs.coerceAtLeast(1L)
        for (op in outpoints) {
            if (op.txId.isBlank() || op.outputIndex < 0) continue
            val key = op.canonicalKey
            entries[chain to key] = PendingSpentEntry(
                outpointKey = key,
                chain = chain,
                accountId = cleanAccount,
                spendingTxId = cleanSpendingTx,
                markedAtMs = now,
                expiresAtMs = now + effectiveTtl
            )
        }
    }

    fun markBtcSpent(
        accountId: String,
        inputs: Collection<BitcoinUtxoInputSpec>,
        spendingTxId: String = ""
    ) {
        markSpent(
            chain = PendingSpentChain.BITCOIN,
            accountId = accountId,
            outpoints = inputs.map { PendingOutpoint(it.txid, it.vout) },
            spendingTxId = spendingTxId
        )
    }

    fun markMlSpent(
        accountId: String,
        inputs: Collection<SpendableUtxoInputSpec>,
        spendingTxId: String = ""
    ) {
        markSpent(
            chain = PendingSpentChain.MINTLAYER,
            accountId = accountId,
            outpoints = inputs.map { PendingOutpoint(it.sourceIdHex, it.outputIndex) },
            spendingTxId = spendingTxId
        )
    }

    fun isSpent(
        chain: PendingSpentChain,
        txId: String,
        outputIndex: Int
    ): Boolean = synchronized(lock) {
        pruneExpiredLocked(clockMs())
        val key = PendingOutpoint.canonicalOutpointKey(txId, outputIndex)
        entries.containsKey(chain to key)
    }

    fun filterUnspentBtc(
        accountId: String,
        utxos: List<BitcoinUtxoInputSpec>
    ): List<BitcoinUtxoInputSpec> = synchronized(lock) {
        pruneExpiredLocked(clockMs())
        if (entries.isEmpty()) return utxos
        utxos.filterNot { u ->
            entries.containsKey(
                PendingSpentChain.BITCOIN to PendingOutpoint.canonicalOutpointKey(u.txid, u.vout)
            )
        }
    }

    fun filterUnspentMl(
        accountId: String,
        utxos: List<SpendableUtxoInputSpec>
    ): List<SpendableUtxoInputSpec> = synchronized(lock) {
        pruneExpiredLocked(clockMs())
        if (entries.isEmpty()) return utxos
        utxos.filterNot { u ->
            entries.containsKey(
                PendingSpentChain.MINTLAYER to PendingOutpoint.canonicalOutpointKey(u.sourceIdHex, u.outputIndex)
            )
        }
    }

    /**
     * Reconciles tracked pending-spent entries for [chain] and [accountId] against a fresh,
     * complete chain UTXO set ([currentChainOutpoints], canonical `"txid:index"` strings).
     *
     * Any tracked entry for this account that is NO LONGER reported as unspent by the chain/mempool
     * is evicted because the spend is already reflected upstream. Entries still returned by a
     * lagging explorer remain tracked until reconciled or expired via [ttlMs].
     */
    fun reconcileWithChainUtxos(
        chain: PendingSpentChain,
        accountId: String,
        currentChainOutpoints: Set<String>
    ) = synchronized(lock) {
        pruneExpiredLocked(clockMs())
        if (entries.isEmpty()) return
        val cleanAccount = accountId.trim()
        val normalizedLive = currentChainOutpoints.mapTo(HashSet(currentChainOutpoints.size)) { raw ->
            raw.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
        }
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next().value
            if (entry.chain != chain) continue
            val sameScope = cleanAccount.isEmpty() ||
                entry.accountId.isEmpty() ||
                entry.accountId == cleanAccount
            if (sameScope && entry.outpointKey !in normalizedLive) {
                iter.remove()
            }
        }
    }

    fun pendingOutpointKeys(
        chain: PendingSpentChain,
        accountId: String? = null
    ): Set<String> = synchronized(lock) {
        pruneExpiredLocked(clockMs())
        val cleanAccount = accountId?.trim().orEmpty()
        entries.values
            .asSequence()
            .filter { entry ->
                entry.chain == chain &&
                    (cleanAccount.isEmpty() || entry.accountId.isEmpty() || entry.accountId == cleanAccount)
            }
            .map { it.outpointKey }
            .toSet()
    }

    fun clearAccount(
        chain: PendingSpentChain? = null,
        accountId: String
    ) = synchronized(lock) {
        val cleanAccount = accountId.trim()
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next().value
            val chainMatches = chain == null || entry.chain == chain
            val accountMatches = cleanAccount.isEmpty() || entry.accountId == cleanAccount
            if (chainMatches && accountMatches) {
                iter.remove()
            }
        }
    }

    fun clearAll() = synchronized(lock) {
        entries.clear()
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            if (nowMs >= iter.next().value.expiresAtMs) {
                iter.remove()
            }
        }
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 10 * 60_000L
        val shared: PendingSpentUtxoTracker = PendingSpentUtxoTracker()
    }
}
