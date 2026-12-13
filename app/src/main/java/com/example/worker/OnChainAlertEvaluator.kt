package com.example.worker

import com.example.data.local.BackgroundAlertCheckpoints
import com.example.data.local.BackgroundAlertRecord
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRule
import java.util.Locale

data class BgMintlayerTxSample(
    val txId: String,
    val address: String,
    val amountMl: Double,
    val directionLabel: String = "Transfer"
)

data class BgBitcoinTxSample(
    val txId: String,
    val address: String,
    val amountBtc: Double,
    val confirmed: Boolean
)

data class BgDelegationSnapshot(
    val delegationId: String,
    val poolId: String,
    val balanceMl: Double,
    val isPoolDecommissioned: Boolean = false,
    val unlockBlockHeight: Long? = null
)

data class BgDexOrderSample(
    val orderId: String,
    val giveSymbol: String,
    val askSymbol: String,
    val giveAmount: Double,
    val askAmount: Double
)

data class BgChainSnapshot(
    val currentTipHeight: Long = 0L,
    val mempoolTxCount: Int = 0,
    val mintlayerTxs: List<BgMintlayerTxSample> = emptyList(),
    val bitcoinTxs: List<BgBitcoinTxSample> = emptyList(),
    val delegations: List<BgDelegationSnapshot> = emptyList(),
    val dexOrders: List<BgDexOrderSample> = emptyList()
)

data class BgEvaluationOutput(
    val triggeredAlerts: List<BackgroundAlertRecord>,
    val updatedCheckpoints: BackgroundAlertCheckpoints,
    val baselineEstablished: Boolean
)

/**
 * Pure, deterministic rule evaluator for background WorkManager checks.
 * First run establishes a clean checkpoint baseline so historical items never spam notifications.
 * Subsequent runs emit deduplicated alerts strictly for newly observed on-chain changes matching
 * enabled [OnChainAlertRule] criteria.
 */
object OnChainAlertEvaluator {

    fun evaluate(
        rules: List<OnChainAlertRule>,
        previous: BackgroundAlertCheckpoints,
        snapshot: BgChainSnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): BgEvaluationOutput {
        val curMlIds = snapshot.mintlayerTxs.map { it.txId }
        val curBtcIds = snapshot.bitcoinTxs.map { it.txId }
        val curOrderIds = snapshot.dexOrders.map { it.orderId }
        val nextSeenMl = LinkedHashSet<String>().apply {
            addAll(previous.seenMintlayerTxIds - curMlIds.toSet())
            addAll(curMlIds)
        }
        val nextSeenBtc = LinkedHashSet<String>().apply {
            addAll(previous.seenBitcoinTxIds - curBtcIds.toSet())
            addAll(curBtcIds)
        }
        val nextSeenOrders = LinkedHashSet<String>().apply {
            addAll(previous.seenDexOrderIds - curOrderIds.toSet())
            addAll(curOrderIds)
        }
        val nextDelegBalances = previous.delegationBalancesById.toMutableMap()
        val nextDecommIds = previous.decommissionedDelegationIds.toMutableSet()
        val nextUnlockedIds = previous.notifiedUnlockedDelegationIds.toMutableSet()
        val effectiveTip = maxOf(previous.lastTipHeight, snapshot.currentTipHeight)

        // First run: record clean baseline without generating backfill notifications
        if (!previous.initializedBaseline) {
            snapshot.delegations.forEach { d ->
                nextDelegBalances[d.delegationId] = d.balanceMl
                if (d.isPoolDecommissioned) nextDecommIds.add(d.delegationId)
                val unlockAt = d.unlockBlockHeight
                if (unlockAt != null && unlockAt > 0L && effectiveTip >= unlockAt) {
                    nextUnlockedIds.add(d.delegationId)
                }
            }
            return BgEvaluationOutput(
                triggeredAlerts = emptyList(),
                updatedCheckpoints = BackgroundAlertCheckpoints(
                    initializedBaseline = true,
                    lastTipHeight = effectiveTip,
                    seenMintlayerTxIds = nextSeenMl,
                    seenBitcoinTxIds = nextSeenBtc,
                    seenDexOrderIds = nextSeenOrders,
                    delegationBalancesById = nextDelegBalances,
                    decommissionedDelegationIds = nextDecommIds,
                    notifiedUnlockedDelegationIds = nextUnlockedIds
                ),
                baselineEstablished = true
            )
        }

        val enabledRules = rules.filter { it.enabled }
        if (enabledRules.isEmpty()) {
            snapshot.delegations.forEach { d ->
                nextDelegBalances[d.delegationId] = d.balanceMl
            }
            return BgEvaluationOutput(
                triggeredAlerts = emptyList(),
                updatedCheckpoints = BackgroundAlertCheckpoints(
                    initializedBaseline = true,
                    lastTipHeight = effectiveTip,
                    seenMintlayerTxIds = nextSeenMl,
                    seenBitcoinTxIds = nextSeenBtc,
                    seenDexOrderIds = nextSeenOrders,
                    delegationBalancesById = nextDelegBalances,
                    decommissionedDelegationIds = nextDecommIds,
                    notifiedUnlockedDelegationIds = nextUnlockedIds
                ),
                baselineEstablished = false
            )
        }

        val alerts = mutableListOf<BackgroundAlertRecord>()
        val emittedDedupeKeys = mutableSetOf<String>()

        fun emitOnce(key: String, record: BackgroundAlertRecord) {
            if (emittedDedupeKeys.add(key)) {
                alerts.add(record)
            }
        }

        // 1. WALLET_TX rules: New Mintlayer & Bitcoin address transactions
        // P2-17: Never let wildcard rules shadow specific custom user rules.
        val walletRules = enabledRules.filter { it.category == OnChainAlertCategory.WALLET_TX }
        if (walletRules.isNotEmpty()) {
            snapshot.mintlayerTxs
                .filter { it.txId !in previous.seenMintlayerTxIds }
                .forEach { tx ->
                    val matchingRules = selectEffectiveRules(
                        walletRules.filter { rule ->
                            matchesTarget(rule.targetIdentifier, tx.address, tx.txId) &&
                                tx.amountMl >= rule.minAmountMl
                        }
                    )
                    matchingRules.forEachIndexed { idx, matchingRule ->
                        val amtText = if (tx.amountMl > 0.0) {
                            "${formatMl(tx.amountMl)} ML "
                        } else {
                            ""
                        }
                        val recordId = if (idx == 0) "bg_ml_${tx.txId}" else "bg_ml_${tx.txId}_${matchingRule.id}"
                        emitOnce(
                            "ml_tx_${tx.txId}_${matchingRule.id}",
                            BackgroundAlertRecord(
                                id = recordId,
                                ruleId = matchingRule.id,
                                category = OnChainAlertCategory.WALLET_TX,
                                title = matchingRule.title,
                                summary = "New Mintlayer ${amtText}${tx.directionLabel.lowercase(Locale.US)} on ${shortenId(tx.address)} (tx ${tx.txId.take(10)}…)",
                                targetIdentifier = tx.address,
                                amountMl = tx.amountMl,
                                timestampMs = nowMs
                            )
                        )
                    }
                }

            snapshot.bitcoinTxs
                .filter { it.txId !in previous.seenBitcoinTxIds }
                .forEach { tx ->
                    val matchingRules = selectEffectiveRules(
                        walletRules.filter { rule ->
                            matchesTarget(rule.targetIdentifier, tx.address, tx.txId)
                        }
                    )
                    matchingRules.forEachIndexed { idx, matchingRule ->
                        val statusStr = if (tx.confirmed) "Confirmed" else "Pending"
                        val amtStr = when {
                            tx.amountBtc > 0.0 -> String.format(Locale.US, "+%.6f BTC received", tx.amountBtc)
                            tx.amountBtc < 0.0 -> String.format(Locale.US, "-%.6f BTC sent", kotlin.math.abs(tx.amountBtc))
                            else -> "BTC"
                        }
                        val recordId = if (idx == 0) "bg_btc_${tx.txId}" else "bg_btc_${tx.txId}_${matchingRule.id}"
                        emitOnce(
                            "btc_tx_${tx.txId}_${matchingRule.id}",
                            BackgroundAlertRecord(
                                id = recordId,
                                ruleId = matchingRule.id,
                                category = OnChainAlertCategory.WALLET_TX,
                                title = matchingRule.title,
                                summary = "$statusStr Bitcoin activity ($amtStr) on ${shortenId(tx.address)}",
                                targetIdentifier = tx.address,
                                amountMl = 0.0,
                                timestampMs = nowMs
                            )
                        )
                    }
                }
        }

        // 2. STAKING_REWARDS rules: Reward delta, pool decommissioned, 7,200-block lock unlock
        val stakingRules = enabledRules.filter { it.category == OnChainAlertCategory.STAKING_REWARDS }
        if (stakingRules.isEmpty()) {
            snapshot.delegations.forEach { d ->
                nextDelegBalances[d.delegationId] = d.balanceMl
            }
        } else {
            snapshot.delegations.forEach { del ->
                val prevBalance = previous.delegationBalancesById[del.delegationId]
                val deltaMl = if (prevBalance != null) del.balanceMl - prevBalance else 0.0
                val hasMatchingRule = stakingRules.any { r ->
                    matchesTarget(r.targetIdentifier, del.delegationId, del.poolId)
                }

                // Always track newly discovered delegations, balance decreases (withdrawals/unstakes),
                // or delegations not covered by any enabled staking rule. For positive reward deltas
                // below minAmountMl on a watched delegation, preserve prevBalance so cumulative rewards
                // across polls eventually cross minAmountMl and trigger an alert.
                if (prevBalance == null || del.balanceMl < prevBalance || !hasMatchingRule) {
                    nextDelegBalances[del.delegationId] = del.balanceMl
                }

                // 2a. Reward increase
                if (prevBalance != null && deltaMl >= 0.01) {
                    val matchedRewardRules = selectEffectiveRules(
                        stakingRules.filter { r ->
                            matchesTarget(r.targetIdentifier, del.delegationId, del.poolId) &&
                                deltaMl >= r.minAmountMl
                        }
                    )
                    if (matchedRewardRules.isNotEmpty()) {
                        nextDelegBalances[del.delegationId] = del.balanceMl
                        matchedRewardRules.forEachIndexed { idx, rule ->
                            val recordId = if (idx == 0) {
                                "bg_stake_rwd_${del.delegationId}_$effectiveTip"
                            } else {
                                "bg_stake_rwd_${del.delegationId}_${effectiveTip}_${rule.id}"
                            }
                            emitOnce(
                                "stake_reward_${del.delegationId}_${String.format(Locale.US, "%.2f", del.balanceMl)}_${rule.id}",
                                BackgroundAlertRecord(
                                    id = recordId,
                                    ruleId = rule.id,
                                    category = OnChainAlertCategory.STAKING_REWARDS,
                                    title = rule.title,
                                    summary = "Delegation ${shortenId(del.delegationId)} increased by +${formatMl(deltaMl)} ML (now ${formatMl(del.balanceMl)} ML)",
                                    targetIdentifier = del.delegationId,
                                    amountMl = deltaMl,
                                    timestampMs = nowMs
                                )
                            )
                        }
                    }
                }

                // 2b. Pool decommissioned alert
                if (del.isPoolDecommissioned && del.delegationId !in previous.decommissionedDelegationIds) {
                    nextDecommIds.add(del.delegationId)
                    val matchedDecommRules = selectEffectiveRules(
                        stakingRules.filter { r ->
                            matchesTarget(r.targetIdentifier, del.delegationId, del.poolId)
                        }
                    )
                    matchedDecommRules.forEachIndexed { idx, rule ->
                        val recordId = if (idx == 0) {
                            "bg_stake_decomm_${del.delegationId}"
                        } else {
                            "bg_stake_decomm_${del.delegationId}_${rule.id}"
                        }
                        emitOnce(
                            "stake_decomm_${del.delegationId}_${rule.id}",
                            BackgroundAlertRecord(
                                id = recordId,
                                ruleId = rule.id,
                                category = OnChainAlertCategory.STAKING_REWARDS,
                                title = "Staking Pool Decommissioned",
                                summary = "Pool ${shortenId(del.poolId)} for ${shortenId(del.delegationId)} is decommissioned and no longer earning rewards.",
                                targetIdentifier = del.poolId.ifBlank { del.delegationId },
                                amountMl = del.balanceMl,
                                timestampMs = nowMs
                            )
                        )
                    }
                }

                // 2c. 7,200-block maturity lock completion
                val unlockAt = del.unlockBlockHeight
                if (unlockAt != null && unlockAt > 0L && effectiveTip >= unlockAt && del.delegationId !in previous.notifiedUnlockedDelegationIds) {
                    nextUnlockedIds.add(del.delegationId)
                    val matchedUnlockRules = selectEffectiveRules(
                        stakingRules.filter { r ->
                            matchesTarget(r.targetIdentifier, del.delegationId, del.poolId)
                        }
                    )
                    matchedUnlockRules.forEachIndexed { idx, rule ->
                        val recordId = if (idx == 0) {
                            "bg_stake_unlock_${del.delegationId}_$unlockAt"
                        } else {
                            "bg_stake_unlock_${del.delegationId}_${unlockAt}_${rule.id}"
                        }
                        emitOnce(
                            "stake_unlock_${del.delegationId}_${unlockAt}_${rule.id}",
                            BackgroundAlertRecord(
                                id = recordId,
                                ruleId = rule.id,
                                category = OnChainAlertCategory.STAKING_REWARDS,
                                title = "Staking Lock Period Complete",
                                summary = "Withdrawal lock for ${shortenId(del.delegationId)} reached block #$unlockAt and is now spendable.",
                                targetIdentifier = del.delegationId,
                                amountMl = del.balanceMl,
                                timestampMs = nowMs
                            )
                        )
                    }
                }
            }
        }

        // 3. ORDER_SWAP_BRIDGE rules: New on-chain limit orders (mordr1...)
        val orderRules = enabledRules.filter { it.category == OnChainAlertCategory.ORDER_SWAP_BRIDGE }
        if (orderRules.isNotEmpty()) {
            snapshot.dexOrders
                .filter { it.orderId !in previous.seenDexOrderIds }
                .forEach { order ->
                    val effectiveMl = maxOf(order.giveAmount, order.askAmount)
                    val matchedOrderRules = selectEffectiveRules(
                        orderRules.filter { r ->
                            matchesTarget(r.targetIdentifier, order.orderId, order.giveSymbol, order.askSymbol) &&
                                effectiveMl >= r.minAmountMl
                        }
                    )
                    matchedOrderRules.forEachIndexed { idx, rule ->
                        val recordId = if (idx == 0) "bg_order_${order.orderId}" else "bg_order_${order.orderId}_${rule.id}"
                        emitOnce(
                            "dex_order_${order.orderId}_${rule.id}",
                            BackgroundAlertRecord(
                                id = recordId,
                                ruleId = rule.id,
                                category = OnChainAlertCategory.ORDER_SWAP_BRIDGE,
                                title = rule.title,
                                summary = "On-chain order ${shortenId(order.orderId)}: ${formatMl(order.giveAmount)} ${order.giveSymbol} → ${formatMl(order.askAmount)} ${order.askSymbol}",
                                targetIdentifier = order.orderId,
                                amountMl = effectiveMl,
                                timestampMs = nowMs
                            )
                        )
                    }
                }
        }

        // 4. NETWORK_EXPLORER rules: Watched-address activity or mempool/block pulse
        val netRules = enabledRules.filter { it.category == OnChainAlertCategory.NETWORK_EXPLORER }
        if (netRules.isNotEmpty()) {
            // Check watched Mintlayer txs matching a NETWORK_EXPLORER rule
            snapshot.mintlayerTxs
                .filter { it.txId !in previous.seenMintlayerTxIds }
                .forEach { tx ->
                    val matchedNetRules = selectEffectiveRules(
                        netRules.filter { r ->
                            matchesTarget(r.targetIdentifier, tx.address, tx.txId) &&
                                tx.amountMl >= r.minAmountMl
                        }
                    )
                    matchedNetRules.forEachIndexed { idx, rule ->
                        val recordId = if (idx == 0) "bg_net_${tx.txId}" else "bg_net_${tx.txId}_${rule.id}"
                        emitOnce(
                            "net_tx_${tx.txId}_${rule.id}",
                            BackgroundAlertRecord(
                                id = recordId,
                                ruleId = rule.id,
                                category = OnChainAlertCategory.NETWORK_EXPLORER,
                                title = rule.title,
                                summary = "Watched address ${shortenId(tx.address)} recorded a ${formatMl(tx.amountMl)} ML transaction.",
                                targetIdentifier = tx.address,
                                amountMl = tx.amountMl,
                                timestampMs = nowMs
                            )
                        )
                    }
                }

            // If user explicitly set a general mempool/block rule with no target and minAmountMl == 0, notify on notable mempool activity
            if (snapshot.mempoolTxCount >= 5 && effectiveTip > previous.lastTipHeight) {
                val pulseRule = netRules.firstOrNull { it.targetIdentifier.isBlank() && it.minAmountMl <= 0.0 }
                if (pulseRule != null) {
                    emitOnce(
                        "net_pulse_$effectiveTip",
                        BackgroundAlertRecord(
                            id = "bg_net_pulse_$effectiveTip",
                            ruleId = pulseRule.id,
                            category = OnChainAlertCategory.NETWORK_EXPLORER,
                            title = pulseRule.title,
                            summary = "Mintlayer tip #$effectiveTip • ${snapshot.mempoolTxCount} pending transactions in mempool.",
                            targetIdentifier = "",
                            amountMl = 0.0,
                            timestampMs = nowMs
                        )
                    )
                }
            }
        }

        return BgEvaluationOutput(
            triggeredAlerts = alerts,
            updatedCheckpoints = BackgroundAlertCheckpoints(
                initializedBaseline = true,
                lastTipHeight = effectiveTip,
                seenMintlayerTxIds = nextSeenMl,
                seenBitcoinTxIds = nextSeenBtc,
                seenDexOrderIds = nextSeenOrders,
                delegationBalancesById = nextDelegBalances,
                decommissionedDelegationIds = nextDecommIds,
                notifiedUnlockedDelegationIds = nextUnlockedIds
            ),
            baselineEstablished = false
        )
    }

    /**
     * Prevents wildcard rules (blank `targetIdentifier`) or generic `default_*` rules from shadowing
     * specific custom user rules. When specific rules match, all matching specific rules fire
     * independently (highest threshold / longest target first).
     */
    private fun selectEffectiveRules(matchingRules: List<OnChainAlertRule>): List<OnChainAlertRule> {
        if (matchingRules.isEmpty()) return emptyList()
        val specific = matchingRules.filter { it.targetIdentifier.isNotBlank() }
        if (specific.isNotEmpty()) {
            return specific.sortedWith(
                compareByDescending<OnChainAlertRule> { it.minAmountMl }
                    .thenByDescending { it.targetIdentifier.trim().length }
            )
        }
        val customWildcards = matchingRules.filter { !it.id.startsWith("default_") }
        if (customWildcards.isNotEmpty()) {
            return customWildcards.sortedByDescending { it.minAmountMl }
        }
        return listOf(matchingRules.maxBy { it.minAmountMl })
    }

    private fun matchesTarget(ruleTarget: String, vararg candidates: String): Boolean {
        val cleanTarget = ruleTarget.trim()
        if (cleanTarget.isEmpty()) return true
        return candidates.any { candidate ->
            candidate.isNotBlank() && candidate.contains(cleanTarget, ignoreCase = true)
        }
    }

    private fun shortenId(id: String): String {
        val clean = id.trim()
        return if (clean.length > 18) "${clean.take(10)}…${clean.takeLast(6)}" else clean
    }

    private fun formatMl(value: Double): String {
        return String.format(Locale.US, "%,.2f", value)
    }
}
