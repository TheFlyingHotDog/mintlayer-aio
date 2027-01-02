package com.example.wallet

import android.content.Context
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.remote.MintlayerLockType
import java.math.BigInteger
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class StakingPositionFilterPrefs(
    val hideResidual: Boolean = true,
    val residualThresholdMl: Double = 1.0,
    val hiddenDelegationIds: Set<String> = emptySet()
)

/**
 * Local device-only persistence cache for self-custody Mintlayer & Bitcoin HD snapshots,
 * merged wallet transaction history, staking pool directory metadata, and user staking-position
 * residual filter preferences.
 *
 * Security: stores ONLY public watch-only state (balances, addresses, UTXO outpoints, delegations).
 * Never stores private keys, mnemonics, or passphrases.
 */
object NonCustodialSnapshotCacheStore {
    private const val PREFS_NAME = "ml_noncustodial_snapshot_cache_v1"
    private const val KEY_ML_SNAP_PREFIX = "ml_snap_"
    private const val KEY_BTC_SNAP_PREFIX = "btc_snap_"
    private const val KEY_TX_HIST_PREFIX = "tx_hist_"
    private const val KEY_STAKING_POOLS = "staking_pools_cache_v1"
    private const val KEY_FILTER_HIDE_RESIDUAL = "staking_filter_hide_residual"
    private const val KEY_FILTER_THRESHOLD_ML = "staking_filter_threshold_ml"
    private const val KEY_FILTER_HIDDEN_DLG_IDS = "staking_filter_hidden_dlg_ids"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun safeAccountKey(accountId: String): String =
        accountId.trim().ifBlank { NonCustodialVaultProfile.DEFAULT_VAULT_ACCOUNT_ID }

    // =========================================================================
    // STAKING POSITION RESIDUAL FILTER PREFERENCES
    // =========================================================================

    fun loadStakingFilterPrefs(context: Context): StakingPositionFilterPrefs {
        return runCatching {
            val p = prefs(context)
            val hideResidual = p.getBoolean(KEY_FILTER_HIDE_RESIDUAL, true)
            val thresholdRaw = p.getString(KEY_FILTER_THRESHOLD_ML, null)?.toDoubleOrNull() ?: 1.0
            val hiddenRaw = p.getStringSet(KEY_FILTER_HIDDEN_DLG_IDS, emptySet()).orEmpty()
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .toSet()
            StakingPositionFilterPrefs(
                hideResidual = hideResidual,
                residualThresholdMl = thresholdRaw.coerceIn(0.01, 10_000.0),
                hiddenDelegationIds = hiddenRaw
            )
        }.getOrDefault(StakingPositionFilterPrefs())
    }

    fun saveStakingFilterPrefs(context: Context, filterPrefs: StakingPositionFilterPrefs) {
        runCatching {
            val normalizedHidden = filterPrefs.hiddenDelegationIds
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotEmpty() }
                .toSet()
            prefs(context).edit()
                .putBoolean(KEY_FILTER_HIDE_RESIDUAL, filterPrefs.hideResidual)
                .putString(KEY_FILTER_THRESHOLD_ML, filterPrefs.residualThresholdMl.coerceIn(0.01, 10_000.0).toString())
                .putStringSet(KEY_FILTER_HIDDEN_DLG_IDS, normalizedHidden)
                .apply()
        }
    }

    // =========================================================================
    // MINTLAYER NON-CUSTODIAL HD WALLET SNAPSHOT
    // =========================================================================

    fun saveMlSnapshot(context: Context, accountId: String, snapshot: NonCustodialWalletSnapshot) {
        runCatching {
            val root = JSONObject().apply {
                put("primaryReceiveAddress", snapshot.primaryReceiveAddress)
                put("nextUnusedReceiveAddress", snapshot.nextUnusedReceiveAddress)
                put("nextUnusedReceiveIndex", snapshot.nextUnusedReceiveIndex)
                put("nextUnusedChangeAddress", snapshot.nextUnusedChangeAddress)
                put("nextUnusedChangeIndex", snapshot.nextUnusedChangeIndex)
                put("chainTipHeight", snapshot.chainTipHeight)
                put("spendableMlAtoms", snapshot.spendableMlAtoms.toString())
                put("stakedMlAtoms", snapshot.stakedMlAtoms.toString())
                put("unbondingLockedMlAtoms", snapshot.unbondingLockedMlAtoms.toString())
                put("dexLockedMlAtoms", snapshot.dexLockedMlAtoms.toString())
                put("syncedAtMs", snapshot.syncedAtMs)
                put("transientErrorCount", snapshot.transientErrorCount)
                put("isCompleteGapVerified", snapshot.isCompleteGapVerified)
                put("lastFullGapAuditAtMs", snapshot.lastFullGapAuditAtMs)
                put("hasTruncatedApiListing", snapshot.hasTruncatedApiListing)

                put("derivedAddresses", JSONArray().apply {
                    snapshot.derivedAddresses.forEach { d ->
                        put(JSONObject().apply {
                            put("a", d.address)
                            put("c", d.chainType.name)
                            put("i", d.index)
                            put("l", d.liquidAtoms.toString())
                            put("k", d.lockedAtoms.toString())
                            put("t", JSONArray(d.txHistoryIds))
                        })
                    }
                })

                put("spendableUtxos", JSONArray().apply {
                    snapshot.spendableUtxos.forEach { u ->
                        put(JSONObject().apply {
                            put("s", u.sourceIdHex)
                            put("o", u.outputIndex)
                            put("r", u.isBlockReward)
                            put("a", u.ownerAddress)
                            put("c", u.chainType.name)
                            put("i", u.keyIndex)
                            put("ca", u.coinAtoms.toString())
                            u.tokenId?.let { put("tid", it) }
                            put("ta", u.tokenAtoms.toString())
                            put("lk", u.lockKind.name)
                            put("lv", u.lockValue)
                            if (u.isUntransferredIssueNft) {
                                put("inft", true)
                            }
                        })
                    }
                })

                put("delegations", JSONArray().apply {
                    snapshot.delegations.forEach { dlg ->
                        put(JSONObject().apply {
                            put("id", dlg.delegationId)
                            put("pool", dlg.poolId)
                            put("dest", dlg.spendDestination)
                            put("bal", dlg.balanceAtoms.toString())
                            put("nonce", dlg.nextNonce)
                            dlg.creationBlockHeight?.let { put("cbh", it) }
                            if (dlg.discoveredAtAddress.isNotBlank()) {
                                put("disc", dlg.discoveredAtAddress)
                            }
                        })
                    }
                })

                put("unbondingLocks", JSONArray().apply {
                    snapshot.unbondingLocks.forEach { lk ->
                        if (lk.lockType == MintlayerLockType.POOL_STAKER_LOCK) return@forEach
                        put(JSONObject().apply {
                            put("tx", lk.sourceTxId)
                            put("idx", lk.outputIndex)
                            put("dest", lk.destinationAddress)
                            put("amt", lk.amountAtoms.toString())
                            put("lt", lk.lockType.name)
                            put("lv", lk.lockValue)
                            lk.remainingBlocksEstimate?.let { put("rem", it) }
                            lk.fundingBlockHeight?.let { put("fbh", it) }
                            lk.fundingBlockTimestampSec?.let { put("fts", it) }
                            put("ok", lk.originKind.name)
                            if (lk.originPoolId.isNotBlank()) put("pid", lk.originPoolId)
                            if (lk.originDelegationId.isNotBlank()) put("did", lk.originDelegationId)
                            if (lk.isPendingMempool) put("mp", true)
                            if (lk.metadataResolved) put("mr", true)
                        })
                    }
                })

                put("dexLockedOrders", JSONArray().apply {
                    snapshot.dexLockedOrders.forEach { ord ->
                        put(JSONObject().apply {
                            put("id", ord.orderId)
                            put("dest", ord.concludeDestination)
                            put("ml", ord.lockedMlAtoms.toString())
                            put("gs", ord.giveSymbol)
                            put("as", ord.askSymbol)
                            ord.giveTokenId?.let { put("gtid", it) }
                            ord.askTokenId?.let { put("atid", it) }
                            put("gd", ord.giveDecimals)
                            put("ad", ord.askDecimals)
                            put("ig", ord.initiallyGivenAtoms.toString())
                            put("ia", ord.initiallyAskedAtoms.toString())
                            put("rg", ord.remainingGiveAtoms.toString())
                            put("ra", ord.remainingAskAtoms.toString())
                            put("nonce", ord.nextNonce)
                            if (ord.isFrozen) put("frz", true)
                        })
                    }
                })

                put("htlcPositions", JSONArray().apply {
                    snapshot.htlcPositions.forEach { h ->
                        put(JSONObject().apply {
                            put("tx", h.sourceTxId)
                            put("idx", h.outputIndex)
                            put("amt", h.amountAtoms.toString())
                            h.tokenId?.let { put("tid", it) }
                            put("sym", h.assetSymbol)
                            put("dec", h.decimals)
                            put("sh", h.secretHashHex)
                            put("sp", h.spendAddress)
                            put("rf", h.refundAddress)
                            h.refundTimelockBlocks?.let { put("tl", it) }
                            put("rlk", h.refundLockKind.name)
                            h.fundingBlockHeight?.let { put("fbh", it) }
                            h.remainingBlocksEstimate?.let { put("rem", it) }
                            put("cc", h.canUserClaim)
                            put("cr", h.canUserRefund)
                        })
                    }
                })

                put("tokenHoldings", JSONArray().apply {
                    snapshot.tokenHoldings.forEach { tk ->
                        put(JSONObject().apply {
                            put("id", tk.tokenId)
                            put("sym", tk.symbol)
                            put("dec", tk.decimals)
                            put("sp", tk.spendableAtoms.toString())
                            put("lk", tk.lockedAtoms.toString())
                            put("nft", tk.isNft)
                            put("icon", tk.iconUrl)
                            put("nn", tk.nftName)
                            put("nd", tk.nftDescription)
                        })
                    }
                })

                put("mergedTransactionIds", JSONArray(snapshot.mergedTransactionIds.take(120)))
            }

            prefs(context).edit()
                .putString("$KEY_ML_SNAP_PREFIX${safeAccountKey(accountId)}", root.toString())
                .apply()
        }
    }

    fun loadMlSnapshot(context: Context, accountId: String): NonCustodialWalletSnapshot? {
        return runCatching {
            val raw = prefs(context).getString("$KEY_ML_SNAP_PREFIX${safeAccountKey(accountId)}", null)
                ?.takeIf { it.isNotBlank() } ?: return null
            val root = JSONObject(raw)
            val primaryAddr = root.optString("primaryReceiveAddress", "").trim()
            if (primaryAddr.isBlank()) return null

            val derivedAddresses = buildList {
                val arr = root.optJSONArray("derivedAddresses") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val addr = o.optString("a", "").trim()
                    if (addr.isBlank()) continue
                    val chain = runCatching { HdChainType.valueOf(o.optString("c", "EXTERNAL")) }
                        .getOrDefault(HdChainType.EXTERNAL)
                    val txs = buildList {
                        val ta = o.optJSONArray("t")
                        if (ta != null) {
                            for (j in 0 until ta.length()) {
                                val id = ta.optString(j, "").trim()
                                if (id.isNotEmpty()) add(id)
                            }
                        }
                    }
                    add(
                        DerivedHdAddressState(
                            address = addr,
                            chainType = chain,
                            index = o.optInt("i", 0),
                            liquidAtoms = o.optString("l", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            lockedAtoms = o.optString("k", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            txHistoryIds = txs
                        )
                    )
                }
            }

            val spendableUtxos = buildList {
                val arr = root.optJSONArray("spendableUtxos") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val src = o.optString("s", "").trim()
                    val owner = o.optString("a", "").trim()
                    if (src.isBlank() || owner.isBlank()) continue
                    val chain = runCatching { HdChainType.valueOf(o.optString("c", "EXTERNAL")) }
                        .getOrDefault(HdChainType.EXTERNAL)
                    val lockKind = runCatching { SpendableLockEncodingKind.valueOf(o.optString("lk", "NONE")) }
                        .getOrDefault(SpendableLockEncodingKind.NONE)
                    add(
                        SpendableUtxoInputSpec(
                            sourceIdHex = src,
                            outputIndex = o.optInt("o", 0),
                            isBlockReward = o.optBoolean("r", false),
                            ownerAddress = owner,
                            chainType = chain,
                            keyIndex = o.optInt("i", 0),
                            coinAtoms = o.optString("ca", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            tokenId = o.optString("tid", "").trim().takeIf { it.isNotEmpty() },
                            tokenAtoms = o.optString("ta", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            lockKind = lockKind,
                            lockValue = o.optLong("lv", 0L),
                            isUntransferredIssueNft = o.optBoolean("inft", false)
                        )
                    )
                }
            }

            val delegations = buildList {
                val arr = root.optJSONArray("delegations") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    add(
                        WalletDelegationPosition(
                            delegationId = id,
                            poolId = o.optString("pool", "").trim(),
                            spendDestination = o.optString("dest", "").trim(),
                            balanceAtoms = o.optString("bal", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            nextNonce = o.optLong("nonce", 0L),
                            creationBlockHeight = if (o.has("cbh")) o.optLong("cbh", -1L).takeIf { it >= 0L } else null,
                            discoveredAtAddress = o.optString("disc", "").trim()
                        )
                    )
                }
            }

            val unbondingLocks = buildList {
                val arr = root.optJSONArray("unbondingLocks") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val tx = o.optString("tx", "").trim()
                    if (tx.isBlank()) continue
                    val lt = runCatching { MintlayerLockType.valueOf(o.optString("lt", "FOR_BLOCK_COUNT")) }
                        .getOrDefault(MintlayerLockType.FOR_BLOCK_COUNT)
                    if (lt == MintlayerLockType.POOL_STAKER_LOCK) continue
                    val ok = runCatching { UnbondingLockOriginKind.valueOf(o.optString("ok", "MATURITY_LOCK")) }
                        .getOrDefault(UnbondingLockOriginKind.MATURITY_LOCK)
                    add(
                        WalletUnbondingLockPosition(
                            sourceTxId = tx,
                            outputIndex = o.optInt("idx", 0),
                            destinationAddress = o.optString("dest", "").trim(),
                            amountAtoms = o.optString("amt", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            lockType = lt,
                            lockValue = o.optLong("lv", 0L),
                            remainingBlocksEstimate = if (o.has("rem")) o.optLong("rem", -1L).takeIf { it >= 0L } else null,
                            fundingBlockHeight = if (o.has("fbh")) o.optLong("fbh", -1L).takeIf { it >= 0L } else null,
                            fundingBlockTimestampSec = if (o.has("fts")) o.optLong("fts", -1L).takeIf { it > 0L } else null,
                            originKind = ok,
                            originPoolId = o.optString("pid", "").trim(),
                            originDelegationId = o.optString("did", "").trim(),
                            isPendingMempool = o.optBoolean("mp", false),
                            metadataResolved = o.optBoolean("mr", false)
                        )
                    )
                }
            }

            val dexLockedOrders = buildList {
                val arr = root.optJSONArray("dexLockedOrders") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    add(
                        WalletDexLockedOrder(
                            orderId = id,
                            concludeDestination = o.optString("dest", "").trim(),
                            lockedMlAtoms = o.optString("ml", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            giveSymbol = o.optString("gs", "ML"),
                            askSymbol = o.optString("as", "ML"),
                            giveTokenId = o.optString("gtid", "").trim().takeIf { it.isNotEmpty() },
                            askTokenId = o.optString("atid", "").trim().takeIf { it.isNotEmpty() },
                            giveDecimals = o.optInt("gd", 11),
                            askDecimals = o.optInt("ad", 11),
                            initiallyGivenAtoms = o.optString("ig", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            initiallyAskedAtoms = o.optString("ia", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            remainingGiveAtoms = o.optString("rg", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            remainingAskAtoms = o.optString("ra", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            nextNonce = o.optLong("nonce", 0L),
                            isFrozen = o.optBoolean("frz", false)
                        )
                    )
                }
            }

            val htlcPositions = buildList {
                val arr = root.optJSONArray("htlcPositions") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val tx = o.optString("tx", "").trim()
                    if (tx.isBlank()) continue
                    val rlk = runCatching {
                        SpendableLockEncodingKind.valueOf(o.optString("rlk", "FOR_BLOCK_COUNT"))
                    }.getOrDefault(SpendableLockEncodingKind.FOR_BLOCK_COUNT)
                    add(
                        WalletHtlcPosition(
                            sourceTxId = tx,
                            outputIndex = o.optInt("idx", 0),
                            amountAtoms = o.optString("amt", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            tokenId = o.optString("tid", "").trim().takeIf { it.isNotEmpty() },
                            assetSymbol = o.optString("sym", "ML"),
                            decimals = o.optInt("dec", 11),
                            secretHashHex = o.optString("sh", ""),
                            spendAddress = o.optString("sp", ""),
                            refundAddress = o.optString("rf", ""),
                            refundTimelockBlocks = if (o.has("tl") && !o.isNull("tl")) {
                                o.optLong("tl", -1L).takeIf { it > 0L }
                            } else null,
                            remainingBlocksEstimate = if (o.has("rem")) o.optLong("rem", -1L).takeIf { it >= 0L } else null,
                            canUserClaim = o.optBoolean("cc", false),
                            canUserRefund = o.optBoolean("cr", false),
                            refundLockKind = rlk,
                            fundingBlockHeight = if (o.has("fbh")) o.optLong("fbh", -1L).takeIf { it >= 0L } else null
                        )
                    )
                }
            }

            val tokenHoldings = buildList {
                val arr = root.optJSONArray("tokenHoldings") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    add(
                        WalletAssetHolding(
                            tokenId = id,
                            symbol = o.optString("sym", ""),
                            decimals = o.optInt("dec", 11),
                            spendableAtoms = o.optString("sp", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            lockedAtoms = o.optString("lk", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            isNft = o.optBoolean("nft", false),
                            iconUrl = o.optString("icon", ""),
                            nftName = o.optString("nn", ""),
                            nftDescription = o.optString("nd", "")
                        )
                    )
                }
            }

            val mergedTxIds = buildList {
                val arr = root.optJSONArray("mergedTransactionIds") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i, "").trim()
                    if (id.isNotEmpty()) add(id)
                }
            }

            val syncedAtMs = root.optLong("syncedAtMs", 0L)
            val isCompleteGapVerified = root.optBoolean("isCompleteGapVerified", true)
            NonCustodialWalletSnapshot(
                primaryReceiveAddress = primaryAddr,
                nextUnusedReceiveAddress = root.optString("nextUnusedReceiveAddress", primaryAddr),
                nextUnusedReceiveIndex = root.optInt("nextUnusedReceiveIndex", 0),
                nextUnusedChangeAddress = root.optString("nextUnusedChangeAddress", primaryAddr),
                nextUnusedChangeIndex = root.optInt("nextUnusedChangeIndex", 0),
                chainTipHeight = root.optLong("chainTipHeight", 0L),
                spendableMlAtoms = root.optString("spendableMlAtoms", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                stakedMlAtoms = root.optString("stakedMlAtoms", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                unbondingLockedMlAtoms = root.optString("unbondingLockedMlAtoms", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                dexLockedMlAtoms = root.optString("dexLockedMlAtoms", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                derivedAddresses = derivedAddresses,
                spendableUtxos = spendableUtxos,
                delegations = delegations,
                unbondingLocks = unbondingLocks,
                dexLockedOrders = dexLockedOrders,
                htlcPositions = htlcPositions,
                tokenHoldings = tokenHoldings,
                mergedTransactionIds = mergedTxIds,
                syncedAtMs = syncedAtMs,
                transientErrorCount = root.optInt("transientErrorCount", 0),
                isCompleteGapVerified = isCompleteGapVerified,
                lastFullGapAuditAtMs = root.optLong("lastFullGapAuditAtMs", if (isCompleteGapVerified) syncedAtMs else 0L),
                hasTruncatedApiListing = root.optBoolean("hasTruncatedApiListing", false)
            )
        }.getOrNull()
    }

    // =========================================================================
    // BITCOIN WALLET SNAPSHOT CACHE
    // =========================================================================

    fun saveBtcSnapshot(context: Context, accountId: String, snapshot: BitcoinWalletSnapshot) {
        runCatching {
            val root = JSONObject().apply {
                put("primarySegwitAddress", snapshot.primarySegwitAddress)
                put("primaryNestedSegwitAddress", snapshot.primaryNestedSegwitAddress)
                put("primarySegwitPubKeyHex", snapshot.primarySegwitPubKeyHex)
                put("nextUnusedSegwitReceiveAddress", snapshot.nextUnusedSegwitReceiveAddress)
                put("nextUnusedSegwitReceiveIndex", snapshot.nextUnusedSegwitReceiveIndex)
                put("nextUnusedNestedSegwitReceiveAddress", snapshot.nextUnusedNestedSegwitReceiveAddress)
                put("nextUnusedNestedSegwitReceiveIndex", snapshot.nextUnusedNestedSegwitReceiveIndex)
                put("nextUnusedSegwitChangeAddress", snapshot.nextUnusedSegwitChangeAddress)
                put("nextUnusedSegwitChangeIndex", snapshot.nextUnusedSegwitChangeIndex)
                put("confirmedSats", snapshot.confirmedSats)
                put("unconfirmedDeltaSats", snapshot.unconfirmedDeltaSats)
                put("chainTipHeight", snapshot.chainTipHeight)
                put("btcSpotPriceUsd", snapshot.btcSpotPriceUsd)
                put("syncedAtMs", snapshot.syncedAtMs)
                put("fees", JSONObject().apply {
                    put("f", snapshot.recommendedFees.fastestFeeSatPerVb)
                    put("h", snapshot.recommendedFees.halfHourFeeSatPerVb)
                    put("hr", snapshot.recommendedFees.hourFeeSatPerVb)
                    put("e", snapshot.recommendedFees.economyFeeSatPerVb)
                    put("m", snapshot.recommendedFees.minimumFeeSatPerVb)
                })
                put("derivedAddresses", JSONArray().apply {
                    snapshot.derivedAddresses.filter { it.isUsed || it.index == 0 }.forEach { a ->
                        put(JSONObject().apply {
                            put("a", a.address)
                            put("at", a.addressType.name)
                            put("c", a.chainType.name)
                            put("i", a.index)
                            put("cs", a.confirmedSats)
                            put("us", a.unconfirmedDeltaSats)
                            put("tc", a.txCount)
                        })
                    }
                })
                put("spendableUtxos", JSONArray().apply {
                    snapshot.spendableUtxos.forEach { u ->
                        put(JSONObject().apply {
                            put("tx", u.txid)
                            put("v", u.vout)
                            put("s", u.valueSats)
                            put("a", u.address)
                            put("at", u.addressType.name)
                            put("c", u.chainType.name)
                            put("i", u.keyIndex)
                            put("cf", u.confirmed)
                        })
                    }
                })
            }
            prefs(context).edit()
                .putString("$KEY_BTC_SNAP_PREFIX${safeAccountKey(accountId)}", root.toString())
                .apply()
        }
    }

    fun loadBtcSnapshot(context: Context, accountId: String): BitcoinWalletSnapshot? {
        return runCatching {
            val raw = prefs(context).getString("$KEY_BTC_SNAP_PREFIX${safeAccountKey(accountId)}", null)
                ?.takeIf { it.isNotBlank() } ?: return null
            val root = JSONObject(raw)
            val primarySegwit = root.optString("primarySegwitAddress", "").trim()
            if (primarySegwit.isBlank()) return null

            val feesObj = root.optJSONObject("fees")
            val fees = BitcoinFeeRecommendations(
                fastestFeeSatPerVb = feesObj?.optInt("f", 18) ?: 18,
                halfHourFeeSatPerVb = feesObj?.optInt("h", 12) ?: 12,
                hourFeeSatPerVb = feesObj?.optInt("hr", 8) ?: 8,
                economyFeeSatPerVb = feesObj?.optInt("e", 4) ?: 4,
                minimumFeeSatPerVb = feesObj?.optInt("m", 1) ?: 1,
                isLiveEstimate = false
            )

            val derived = buildList {
                val arr = root.optJSONArray("derivedAddresses") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val addr = o.optString("a", "").trim()
                    if (addr.isBlank()) continue
                    val at = runCatching { BitcoinAddressType.valueOf(o.optString("at", "NATIVE_SEGWIT_BIP84")) }
                        .getOrDefault(BitcoinAddressType.NATIVE_SEGWIT_BIP84)
                    val c = runCatching { HdChainType.valueOf(o.optString("c", "EXTERNAL")) }
                        .getOrDefault(HdChainType.EXTERNAL)
                    add(
                        DerivedBtcAddressState(
                            address = addr,
                            addressType = at,
                            chainType = c,
                            index = o.optInt("i", 0),
                            confirmedSats = o.optLong("cs", 0L),
                            unconfirmedDeltaSats = o.optLong("us", 0L),
                            txCount = o.optInt("tc", 0)
                        )
                    )
                }
            }

            val utxos = buildList {
                val arr = root.optJSONArray("spendableUtxos") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val tx = o.optString("tx", "").trim()
                    if (tx.isBlank()) continue
                    val at = runCatching { BitcoinAddressType.valueOf(o.optString("at", "NATIVE_SEGWIT_BIP84")) }
                        .getOrDefault(BitcoinAddressType.NATIVE_SEGWIT_BIP84)
                    val c = runCatching { HdChainType.valueOf(o.optString("c", "EXTERNAL")) }
                        .getOrDefault(HdChainType.EXTERNAL)
                    add(
                        BitcoinUtxoInputSpec(
                            txid = tx,
                            vout = o.optInt("v", 0),
                            valueSats = o.optLong("s", 0L),
                            address = o.optString("a", ""),
                            addressType = at,
                            chainType = c,
                            keyIndex = o.optInt("i", 0),
                            confirmed = o.optBoolean("cf", true)
                        )
                    )
                }
            }

            BitcoinWalletSnapshot(
                primarySegwitAddress = primarySegwit,
                primaryNestedSegwitAddress = root.optString("primaryNestedSegwitAddress", ""),
                primarySegwitPubKeyHex = root.optString("primarySegwitPubKeyHex", ""),
                nextUnusedSegwitReceiveAddress = root.optString("nextUnusedSegwitReceiveAddress", primarySegwit),
                nextUnusedSegwitReceiveIndex = root.optInt("nextUnusedSegwitReceiveIndex", 0),
                nextUnusedNestedSegwitReceiveAddress = root.optString("nextUnusedNestedSegwitReceiveAddress", ""),
                nextUnusedNestedSegwitReceiveIndex = root.optInt("nextUnusedNestedSegwitReceiveIndex", 0),
                nextUnusedSegwitChangeAddress = root.optString("nextUnusedSegwitChangeAddress", primarySegwit),
                nextUnusedSegwitChangeIndex = root.optInt("nextUnusedSegwitChangeIndex", 0),
                confirmedSats = root.optLong("confirmedSats", 0L),
                unconfirmedDeltaSats = root.optLong("unconfirmedDeltaSats", 0L),
                chainTipHeight = root.optLong("chainTipHeight", 0L),
                btcSpotPriceUsd = root.optDouble("btcSpotPriceUsd", 0.0),
                recommendedFees = fees,
                derivedAddresses = derived,
                spendableUtxos = utxos,
                transactions = emptyList(),
                syncedAtMs = root.optLong("syncedAtMs", 0L)
            )
        }.getOrNull()
    }

    // =========================================================================
    // MERGED TRANSACTION HISTORY CACHE (TOP 60)
    // =========================================================================

    fun saveTxHistory(context: Context, accountId: String, records: List<TransactionDetailRecord>) {
        runCatching {
            val arr = JSONArray()
            records.take(60).forEach { r ->
                arr.put(JSONObject().apply {
                    put("id", r.txId)
                    put("st", r.status.name)
                    put("cf", r.confirmations)
                    r.blockHeight?.let { put("bh", it) }
                    r.blockId?.let { put("bid", it) }
                    put("ts", r.timestampMs)
                    put("act", r.actionType.name)
                    put("ml", r.netMlDeltaAtoms.toString())
                    put("fee", r.feeAtoms.toString())
                    put("cp", r.counterpartyPrimary)
                    put("memo", r.memoOrNote)
                    put("sym", r.assetSymbol)
                    put("bs", r.btcNetSats)
                    put("bf", r.btcFeeSats)
                    // P2-3: Preserve structured metadata across cold restarts so pending BTC RBF
                    // controls, input-overlap pruning, token deltas, staking, and DEX labels survive.
                    if (r.tokenDeltas.isNotEmpty()) {
                        put("td", JSONArray().apply {
                            r.tokenDeltas.forEach { d ->
                                put(JSONObject().apply {
                                    put("tid", d.tokenId)
                                    put("sym", d.symbol)
                                    put("dec", d.decimals)
                                    put("net", d.netAtoms.toString())
                                })
                            }
                        })
                    }
                    if (r.inputs.isNotEmpty()) {
                        put("ins", JSONArray().apply {
                            r.inputs.forEach { inp ->
                                put(JSONObject().apply {
                                    put("i", inp.index)
                                    put("t", inp.inputType)
                                    put("op", inp.sourceOutpoint)
                                    put("a", inp.address)
                                    put("own", inp.isOwnDerivedAddress)
                                    inp.derivedPathLabel?.let { put("p", it) }
                                    put("c", inp.coinAtoms.toString())
                                    inp.tokenId?.let { put("tid", it) }
                                    inp.tokenSymbol?.let { put("tsym", it) }
                                    if (inp.tokenAtoms != BigInteger.ZERO) put("ta", inp.tokenAtoms.toString())
                                    inp.delegationId?.let { put("did", it) }
                                    inp.orderId?.let { put("oid", it) }
                                    put("csym", inp.coinSymbol)
                                    put("cdec", inp.coinDecimals)
                                    put("stx", inp.sourceTxId)
                                    put("sv", inp.sourceVout)
                                    put("seq", inp.sequence)
                                })
                            }
                        })
                    }
                    if (r.outputs.isNotEmpty()) {
                        put("outs", JSONArray().apply {
                            r.outputs.forEach { out ->
                                put(JSONObject().apply {
                                    put("i", out.index)
                                    put("t", out.outputType)
                                    put("a", out.address)
                                    put("own", out.isOwnDerivedAddress)
                                    out.derivedPathLabel?.let { put("p", it) }
                                    put("c", out.coinAtoms.toString())
                                    out.tokenId?.let { put("tid", it) }
                                    out.tokenSymbol?.let { put("tsym", it) }
                                    if (out.tokenAtoms != BigInteger.ZERO) put("ta", out.tokenAtoms.toString())
                                    out.poolId?.let { put("pid", it) }
                                    out.delegationId?.let { put("did", it) }
                                    out.orderId?.let { put("oid", it) }
                                    out.lockSummary?.let { put("lk", it) }
                                    put("csym", out.coinSymbol)
                                    put("cdec", out.coinDecimals)
                                    put("stx", out.sourceTxId)
                                    put("sv", out.sourceVout)
                                    put("seq", out.sequence)
                                })
                            }
                        })
                    }
                    r.stakingMeta?.let { sm ->
                        put("sm", JSONObject().apply {
                            put("pid", sm.poolId)
                            put("did", sm.delegationId)
                            put("act", sm.actionSummary)
                            put("mat", sm.maturityLockNote)
                        })
                    }
                    r.dexMeta?.let { dm ->
                        put("dm", JSONObject().apply {
                            put("oid", dm.orderId)
                            put("act", dm.actionSummary)
                            put("give", dm.giveAssetLabel)
                            put("ask", dm.askAssetLabel)
                        })
                    }
                    r.btcRbfMeta?.let { rbf ->
                        put("rbf", JSONObject().apply {
                            put("sig", rbf.isRbfSignaled)
                            put("vs", rbf.vsizeBytes)
                            put("fr", if (rbf.feeRateSatPerVb.isFinite()) rbf.feeRateSatPerVb else 0.0)
                            put("own", rbf.allInputsOwn)
                            put("can", rbf.canRbfBump)
                        })
                    }
                })
            }
            prefs(context).edit()
                .putString("$KEY_TX_HIST_PREFIX${safeAccountKey(accountId)}", arr.toString())
                .apply()
        }
    }

    fun loadTxHistory(context: Context, accountId: String): List<TransactionDetailRecord> {
        return runCatching {
            val raw = prefs(context).getString("$KEY_TX_HIST_PREFIX${safeAccountKey(accountId)}", null)
                ?.takeIf { it.isNotBlank() } ?: return emptyList()
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val txId = o.optString("id", "").trim()
                    if (txId.isBlank()) continue
                    val st = runCatching { WalletTxConfirmationStatus.valueOf(o.optString("st", "CONFIRMED")) }
                        .getOrDefault(WalletTxConfirmationStatus.CONFIRMED)
                    val act = runCatching { WalletTxActionType.valueOf(o.optString("act", "ON_CHAIN_CONTRACT")) }
                        .getOrDefault(WalletTxActionType.ON_CHAIN_CONTRACT)
                    val tokenDeltas = buildList {
                        val tdArr = o.optJSONArray("td")
                        if (tdArr != null) {
                            for (j in 0 until tdArr.length()) {
                                val d = tdArr.optJSONObject(j) ?: continue
                                add(
                                    WalletTxTokenDelta(
                                        tokenId = d.optString("tid", ""),
                                        symbol = d.optString("sym", ""),
                                        decimals = d.optInt("dec", 11),
                                        netAtoms = d.optString("net", "0").toBigIntegerOrNull() ?: BigInteger.ZERO
                                    )
                                )
                            }
                        }
                    }
                    val inputs = buildList {
                        val insArr = o.optJSONArray("ins")
                        if (insArr != null) {
                            for (j in 0 until insArr.length()) {
                                val inp = insArr.optJSONObject(j) ?: continue
                                add(
                                    DecodedTxInputItem(
                                        index = inp.optInt("i", j),
                                        inputType = inp.optString("t", ""),
                                        sourceOutpoint = inp.optString("op", ""),
                                        address = inp.optString("a", ""),
                                        isOwnDerivedAddress = inp.optBoolean("own", false),
                                        derivedPathLabel = inp.optString("p", "").takeIf { it.isNotBlank() },
                                        coinAtoms = inp.optString("c", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                                        tokenId = inp.optString("tid", "").takeIf { it.isNotBlank() },
                                        tokenSymbol = inp.optString("tsym", "").takeIf { it.isNotBlank() },
                                        tokenAtoms = inp.optString("ta", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                                        delegationId = inp.optString("did", "").takeIf { it.isNotBlank() },
                                        orderId = inp.optString("oid", "").takeIf { it.isNotBlank() },
                                        coinSymbol = inp.optString("csym", "ML"),
                                        coinDecimals = inp.optInt("cdec", 11),
                                        sourceTxId = inp.optString("stx", ""),
                                        sourceVout = inp.optInt("sv", -1),
                                        sequence = inp.optLong("seq", 0xFFFFFFFFL)
                                    )
                                )
                            }
                        }
                    }
                    val outputs = buildList {
                        val outsArr = o.optJSONArray("outs")
                        if (outsArr != null) {
                            for (j in 0 until outsArr.length()) {
                                val out = outsArr.optJSONObject(j) ?: continue
                                add(
                                    DecodedTxOutputItem(
                                        index = out.optInt("i", j),
                                        outputType = out.optString("t", ""),
                                        address = out.optString("a", ""),
                                        isOwnDerivedAddress = out.optBoolean("own", false),
                                        derivedPathLabel = out.optString("p", "").takeIf { it.isNotBlank() },
                                        coinAtoms = out.optString("c", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                                        tokenId = out.optString("tid", "").takeIf { it.isNotBlank() },
                                        tokenSymbol = out.optString("tsym", "").takeIf { it.isNotBlank() },
                                        tokenAtoms = out.optString("ta", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                                        poolId = out.optString("pid", "").takeIf { it.isNotBlank() },
                                        delegationId = out.optString("did", "").takeIf { it.isNotBlank() },
                                        orderId = out.optString("oid", "").takeIf { it.isNotBlank() },
                                        lockSummary = out.optString("lk", "").takeIf { it.isNotBlank() },
                                        coinSymbol = out.optString("csym", "ML"),
                                        coinDecimals = out.optInt("cdec", 11),
                                        sourceTxId = out.optString("stx", ""),
                                        sourceVout = out.optInt("sv", -1),
                                        sequence = out.optLong("seq", 0xFFFFFFFFL)
                                    )
                                )
                            }
                        }
                    }
                    val stakingMeta = o.optJSONObject("sm")?.let { sm ->
                        DecodedStakingTxMeta(
                            poolId = sm.optString("pid", ""),
                            delegationId = sm.optString("did", ""),
                            actionSummary = sm.optString("act", ""),
                            maturityLockNote = sm.optString("mat", "")
                        )
                    }
                    val dexMeta = o.optJSONObject("dm")?.let { dm ->
                        DecodedDexTxMeta(
                            orderId = dm.optString("oid", ""),
                            actionSummary = dm.optString("act", ""),
                            giveAssetLabel = dm.optString("give", ""),
                            askAssetLabel = dm.optString("ask", "")
                        )
                    }
                    val btcRbfMeta = o.optJSONObject("rbf")?.let { rbf ->
                        BtcRbfMetadata(
                            isRbfSignaled = rbf.optBoolean("sig", false),
                            vsizeBytes = rbf.optLong("vs", 0L),
                            feeRateSatPerVb = rbf.optDouble("fr", 0.0).takeIf { it.isFinite() } ?: 0.0,
                            allInputsOwn = rbf.optBoolean("own", false),
                            canRbfBump = rbf.optBoolean("can", false)
                        )
                    }
                    add(
                        TransactionDetailRecord(
                            txId = txId,
                            status = st,
                            confirmations = o.optLong("cf", 0L),
                            blockHeight = if (o.has("bh")) o.optLong("bh", -1L).takeIf { it >= 0L } else null,
                            blockId = o.optString("bid", "").trim().takeIf { it.isNotEmpty() },
                            timestampMs = o.optLong("ts", 0L),
                            actionType = act,
                            netMlDeltaAtoms = o.optString("ml", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            feeAtoms = o.optString("fee", "0").toBigIntegerOrNull() ?: BigInteger.ZERO,
                            counterpartyPrimary = o.optString("cp", ""),
                            tokenDeltas = tokenDeltas,
                            inputs = inputs,
                            outputs = outputs,
                            stakingMeta = stakingMeta,
                            dexMeta = dexMeta,
                            memoOrNote = o.optString("memo", ""),
                            assetSymbol = o.optString("sym", "ML"),
                            btcNetSats = o.optLong("bs", 0L),
                            btcFeeSats = o.optLong("bf", 0L),
                            btcRbfMeta = btcRbfMeta
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    // =========================================================================
    // STAKING POOL DIRECTORY CACHE
    // =========================================================================

    fun saveStakingPoolsCache(context: Context, pools: List<StakingPoolLeaderboardEntry>) {
        if (pools.isEmpty()) return
        runCatching {
            val arr = JSONArray()
            pools.take(600).forEach { p ->
                arr.put(JSONObject().apply {
                    put("r", p.rank)
                    put("id", p.poolId)
                    put("n", p.poolName)
                    put("op", p.operatorAddress)
                    put("ts", p.totalStakedMl)
                    put("pl", p.operatorPledgeMl)
                    put("m", p.marginPercent)
                    put("apy", p.effectiveApyPercent)
                    put("sat", p.saturationPercent)
                    p.delegatorCount?.let { put("dc", it) }
                    put("st", p.statusLabel)
                    put("cb", p.costPerBlockMl)
                    put("db", p.delegatedBalanceMl)
                    put("vrf", p.vrfPublicKey)
                    put("dec", p.decommissionDestination)
                    put("isd", p.isDecommissioned)
                    if (p.isDecommissioned) {
                        put("dconf", true)
                    }
                })
            }
            prefs(context).edit().putString(KEY_STAKING_POOLS, arr.toString()).apply()
        }
    }

    fun loadStakingPoolsCache(context: Context): List<StakingPoolLeaderboardEntry> {
        return runCatching {
            val raw = prefs(context).getString(KEY_STAKING_POOLS, null)
                ?.takeIf { it.isNotBlank() } ?: return emptyList()
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isBlank()) continue
                    val isDecomm = o.optBoolean("isd", false)
                    // Drop any legacy unverified decommissioned cache entries from <= v2.0.8 so they never flash on startup.
                    if (isDecomm && !o.optBoolean("dconf", false)) continue
                    add(
                        StakingPoolLeaderboardEntry(
                            rank = o.optInt("r", i + 1),
                            poolId = id,
                            poolName = o.optString("n", "Mainnet Staking Pool #${i + 1}"),
                            operatorAddress = o.optString("op", ""),
                            totalStakedMl = o.optDouble("ts", 0.0),
                            operatorPledgeMl = o.optDouble("pl", 40_000.0),
                            marginPercent = o.optDouble("m", 0.0),
                            effectiveApyPercent = o.optDouble("apy", 0.0),
                            saturationPercent = o.optDouble("sat", 0.0),
                            delegatorCount = if (o.has("dc")) o.optInt("dc", -1).takeIf { it >= 0 } else null,
                            statusLabel = o.optString("st", "ACTIVE"),
                            costPerBlockMl = o.optDouble("cb", 0.0),
                            delegatedBalanceMl = o.optDouble("db", 0.0),
                            vrfPublicKey = o.optString("vrf", ""),
                            decommissionDestination = o.optString("dec", ""),
                            isDecommissioned = isDecomm
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun removeAccountCache(context: Context, accountId: String) {
        val k = safeAccountKey(accountId)
        runCatching {
            prefs(context).edit()
                .remove("$KEY_ML_SNAP_PREFIX$k")
                .remove("$KEY_BTC_SNAP_PREFIX$k")
                .remove("$KEY_TX_HIST_PREFIX$k")
                .apply()
        }
    }

    fun clearAllWalletCaches(context: Context) {
        runCatching {
            val p = prefs(context)
            val editor = p.edit()
            p.all.keys.forEach { key ->
                if (key.startsWith(KEY_ML_SNAP_PREFIX) ||
                    key.startsWith(KEY_BTC_SNAP_PREFIX) ||
                    key.startsWith(KEY_TX_HIST_PREFIX)
                ) {
                    editor.remove(key)
                }
            }
            editor.apply()
        }
    }
}
