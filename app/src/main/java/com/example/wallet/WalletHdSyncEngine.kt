package com.example.wallet

import com.example.data.model.MintlayerNetwork
import com.example.data.remote.AddressOrdersFetchStatus
import com.example.data.remote.AddressOrdersPageResult
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerOutpoint
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.ParsedApiListingResult
import com.example.data.remote.PreviousAddressSyncHint
import com.example.data.remote.UtxoReconciliationStatus
import com.example.util.optCleanString
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class WalletIndexerTransientException(
    val httpStatus: Int,
    message: String
) : IOException(message)

data class DerivedHdAddressState(
    val address: String,
    val chainType: HdChainType,
    val index: Int,
    val liquidAtoms: BigInteger = BigInteger.ZERO,
    val lockedAtoms: BigInteger = BigInteger.ZERO,
    val txHistoryIds: List<String> = emptyList()
) {
    val shortPath: String get() = "${chainType.pathBranch}/$index"
    val fullPath: String get() = "m/44'/19788'/0'/${chainType.pathBranch}/$index"
    val isUsed: Boolean
        get() = txHistoryIds.isNotEmpty() || liquidAtoms > BigInteger.ZERO || lockedAtoms > BigInteger.ZERO
}

data class WalletDelegationPosition(
    val delegationId: String,
    val poolId: String,
    val spendDestination: String,
    val balanceAtoms: BigInteger,
    val nextNonce: Long = 0L,
    val creationBlockHeight: Long? = null,
    val discoveredAtAddress: String = ""
) {
    val balanceMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(balanceAtoms)
}

enum class UnbondingLockOriginKind(val badgeLabel: String) {
    POOL_DECOMMISSION("POOL UNBONDING"),
    DELEGATION_UNBOND("DELEGATION UNSTAKING"),
    MATURITY_LOCK("MATURITY LOCK")
}

const val MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC: Double = 120.0

/**
 * Multi-day block-based unbonding countdowns (~7,200 blocks / ~10 days) must be anchored to the
 * consensus target block interval (120s/block on Mainnet) rather than short-term observed block
 * streaks, because PoS difficulty retargeting mean-reverts toward target over thousands of blocks.
 */
fun resolveProtocolCountdownBlockTimeSec(targetBlockTimeSec: Int?): Double {
    val candidate = targetBlockTimeSec?.toDouble() ?: return MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC
    return if (candidate.isFinite() && candidate in 30.0..600.0) {
        candidate
    } else {
        MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC
    }
}

data class WalletUnbondingLockPosition(
    val sourceTxId: String,
    val outputIndex: Int,
    val destinationAddress: String,
    val amountAtoms: BigInteger,
    val lockType: MintlayerLockType,
    val lockValue: Long,
    val remainingBlocksEstimate: Long? = null,
    val fundingBlockHeight: Long? = null,
    val fundingBlockTimestampSec: Long? = null,
    val originKind: UnbondingLockOriginKind = UnbondingLockOriginKind.MATURITY_LOCK,
    val originPoolId: String = "",
    val originDelegationId: String = "",
    val isPendingMempool: Boolean = false,
    val metadataResolved: Boolean = false
) {
    val amountMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(amountAtoms)

    val totalLockBlocks: Long?
        get() = when (lockType) {
            MintlayerLockType.FOR_BLOCK_COUNT -> lockValue.takeIf { it > 0L } ?: 7_200L
            else -> null
        }

    val unlockBlockHeight: Long?
        get() = when (lockType) {
            MintlayerLockType.UNTIL_HEIGHT -> lockValue.takeIf { it > 0L }
            MintlayerLockType.FOR_BLOCK_COUNT -> {
                val total = totalLockBlocks ?: return null
                fundingBlockHeight?.takeIf { it >= 0L }?.let { it + total }
            }
            else -> null
        }

    fun withLiveChainHeight(chainTipHeight: Long): WalletUnbondingLockPosition {
        if (chainTipHeight <= 0L || isPendingMempool) return this
        val targetUnlockHeight = unlockBlockHeight ?: return this
        val liveRem = (targetUnlockHeight - chainTipHeight).coerceAtLeast(0L)
        return if (remainingBlocksEstimate == liveRem) this else copy(remainingBlocksEstimate = liveRem)
    }

    fun isMatured(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isPendingMempool) return false
        return when (lockType) {
            MintlayerLockType.FOR_BLOCK_COUNT, MintlayerLockType.UNTIL_HEIGHT ->
                remainingBlocksEstimate?.let { it <= 0L } == true
            MintlayerLockType.UNTIL_TIME -> lockValue > 0L && (nowMs / 1000L) >= lockValue
            MintlayerLockType.FOR_SECONDS -> {
                val fts = fundingBlockTimestampSec
                fts != null && fts > 0L && lockValue > 0L && (nowMs / 1000L) >= (fts + lockValue)
            }
            else -> false
        }
    }

    fun remainingSecondsEstimate(
        nowMs: Long = System.currentTimeMillis(),
        blockTimeSec: Double = 120.0,
        elapsedSinceAnchorSec: Long = 0L
    ): Long? {
        val safeBlockSec = if (blockTimeSec.isFinite() && blockTimeSec in 30.0..600.0) blockTimeSec else 120.0
        val nowSec = nowMs / 1000L
        val clampedIntraBlock = if (isPendingMempool) {
            0L
        } else {
            elapsedSinceAnchorSec.coerceIn(0L, (safeBlockSec.toLong() - 1L).coerceAtLeast(0L))
        }
        return when (lockType) {
            MintlayerLockType.FOR_BLOCK_COUNT -> {
                val blocks = remainingBlocksEstimate ?: lockValue.takeIf { it > 0L } ?: 7_200L
                val safeBlocks = blocks.coerceAtLeast(0L)
                if (safeBlocks == 0L) 0L
                else ((safeBlocks * safeBlockSec).toLong() - clampedIntraBlock).coerceAtLeast(1L)
            }
            MintlayerLockType.UNTIL_HEIGHT -> {
                val blocks = remainingBlocksEstimate ?: return null
                val safeBlocks = blocks.coerceAtLeast(0L)
                if (safeBlocks == 0L) 0L
                else ((safeBlocks * safeBlockSec).toLong() - clampedIntraBlock).coerceAtLeast(1L)
            }
            MintlayerLockType.UNTIL_TIME -> {
                if (lockValue > 0L) (lockValue - nowSec).coerceAtLeast(0L) else null
            }
            MintlayerLockType.FOR_SECONDS -> {
                if (lockValue <= 0L) return null
                val fts = fundingBlockTimestampSec
                if (fts != null && fts > 0L) {
                    ((fts + lockValue) - nowSec).coerceAtLeast(0L)
                } else {
                    lockValue
                }
            }
            else -> null
        }
    }

    fun progressFraction(nowMs: Long = System.currentTimeMillis()): Float? {
        if (isMatured(nowMs)) return 1f
        if (isPendingMempool) return 0f
        return when (lockType) {
            MintlayerLockType.FOR_BLOCK_COUNT -> {
                val total = totalLockBlocks?.takeIf { it > 0L } ?: return null
                val rem = remainingBlocksEstimate?.coerceIn(0L, total) ?: return null
                ((total - rem).toFloat() / total.toFloat()).coerceIn(0f, 1f)
            }
            MintlayerLockType.FOR_SECONDS -> {
                val fts = fundingBlockTimestampSec?.takeIf { it > 0L } ?: return null
                val total = lockValue.takeIf { it > 0L } ?: return null
                val elapsed = ((nowMs / 1000L) - fts).coerceIn(0L, total)
                (elapsed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            }
            else -> null
        }
    }

    fun formattedEtaShort(
        nowMs: Long = System.currentTimeMillis(),
        blockTimeSec: Double = 120.0,
        elapsedSinceAnchorSec: Long = 0L
    ): String {
        if (isMatured(nowMs)) return "Matured"
        val remSec = remainingSecondsEstimate(nowMs, blockTimeSec, elapsedSinceAnchorSec)
            ?: return lockType.displayLabel
        if (remSec <= 0L) return "Matured"
        val days = remSec / 86_400L
        val hours = (remSec % 86_400L) / 3_600L
        val mins = (remSec % 3_600L) / 60L
        return when {
            days > 0L -> "~${days}d ${hours}h ${mins}m"
            hours > 0L -> "~${hours}h ${mins}m"
            mins > 0L -> "~${mins}m"
            else -> "<1m"
        }
    }

    fun estimatedUnlockDateLabel(
        nowMs: Long = System.currentTimeMillis(),
        blockTimeSec: Double = 120.0,
        elapsedSinceAnchorSec: Long = 0L,
        anchorMs: Long? = null
    ): String? {
        if (isMatured(nowMs) || isPendingMempool) return null
        val safeBlockSec = if (blockTimeSec.isFinite() && blockTimeSec in 30.0..600.0) blockTimeSec else 120.0
        val targetMs = if (anchorMs != null &&
            (lockType == MintlayerLockType.FOR_BLOCK_COUNT || lockType == MintlayerLockType.UNTIL_HEIGHT)
        ) {
            val blocks = when (lockType) {
                MintlayerLockType.FOR_BLOCK_COUNT -> remainingBlocksEstimate ?: lockValue.takeIf { it > 0L } ?: 7_200L
                MintlayerLockType.UNTIL_HEIGHT -> remainingBlocksEstimate ?: return null
                else -> return null
            }
            val safeBlocks = blocks.coerceAtLeast(0L)
            if (safeBlocks == 0L) return null
            val rawRemSec = (safeBlocks * safeBlockSec).toLong()
            anchorMs + rawRemSec * 1000L
        } else {
            val remSec = remainingSecondsEstimate(nowMs, safeBlockSec, elapsedSinceAnchorSec)
                ?.takeIf { it > 0L } ?: return null
            nowMs + remSec * 1000L
        }
        return "Est. ${java.text.SimpleDateFormat("MMM dd, HH:mm", java.util.Locale.US).format(java.util.Date(targetMs))}"
    }

    fun countdownLabel(
        nowMs: Long = System.currentTimeMillis(),
        blockTimeSec: Double = 120.0,
        elapsedSinceAnchorSec: Long = 0L
    ): String {
        val safeBlockSec = if (blockTimeSec.isFinite() && blockTimeSec in 30.0..600.0) blockTimeSec else 120.0
        val blocks = remainingBlocksEstimate ?: when (lockType) {
            MintlayerLockType.FOR_BLOCK_COUNT -> lockValue.takeIf { it > 0L } ?: 7_200L
            else -> null
        }
        if (isPendingMempool) {
            val total = totalLockBlocks
            return if (total != null) {
                "Pending confirmation (~${String.format(java.util.Locale.US, "%,d", total)} blocks)"
            } else {
                "Pending confirmation (${formattedEtaShort(nowMs = nowMs, blockTimeSec = safeBlockSec)})"
            }
        }
        return when {
            blocks != null && blocks > 0L -> {
                val clampedIntraBlock = elapsedSinceAnchorSec.coerceIn(0L, (safeBlockSec.toLong() - 1L).coerceAtLeast(0L))
                val totalSeconds = ((blocks * safeBlockSec).toLong() - clampedIntraBlock).coerceAtLeast(1L)
                val hours = totalSeconds / 3600.0
                val eta = when {
                    hours >= 24.0 -> "~${String.format(java.util.Locale.US, "%.1f", hours / 24.0)}d"
                    hours >= 1.0 -> "~${String.format(java.util.Locale.US, "%.1f", hours)}h"
                    totalSeconds >= 60L -> "~${totalSeconds / 60L}m"
                    else -> "<1m"
                }
                val blockUnit = if (blocks == 1L) "block" else "blocks"
                "~${String.format(java.util.Locale.US, "%,d", blocks)} $blockUnit ($eta)"
            }
            blocks != null && blocks <= 0L && (lockType == MintlayerLockType.FOR_BLOCK_COUNT || lockType == MintlayerLockType.UNTIL_HEIGHT) -> {
                "Matured (0 blocks remaining)"
            }
            lockType == MintlayerLockType.UNTIL_TIME && lockValue > 0L -> {
                val nowSec = nowMs / 1000L
                val remSec = (lockValue - nowSec).coerceAtLeast(0L)
                if (remSec == 0L) {
                    "Matured (Ready to spend)"
                } else {
                    val remHrs = remSec / 3600.0
                    when {
                        remHrs >= 24.0 -> "~${String.format(java.util.Locale.US, "%.1f", remHrs / 24.0)}d left"
                        remHrs >= 1.0 -> "~${String.format(java.util.Locale.US, "%.1f", remHrs)}h left"
                        remSec >= 60L -> "~${remSec / 60L}m left"
                        else -> "<1m left"
                    }
                }
            }
            lockType == MintlayerLockType.FOR_SECONDS && lockValue > 0L -> {
                val remSec = remainingSecondsEstimate(nowMs) ?: lockValue
                if (remSec <= 0L) {
                    "Matured (Ready to spend)"
                } else {
                    val remHrs = remSec / 3600.0
                    when {
                        remHrs >= 24.0 -> "~${String.format(java.util.Locale.US, "%.1f", remHrs / 24.0)}d left"
                        remHrs >= 1.0 -> "~${String.format(java.util.Locale.US, "%.1f", remHrs)}h left"
                        remSec >= 60L -> "~${remSec / 60L}m left"
                        else -> "<1m left"
                    }
                }
            }
            else -> lockType.displayLabel
        }
    }
}

data class WalletDexLockedOrder(
    val orderId: String,
    val concludeDestination: String,
    val lockedMlAtoms: BigInteger,
    val giveSymbol: String,
    val askSymbol: String,
    val giveTokenId: String? = null,
    val askTokenId: String? = null,
    val giveDecimals: Int = 11,
    val askDecimals: Int = 11,
    val initiallyGivenAtoms: BigInteger = lockedMlAtoms,
    val initiallyAskedAtoms: BigInteger = BigInteger.ZERO,
    val remainingGiveAtoms: BigInteger = lockedMlAtoms,
    val remainingAskAtoms: BigInteger = BigInteger.ZERO,
    val nextNonce: Long = 0L,
    val isFrozen: Boolean = false
) {
    val lockedMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(lockedMlAtoms)
    val fillPercent: Double
        get() = when {
            initiallyAskedAtoms > BigInteger.ZERO && remainingAskAtoms <= BigInteger.ZERO -> 100.0
            initiallyGivenAtoms > BigInteger.ZERO -> {
                val filled = (initiallyGivenAtoms - remainingGiveAtoms).max(BigInteger.ZERO)
                (BigDecimal(filled).divide(BigDecimal(initiallyGivenAtoms), 4, RoundingMode.HALF_UP).toDouble() * 100.0)
                    .coerceIn(0.0, 100.0)
            }
            else -> 0.0
        }
}

data class WalletHtlcPosition(
    val sourceTxId: String,
    val outputIndex: Int,
    val amountAtoms: BigInteger,
    val tokenId: String? = null,
    val assetSymbol: String = "ML",
    val decimals: Int = 11,
    val secretHashHex: String = "",
    val spendAddress: String = "",
    val refundAddress: String = "",
    val refundTimelockBlocks: Long? = null,
    val remainingBlocksEstimate: Long? = null,
    val canUserClaim: Boolean = false,
    val canUserRefund: Boolean = false,
    val refundLockKind: SpendableLockEncodingKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT,
    val fundingBlockHeight: Long? = null
) {
    val amountMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(amountAtoms)
    val lockValue: Long? get() = refundTimelockBlocks
}

data class WalletAssetHolding(
    val tokenId: String,
    val symbol: String,
    val decimals: Int,
    val spendableAtoms: BigInteger,
    val lockedAtoms: BigInteger = BigInteger.ZERO,
    val isNft: Boolean = false,
    val iconUrl: String = "",
    val nftName: String = "",
    val nftDescription: String = ""
) {
    val totalAtoms: BigInteger get() = spendableAtoms + lockedAtoms

    fun formatSpendable(): String = formatAtomsWithDecimals(spendableAtoms, decimals)
    fun formatTotal(): String = formatAtomsWithDecimals(totalAtoms, decimals)

    companion object {
        fun formatAtomsWithDecimals(atoms: BigInteger, decimals: Int): String {
            if (decimals <= 0) return atoms.toString()
            val clampedScale = decimals.coerceIn(0, 18)
            val divisor = BigDecimal.TEN.pow(clampedScale)
            val dec = BigDecimal(atoms).divide(divisor, clampedScale, RoundingMode.DOWN)
            return dec.stripTrailingZeros().toPlainString()
        }
    }
}

data class NonCustodialWalletSnapshot(
    val primaryReceiveAddress: String,
    val nextUnusedReceiveAddress: String,
    val nextUnusedReceiveIndex: Int,
    val nextUnusedChangeAddress: String,
    val nextUnusedChangeIndex: Int,
    val chainTipHeight: Long,
    val spendableMlAtoms: BigInteger,
    val stakedMlAtoms: BigInteger,
    val unbondingLockedMlAtoms: BigInteger,
    val dexLockedMlAtoms: BigInteger,
    val derivedAddresses: List<DerivedHdAddressState>,
    val spendableUtxos: List<SpendableUtxoInputSpec>,
    val delegations: List<WalletDelegationPosition>,
    val unbondingLocks: List<WalletUnbondingLockPosition> = emptyList(),
    val dexLockedOrders: List<WalletDexLockedOrder>,
    val htlcPositions: List<WalletHtlcPosition> = emptyList(),
    val tokenHoldings: List<WalletAssetHolding>,
    val mergedTransactionIds: List<String>,
    val syncedAtMs: Long = System.currentTimeMillis(),
    val transientErrorCount: Int = 0,
    val isCompleteGapVerified: Boolean = true,
    val lastFullGapAuditAtMs: Long = 0L,
    val hasTruncatedApiListing: Boolean = false
) {
    val totalControlledMlAtoms: BigInteger
        get() = spendableMlAtoms + stakedMlAtoms + unbondingLockedMlAtoms + dexLockedMlAtoms

    val spendableMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(spendableMlAtoms)
    val stakedMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(stakedMlAtoms)
    val unbondingLockedMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(unbondingLockedMlAtoms)
    val dexLockedMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(dexLockedMlAtoms)
    val totalControlledMl: Double get() = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalControlledMlAtoms)

    val ownAddressToPathMap: Map<String, String>
        get() = derivedAddresses.associate { it.address.lowercase() to it.shortPath }

    val ownAddressSetLower: Set<String>
        get() = derivedAddresses.mapTo(HashSet()) { it.address.lowercase() }
}

/**
 * Network data port for [WalletHdSyncEngine] so Mojito-parity 20-gap HD discovery
 * and atom-exact balance reconciliation can be unit-tested offline deterministically.
 */
interface WalletHdIndexerPort {
    suspend fun fetchChainTipHeight(): Long?
    suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport
    suspend fun reconcileAddressWithHint(
        address: String,
        previousHint: PreviousAddressSyncHint?
    ): AddressUtxoReconciliationReport = reconcileAddress(address)
    suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo>
    suspend fun fetchDelegations(address: String): JSONArray?
    suspend fun fetchDelegationsListing(address: String): ParsedApiListingResult? =
        fetchDelegations(address)?.let { ParsedApiListingResult(items = it, isTruncated = false) }
    suspend fun fetchDelegationDetail(delegationId: String): JSONObject? = null
    suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray?
    suspend fun fetchAddressOrdersPage(
        address: String,
        items: Int = 50,
        cursor: String? = null
    ): AddressOrdersPageResult? = null
    suspend fun fetchOrderDetail(orderId: String): JSONObject? = null
    suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> // symbol, decimals, iconUrl
    suspend fun fetchNftMetadata(nftId: String): JSONObject?
    suspend fun fetchTransactionDetailJson(txId: String): JSONObject? = null
    suspend fun fetchTransactionDetailWithFreshness(txId: String): Pair<JSONObject?, Boolean> =
        fetchTransactionDetailJson(txId) to false
    suspend fun fetchBlockHeightById(blockId: String): Long? = null
}

class ApiV2WalletHdIndexerPort(
    private val apiClient: MintlayerApiV2Client
) : WalletHdIndexerPort {
    override suspend fun fetchChainTipHeight(): Long? = apiClient.fetchChainTipHeight()
    override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
        apiClient.reconcileAddressAccounting(address)
    override suspend fun reconcileAddressWithHint(
        address: String,
        previousHint: PreviousAddressSyncHint?
    ): AddressUtxoReconciliationReport =
        apiClient.reconcileAddressAccountingWithHint(address, previousHint)
    override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> =
        apiClient.fetchSpendableUtxosForSigning(address)
    override suspend fun fetchDelegations(address: String): JSONArray? =
        apiClient.fetchAddressDelegationsJson(address)
    override suspend fun fetchDelegationsListing(address: String): ParsedApiListingResult? =
        apiClient.fetchAddressDelegationsListing(address)
    override suspend fun fetchDelegationDetail(delegationId: String): JSONObject? =
        apiClient.fetchDelegationDetailJson(delegationId)
    override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? =
        apiClient.fetchOpenOrdersJson(offset, items)
    override suspend fun fetchAddressOrdersPage(
        address: String,
        items: Int,
        cursor: String?
    ): AddressOrdersPageResult =
        apiClient.fetchAddressOrdersPage(address, items, cursor)
    override suspend fun fetchOrderDetail(orderId: String): JSONObject? =
        apiClient.fetchOrderDetailJson(orderId)
    override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> {
        val meta = apiClient.resolveTokenMetadata(tokenId)
        return Triple(meta.symbol, meta.numberOfDecimals, meta.iconUrl)
    }
    override suspend fun fetchNftMetadata(nftId: String): JSONObject? =
        apiClient.fetchNftMetadataJson(nftId)
    override suspend fun fetchTransactionDetailJson(txId: String): JSONObject? =
        apiClient.fetchTransactionDetailJson(txId)
    override suspend fun fetchTransactionDetailWithFreshness(txId: String): Pair<JSONObject?, Boolean> {
        val res = apiClient.fetchTransactionDetailFreshness(txId)
        return res.json to res.fromCache
    }
    override suspend fun fetchBlockHeightById(blockId: String): Long? =
        apiClient.fetchBlockHeightById(blockId)
}

data class FastPathSyncResult(
    val snapshot: NonCustodialWalletSnapshot,
    val verifiedReportsByLower: Map<String, AddressUtxoReconciliationReport>
)

/**
 * Mojito-parity HD wallet discovery engine (`m/44'/19788'/0'/{0,1}/i`) using a strict
 * 20-address gap limit on both external receiving and internal change branches,
 * aggregating atom-exact (`10^11` atoms = 1 ML) Spendable, Staked (`mdelg1`/`mpool1`),
 * Unbonding/Maturity-Locked, DEX-Locked (`mordr1`/HTLC), and MLS-01 Token/NFT balances.
 */
class WalletHdSyncEngine(
    private val cryptoEngine: MintlayerCryptoEngine = NativeMintlayerCryptoEngine,
    private val indexer: WalletHdIndexerPort,
    private val gapLimit: Int = DEFAULT_GAP_LIMIT,
    private val batchSize: Int = 6,
    private val maxIndicesPerBranch: Int = DEFAULT_MAX_INDICES_PER_BRANCH
) {
    /**
     * Stage 1 Bot-Speed Fast-Path Refresh (~0.4-0.8s, ~8-16 HTTP calls):
     * Queries `GET /api/v2/delegation/{id}` directly for active delegations and reconciles ONLY
     * `0/0`, currently funded/locked addresses, and the active receive/change frontiers so live
     * staked rewards and spendable balances appear immediately without walking 200+ cold addresses.
     */
    suspend fun refreshFastPath(
        accountPubKeyBlob: ByteArray,
        previousSnapshot: NonCustodialWalletSnapshot
    ): NonCustodialWalletSnapshot? = refreshFastPathWithReports(accountPubKeyBlob, previousSnapshot)?.snapshot

    suspend fun refreshFastPathWithReports(
        accountPubKeyBlob: ByteArray,
        previousSnapshot: NonCustodialWalletSnapshot
    ): FastPathSyncResult? = withContext(Dispatchers.IO) {
        if (previousSnapshot.derivedAddresses.isEmpty()) return@withContext null

        val prevDerivedByLower = previousSnapshot.derivedAddresses.associateBy { it.address.lowercase() }
        val hotAddressOrder = LinkedHashMap<String, Triple<HdChainType, Int, String>>()
        fun addSpec(chain: HdChainType, idx: Int, addr: String) {
            val lower = addr.lowercase()
            if (lower !in hotAddressOrder) {
                hotAddressOrder[lower] = Triple(chain, idx, addr)
            }
        }

        // 1. Always include primary receive address 0/0
        val primaryAddr0 = cryptoEngine.deriveReceivingAddress(accountPubKeyBlob, 0)
        addSpec(HdChainType.EXTERNAL, 0, primaryAddr0)

        // 2a. Always include ALL addresses with locked coins or active unbondingLocks (NEVER capped by take(24))
        val lockedOwnerLowers = HashSet<String>().apply {
            previousSnapshot.unbondingLocks.forEach {
                val destLower = it.destinationAddress.trim().lowercase()
                if (destLower.isNotBlank()) add(destLower)
            }
        }
        val delegationSpendLowers = HashSet<String>().apply {
            previousSnapshot.delegations.forEach { dlg ->
                val spend = dlg.spendDestination.trim().lowercase()
                if (spend.isNotBlank()) add(spend)
                val disc = dlg.discoveredAtAddress.trim().lowercase()
                if (disc.isNotBlank()) add(disc)
            }
        }
        val utxoOwnerLowers = HashSet<String>().apply {
            previousSnapshot.spendableUtxos.forEach { add(it.ownerAddress.lowercase()) }
            addAll(lockedOwnerLowers)
            previousSnapshot.htlcPositions.forEach {
                add(it.spendAddress.lowercase())
                add(it.refundAddress.lowercase())
            }
        }
        previousSnapshot.derivedAddresses
            .filter {
                it.lockedAtoms > BigInteger.ZERO ||
                    it.address.lowercase() in lockedOwnerLowers
            }
            .sortedByDescending { it.lockedAtoms }
            .forEach { addSpec(it.chainType, it.index, it.address) }

        // 2b. Always include ALL delegation spendDestinations matched against derived addresses
        //     so newly unstaked LockThenTransfer outputs landing on 0-balance spendDestinations appear immediately
        previousSnapshot.derivedAddresses
            .filter { it.address.lowercase() in delegationSpendLowers }
            .forEach { addSpec(it.chainType, it.index, it.address) }

        // 2c. Include top 24 liquid / token / HTLC funded addresses
        val fundedCandidates = previousSnapshot.derivedAddresses
            .filter {
                it.liquidAtoms > BigInteger.ZERO ||
                    it.address.lowercase() in utxoOwnerLowers
            }
            .sortedByDescending { it.liquidAtoms + it.lockedAtoms }
            .take(24)
        fundedCandidates.forEach { addSpec(it.chainType, it.index, it.address) }

        // 3. Include active EXTERNAL & CHANGE frontiers (nextUnused .. nextUnused + 3)
        val extFrontierStart = previousSnapshot.nextUnusedReceiveIndex.coerceIn(0, maxIndicesPerBranch - 1)
        val extFrontierEnd = (extFrontierStart + 4).coerceAtMost(maxIndicesPerBranch)
        for (idx in extFrontierStart until extFrontierEnd) {
            addSpec(HdChainType.EXTERNAL, idx, cryptoEngine.deriveReceivingAddress(accountPubKeyBlob, idx))
        }
        val chgFrontierStart = previousSnapshot.nextUnusedChangeIndex.coerceIn(0, maxIndicesPerBranch - 1)
        val chgFrontierEnd = (chgFrontierStart + 4).coerceAtMost(maxIndicesPerBranch)
        for (idx in chgFrontierStart until chgFrontierEnd) {
            addSpec(HdChainType.CHANGE, idx, cryptoEngine.deriveChangeAddress(accountPubKeyBlob, idx))
        }

        val initialSpecs = hotAddressOrder.values.toList()
        val prevHintsByLower = buildPreviousHintsMap(previousSnapshot, requireCompleteGapVerified = false)

        val (chainTip, directDelegationPair, initialAddrResults) = coroutineScope {
            val tipDef = async { indexer.fetchChainTipHeight() ?: previousSnapshot.chainTipHeight }
            val dlgDef = async {
                val updatedMap = LinkedHashMap<String, WalletDelegationPosition>()
                val liveTargets = ArrayList<WalletDelegationPosition>()
                var detailFailures = 0
                val refreshAllKnown = previousSnapshot.delegations.size <= 24
                for (dlg in previousSnapshot.delegations) {
                    if (refreshAllKnown || dlg.balanceAtoms > BigInteger.ZERO || dlg.nextNonce == 0L) {
                        liveTargets.add(dlg)
                    } else {
                        updatedMap[dlg.delegationId.lowercase()] = dlg
                    }
                }
                for (chunk in liveTargets.chunked(6)) {
                    val fetched = chunk.map { dlg ->
                        async { dlg to indexer.fetchDelegationDetail(dlg.delegationId) }
                    }.awaitAll()
                    for ((dlg, obj) in fetched) {
                        if (obj != null) {
                            val balObj = obj.optJSONObject("balance")
                            val atoms = parseAtomsFlexible(balObj, obj.opt("balance")).max(BigInteger.ZERO)
                            val nonce = obj.optString("next_nonce", "").trim().toLongOrNull()
                                ?: obj.optLong("next_nonce", dlg.nextNonce)
                            val poolId = obj.optString("pool_id", dlg.poolId).trim().ifBlank { dlg.poolId }
                            val spendDest = obj.optString("spend_destination", "")
                                .ifBlank { obj.optString("destination", dlg.spendDestination) }
                                .trim()
                                .ifBlank { dlg.spendDestination }
                            val creationHeight = obj.optLong("creation_block_height", -1L)
                                .takeIf { it >= 0L } ?: dlg.creationBlockHeight
                            updatedMap[dlg.delegationId.lowercase()] = dlg.copy(
                                poolId = poolId,
                                spendDestination = spendDest,
                                balanceAtoms = atoms,
                                nextNonce = nonce,
                                creationBlockHeight = creationHeight
                            )
                        } else {
                            detailFailures++
                            updatedMap[dlg.delegationId.lowercase()] = dlg
                        }
                    }
                }
                updatedMap to detailFailures
            }
            val addrDef = async {
                val out = ArrayList<Triple<Triple<HdChainType, Int, String>, AddressUtxoReconciliationReport, List<MintlayerParsedUtxo>>>()
                for (chunk in initialSpecs.chunked(6)) {
                    val batch = chunk.map { spec ->
                        async {
                            val (_, _, addr) = spec
                            val report = indexer.reconcileAddressWithHint(addr, prevHintsByLower[addr.lowercase()])
                            val isUsed = report.transactionHistoryIds.isNotEmpty() ||
                                report.liquidAtoms > BigInteger.ZERO ||
                                report.lockedAtoms > BigInteger.ZERO ||
                                report.mls01Tokens.isNotEmpty() ||
                                report.htlcOutpoints.isNotEmpty()
                            val utxos = when {
                                report.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR -> emptyList()
                                !isUsed -> emptyList()
                                report.hasEmbeddedSpendableUtxos -> report.spendableAllOutpoints
                                else -> indexer.fetchSpendableUtxos(addr)
                            }
                            Triple(spec, report, utxos)
                        }
                    }.awaitAll()
                    out.addAll(batch)
                }
                out
            }
            Triple(tipDef.await(), dlgDef.await(), addrDef.await())
        }

        val (directDelegationUpdates, delegationDetailFailures) = directDelegationPair
        val allAddrResults = ArrayList(initialAddrResults)
        val verifiedCount = allAddrResults.count { it.second.status != UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR }
        if (verifiedCount == 0) return@withContext null

        // If the highest frontier index on EXTERNAL or CHANGE was used, probe up to +8 more indices
        suspend fun probeAdditionalFrontier(chain: HdChainType, startIdx: Int) {
            val extraSpecs = ArrayList<Triple<HdChainType, Int, String>>()
            val endIdx = (startIdx + 8).coerceAtMost(maxIndicesPerBranch)
            for (idx in startIdx until endIdx) {
                val addr = when (chain) {
                    HdChainType.EXTERNAL -> cryptoEngine.deriveReceivingAddress(accountPubKeyBlob, idx)
                    HdChainType.CHANGE -> cryptoEngine.deriveChangeAddress(accountPubKeyBlob, idx)
                }
                if (addr.lowercase() !in hotAddressOrder) {
                    val spec = Triple(chain, idx, addr)
                    hotAddressOrder[addr.lowercase()] = spec
                    extraSpecs.add(spec)
                }
            }
            if (extraSpecs.isEmpty()) return
            coroutineScope {
                for (chunk in extraSpecs.chunked(4)) {
                    val batch = chunk.map { spec ->
                        async {
                            val (_, _, addr) = spec
                            val report = indexer.reconcileAddressWithHint(addr, prevHintsByLower[addr.lowercase()])
                            val isUsed = report.transactionHistoryIds.isNotEmpty() ||
                                report.liquidAtoms > BigInteger.ZERO ||
                                report.lockedAtoms > BigInteger.ZERO ||
                                report.mls01Tokens.isNotEmpty() ||
                                report.htlcOutpoints.isNotEmpty()
                            val utxos = when {
                                report.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR -> emptyList()
                                !isUsed -> emptyList()
                                report.hasEmbeddedSpendableUtxos -> report.spendableAllOutpoints
                                else -> indexer.fetchSpendableUtxos(addr)
                            }
                            Triple(spec, report, utxos)
                        }
                    }.awaitAll()
                    allAddrResults.addAll(batch)
                    val anyUsedInChunk = batch.any { (_, rep, _) ->
                        rep.transactionHistoryIds.isNotEmpty() || rep.liquidAtoms > BigInteger.ZERO || rep.lockedAtoms > BigInteger.ZERO
                    }
                    if (!anyUsedInChunk) break
                }
            }
        }

        val extTopResult = allAddrResults.firstOrNull {
            it.first.first == HdChainType.EXTERNAL && it.first.second == extFrontierEnd - 1
        }
        if (extTopResult != null && (
                extTopResult.second.transactionHistoryIds.isNotEmpty() ||
                    extTopResult.second.liquidAtoms > BigInteger.ZERO ||
                    extTopResult.second.lockedAtoms > BigInteger.ZERO
            )
        ) {
            probeAdditionalFrontier(HdChainType.EXTERNAL, extFrontierEnd)
        }
        val chgTopResult = allAddrResults.firstOrNull {
            it.first.first == HdChainType.CHANGE && it.first.second == chgFrontierEnd - 1
        }
        if (chgTopResult != null && (
                chgTopResult.second.transactionHistoryIds.isNotEmpty() ||
                    chgTopResult.second.liquidAtoms > BigInteger.ZERO ||
                    chgTopResult.second.lockedAtoms > BigInteger.ZERO
            )
        ) {
            probeAdditionalFrontier(HdChainType.CHANGE, chgFrontierEnd)
        }

        // Build verified maps & check for newly transacted addresses that might have created new delegations
        val verifiedReportsByLower = LinkedHashMap<String, AddressUtxoReconciliationReport>()
        val verifiedUtxosByLower = LinkedHashMap<String, List<MintlayerParsedUtxo>>()
        val updatedDerivedByLower = LinkedHashMap<String, DerivedHdAddressState>().apply {
            previousSnapshot.derivedAddresses.forEach { put(it.address.lowercase(), it) }
        }
        val changedTxAddresses = LinkedHashSet<String>()
        val newlySeenTxIds = LinkedHashSet<String>()
        var fastHasTruncatedListing = false

        for ((spec, report, utxos) in allAddrResults) {
            if (report.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR) continue
            if (report.hasTruncatedApiListing) fastHasTruncatedListing = true
            val (chain, idx, addr) = spec
            val lower = addr.lowercase()
            verifiedReportsByLower[lower] = report
            if (utxos.isNotEmpty()) {
                verifiedUtxosByLower[lower] = utxos
            }
            val newState = DerivedHdAddressState(
                address = addr,
                chainType = chain,
                index = idx,
                liquidAtoms = report.liquidAtoms,
                lockedAtoms = report.lockedAtoms,
                txHistoryIds = report.transactionHistoryIds
            )
            val prevState = prevDerivedByLower[lower]
            if (prevState == null ||
                prevState.txHistoryIds != newState.txHistoryIds ||
                report.isTransactionHistoryTruncated
            ) {
                if (newState.isUsed) {
                    changedTxAddresses.add(addr)
                }
                val prevTxSet = prevState?.txHistoryIds?.toSet().orEmpty()
                newState.txHistoryIds.forEach { txId ->
                    if (txId !in prevTxSet) newlySeenTxIds.add(txId)
                }
            }
            updatedDerivedByLower[lower] = newState
        }

        // Discover any newly created delegations on hot/frontier addresses with new tx history
        var delegationListingFailures = 0
        if (changedTxAddresses.isNotEmpty()) {
            coroutineScope {
                changedTxAddresses.toList().chunked(6).forEach { chunk ->
                    val fetched = chunk.map { addr ->
                        async { addr to indexer.fetchDelegationsListing(addr) }
                    }.awaitAll()
                    for ((addr, listing) in fetched) {
                        if (listing == null) {
                            delegationListingFailures++
                            continue
                        }
                        if (listing.isTruncated) fastHasTruncatedListing = true
                        val arr = listing.items
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val dlgId = obj.optString("delegation_id", "").trim()
                            val poolId = obj.optString("pool_id", "").trim()
                            if (dlgId.isBlank()) continue
                            val balObj = obj.optJSONObject("balance")
                            val atoms = parseAtomsFlexible(balObj, obj.opt("balance")).max(BigInteger.ZERO)
                            val nonce = obj.optString("next_nonce", "").trim().toLongOrNull()
                                ?: obj.optLong("next_nonce", 0L)
                            val creationHeight = obj.optLong("creation_block_height", -1L).takeIf { it >= 0L }
                            directDelegationUpdates[dlgId.lowercase()] = WalletDelegationPosition(
                                delegationId = dlgId,
                                poolId = poolId,
                                spendDestination = obj.optString("spend_destination", addr).ifBlank { addr },
                                balanceAtoms = atoms,
                                nextNonce = nonce,
                                creationBlockHeight = creationHeight,
                                discoveredAtAddress = addr
                            )
                        }
                    }
                }
            }
        }

        val allDerived = updatedDerivedByLower.values
            .sortedWith(compareBy<DerivedHdAddressState> { it.chainType.ordinal }.thenBy { it.index })
        val ownLowerSet = allDerived.mapTo(HashSet()) { it.address.lowercase() }
        val freshlyVerifiedLowers = verifiedReportsByLower.keys

        // Preserve unchecked historical items & replace freshly verified addresses atomically
        val spendableUtxos = ArrayList<SpendableUtxoInputSpec>()
        val unbondingLocks = ArrayList<WalletUnbondingLockPosition>()
        val htlcPositions = ArrayList<WalletHtlcPosition>()
        val seenHtlcKeys = HashSet<String>()
        val txHeightCache = HashMap<String, Long?>()
        val txFundingMetaCache = HashMap<String, TxFundingMetadata?>()
        previousSnapshot.htlcPositions.forEach { prevH ->
            val prevKey = prevH.sourceTxId.trim().lowercase()
            if (prevKey.isNotBlank() && prevH.fundingBlockHeight != null) {
                txHeightCache[prevKey] = prevH.fundingBlockHeight
            }
        }
        previousSnapshot.unbondingLocks.forEach { prevLk ->
            if (prevLk.lockType == MintlayerLockType.POOL_STAKER_LOCK) return@forEach
            val prevKey = prevLk.sourceTxId.trim().lowercase()
            if (prevKey.isNotBlank()) {
                if (prevLk.fundingBlockHeight != null) {
                    txHeightCache[prevKey] = prevLk.fundingBlockHeight
                }
                val prevNeedsHeight = prevLk.lockType == MintlayerLockType.FOR_BLOCK_COUNT ||
                    prevLk.lockType == MintlayerLockType.FOR_SECONDS
                if (!prevLk.isPendingMempool &&
                    prevLk.metadataResolved &&
                    (!prevNeedsHeight || prevLk.fundingBlockHeight != null)
                ) {
                    txFundingMetaCache[prevKey] = TxFundingMetadata(
                        blockHeight = prevLk.fundingBlockHeight,
                        blockTimestampSec = prevLk.fundingBlockTimestampSec,
                        originKind = prevLk.originKind,
                        originPoolId = prevLk.originPoolId,
                        originDelegationId = prevLk.originDelegationId
                    )
                }
            }
        }
        val tokenSpendableMap = LinkedHashMap<String, BigInteger>()
        val tokenLockedMap = LinkedHashMap<String, BigInteger>()

        previousSnapshot.spendableUtxos
            .filter { it.ownerAddress.lowercase() !in freshlyVerifiedLowers }
            .forEach { spec ->
                spendableUtxos.add(spec)
                if (!spec.tokenId.isNullOrBlank() && spec.tokenAtoms > BigInteger.ZERO) {
                    tokenSpendableMap[spec.tokenId] = (tokenSpendableMap[spec.tokenId] ?: BigInteger.ZERO) + spec.tokenAtoms
                }
            }
        var carriedPoolStakerLockedAtoms = BigInteger.ZERO
        val carriedLockedCoinByAddr = HashMap<String, BigInteger>()
        for (prevLk in previousSnapshot.unbondingLocks) {
            val destLower = prevLk.destinationAddress.lowercase()
            if (destLower !in freshlyVerifiedLowers) {
                carriedLockedCoinByAddr[destLower] = (carriedLockedCoinByAddr[destLower] ?: BigInteger.ZERO) + prevLk.amountAtoms
                if (prevLk.lockType == MintlayerLockType.POOL_STAKER_LOCK) {
                    carriedPoolStakerLockedAtoms += prevLk.amountAtoms
                    continue
                }
                val resolved = resolveUnbondingLockDetails(
                    lockType = prevLk.lockType,
                    lockValue = prevLk.lockValue.takeIf { it > 0L },
                    sourceTxId = prevLk.sourceTxId,
                    chainTip = chainTip,
                    txHeightCache = txHeightCache,
                    txFundingMetaCache = txFundingMetaCache
                )
                val prevNeedsHeight = prevLk.lockType == MintlayerLockType.FOR_BLOCK_COUNT ||
                    prevLk.lockType == MintlayerLockType.FOR_SECONDS
                val effFundingHeight = resolved.fundingBlockHeight ?: prevLk.fundingBlockHeight
                val effMetaResolved = (resolved.metadataResolved || prevLk.metadataResolved) &&
                    (!prevNeedsHeight || effFundingHeight != null)
                val effPendingMempool = when {
                    effFundingHeight != null || resolved.isConfirmedBlockIdKnown -> false
                    resolved.isPendingMempool -> true
                    resolved.metadataResolved -> false
                    else -> prevLk.isPendingMempool
                }
                unbondingLocks.add(
                    prevLk.copy(
                        remainingBlocksEstimate = resolved.remainingBlocks ?: prevLk.remainingBlocksEstimate,
                        fundingBlockHeight = effFundingHeight,
                        fundingBlockTimestampSec = resolved.fundingBlockTimestampSec ?: prevLk.fundingBlockTimestampSec,
                        originKind = if (resolved.originKind != UnbondingLockOriginKind.MATURITY_LOCK) resolved.originKind else prevLk.originKind,
                        originPoolId = resolved.originPoolId.ifBlank { prevLk.originPoolId },
                        originDelegationId = resolved.originDelegationId.ifBlank { prevLk.originDelegationId },
                        isPendingMempool = effPendingMempool,
                        metadataResolved = effMetaResolved
                    )
                )
            }
        }
        previousSnapshot.htlcPositions
            .filter {
                it.spendAddress.lowercase() !in freshlyVerifiedLowers &&
                    it.refundAddress.lowercase() !in freshlyVerifiedLowers
            }
            .forEach { h ->
                val dedupKey = "${h.sourceTxId.trim().lowercase()}:${h.outputIndex}"
                if (seenHtlcKeys.add(dedupKey)) {
                    val updatedRem = computeRemainingBlocksFromKnownHeight(
                        lockKind = h.refundLockKind,
                        lockValue = h.refundTimelockBlocks,
                        fundingBlockHeight = h.fundingBlockHeight,
                        chainTip = chainTip
                    ) ?: h.remainingBlocksEstimate
                    val updatedH = h.copy(remainingBlocksEstimate = updatedRem)
                    htlcPositions.add(updatedH)
                    if (!updatedH.tokenId.isNullOrBlank() && updatedH.amountAtoms > BigInteger.ZERO) {
                        tokenLockedMap[updatedH.tokenId] = (tokenLockedMap[updatedH.tokenId] ?: BigInteger.ZERO) + updatedH.amountAtoms
                    } else if (updatedH.tokenId.isNullOrBlank() && updatedH.amountAtoms > BigInteger.ZERO) {
                        val spLower = updatedH.spendAddress.trim().lowercase()
                        val rfLower = updatedH.refundAddress.trim().lowercase()
                        if (spLower.isNotBlank()) {
                            carriedLockedCoinByAddr[spLower] = (carriedLockedCoinByAddr[spLower] ?: BigInteger.ZERO) + updatedH.amountAtoms
                        }
                        if (rfLower.isNotBlank() && rfLower != spLower) {
                            carriedLockedCoinByAddr[rfLower] = (carriedLockedCoinByAddr[rfLower] ?: BigInteger.ZERO) + updatedH.amountAtoms
                        }
                    }
                }
            }

        var spendableMlAtoms = BigInteger.ZERO
        var unbondingLockedMlAtoms = BigInteger.ZERO
        var htlcLockedMlAtoms = htlcPositions
            .filter { it.tokenId.isNullOrBlank() }
            .fold(BigInteger.ZERO) { acc, h -> acc + h.amountAtoms }
        unbondingLockedMlAtoms += carriedPoolStakerLockedAtoms + unbondingLocks.fold(BigInteger.ZERO) { acc, lk -> acc + lk.amountAtoms }

        for (addrState in allDerived) {
            val lower = addrState.address.lowercase()
            val report = verifiedReportsByLower[lower]
            if (report == null) {
                spendableMlAtoms += addrState.liquidAtoms
                // Preserve residual non-HTLC locked atoms (e.g., active POOL_STAKER_LOCK UTXOs excluded from unbondingLocks)
                val residualLocked = (addrState.lockedAtoms - (carriedLockedCoinByAddr[lower] ?: BigInteger.ZERO))
                    .max(BigInteger.ZERO)
                unbondingLockedMlAtoms += residualLocked
                continue
            }
            spendableMlAtoms += report.liquidAtoms

            // P0-8 & P1-13: Ingest ALL Coin & TokenV1 HTLC outpoints from both report.htlcOutpoints
            // and report.lockedOutpoints (deduped by outpoint) with accurate refundLockKind & height-based countdown.
            var addrHtlcCoinAtoms = BigInteger.ZERO
            var addrUnbondingFromOutpoints = BigInteger.ZERO
            val addrSpendableTokenAtoms = HashMap<String, BigInteger>()
            val addrLockedTokenAtoms = HashMap<String, BigInteger>()
            for (htlcUtxo in report.htlcOutpoints) {
                val added = ingestHtlcUtxo(
                    htlcUtxo = htlcUtxo,
                    fallbackAddress = addrState.address,
                    ownLowerSet = ownLowerSet,
                    chainTip = chainTip,
                    txHeightCache = txHeightCache,
                    seenHtlcKeys = seenHtlcKeys,
                    htlcPositions = htlcPositions,
                    tokenLockedMap = tokenLockedMap
                )
                htlcLockedMlAtoms += added
                addrHtlcCoinAtoms += added
            }
            if (report.lockedOutpoints.isNotEmpty()) {
                for (locked in report.lockedOutpoints) {
                    if (locked.lockType == MintlayerLockType.HTLC_CONTRACT ||
                        locked.utxoType.equals("Htlc", ignoreCase = true)
                    ) {
                        val added = ingestHtlcUtxo(
                            htlcUtxo = locked,
                            fallbackAddress = addrState.address,
                            ownLowerSet = ownLowerSet,
                            chainTip = chainTip,
                            txHeightCache = txHeightCache,
                            seenHtlcKeys = seenHtlcKeys,
                            htlcPositions = htlcPositions,
                            tokenLockedMap = tokenLockedMap
                        )
                        htlcLockedMlAtoms += added
                        addrHtlcCoinAtoms += added
                        continue
                    }
                    if (locked.isTokenV1 && locked.tokenId.isNotBlank()) {
                        val tAtoms = locked.rawTokenAtoms ?: BigInteger.ZERO
                        if (tAtoms > BigInteger.ZERO) {
                            tokenLockedMap[locked.tokenId] = (tokenLockedMap[locked.tokenId] ?: BigInteger.ZERO) + tAtoms
                            addrLockedTokenAtoms[locked.tokenId] = (addrLockedTokenAtoms[locked.tokenId] ?: BigInteger.ZERO) + tAtoms
                        }
                    } else if (locked.coinAtoms > BigInteger.ZERO) {
                        val isActivePoolStakerUtxo =
                            locked.lockType == MintlayerLockType.POOL_STAKER_LOCK ||
                                locked.utxoType.equals("CreateStakePool", ignoreCase = true) ||
                                locked.utxoType.equals("ProduceBlockFromStake", ignoreCase = true)
                        unbondingLockedMlAtoms += locked.coinAtoms
                        addrUnbondingFromOutpoints += locked.coinAtoms
                        if (!isActivePoolStakerUtxo) {
                            val resolved = resolveUnbondingLockDetails(
                                lockType = locked.lockType,
                                lockValue = locked.lockValue,
                                sourceTxId = locked.outpoint.sourceId,
                                chainTip = chainTip,
                                txHeightCache = txHeightCache,
                                txFundingMetaCache = txFundingMetaCache
                            )
                            unbondingLocks.add(
                                WalletUnbondingLockPosition(
                                    sourceTxId = locked.outpoint.sourceId,
                                    outputIndex = locked.outpoint.index,
                                    destinationAddress = locked.destination.ifBlank { addrState.address },
                                    amountAtoms = locked.coinAtoms,
                                    lockType = locked.lockType,
                                    lockValue = locked.lockValue ?: 0L,
                                    remainingBlocksEstimate = resolved.remainingBlocks,
                                    fundingBlockHeight = resolved.fundingBlockHeight,
                                    fundingBlockTimestampSec = resolved.fundingBlockTimestampSec,
                                    originKind = resolved.originKind,
                                    originPoolId = resolved.originPoolId,
                                    originDelegationId = resolved.originDelegationId,
                                    isPendingMempool = resolved.isPendingMempool,
                                    metadataResolved = resolved.metadataResolved
                                )
                            )
                        }
                    }
                }
                if (report.isAllUtxosTruncated && report.lockedAtoms > BigInteger.ZERO) {
                    val unlistedLocked = (report.lockedAtoms - addrHtlcCoinAtoms - addrUnbondingFromOutpoints)
                        .max(BigInteger.ZERO)
                    unbondingLockedMlAtoms += unlistedLocked
                }
            } else if (report.lockedAtoms > BigInteger.ZERO) {
                val nonHtlcLocked = (report.lockedAtoms - addrHtlcCoinAtoms).max(BigInteger.ZERO)
                unbondingLockedMlAtoms += nonHtlcLocked
            }

            val rawSpendable = verifiedUtxosByLower[lower].orEmpty()
            for (u in rawSpendable) {
                if (!u.outpoint.hasExplicitOutpoint) continue
                if (u.utxoType.equals("Htlc", ignoreCase = true) ||
                    u.lockType == MintlayerLockType.HTLC_CONTRACT
                ) {
                    htlcLockedMlAtoms += ingestHtlcUtxo(
                        htlcUtxo = u,
                        fallbackAddress = addrState.address,
                        ownLowerSet = ownLowerSet,
                        chainTip = chainTip,
                        txHeightCache = txHeightCache,
                        seenHtlcKeys = seenHtlcKeys,
                        htlcPositions = htlcPositions,
                        tokenLockedMap = tokenLockedMap
                    )
                    continue
                }
                if (u.utxoType.isNotBlank() &&
                    !u.utxoType.equals("Transfer", ignoreCase = true) &&
                    !u.utxoType.equals("LockThenTransfer", ignoreCase = true) &&
                    !u.utxoType.equals("IssueNft", ignoreCase = true)
                ) {
                    continue
                }
                val dest = u.destination.ifBlank { addrState.address }
                if (!dest.equals(addrState.address, ignoreCase = true)) continue
                val lockKind = mapLockKind(u.lockType)
                val lockVal = u.lockValue ?: 0L
                val isReward = u.outpoint.sourceType.contains("BlockReward", ignoreCase = true)
                val isUntransferredNft = u.utxoType.equals("IssueNft", ignoreCase = true)
                if ((u.isTokenV1 || isUntransferredNft) && u.tokenId.isNotBlank()) {
                    val tAtoms = u.rawTokenAtoms ?: if (isUntransferredNft) BigInteger.ONE else BigInteger.ZERO
                    if (tAtoms > BigInteger.ZERO) {
                        tokenSpendableMap[u.tokenId] = (tokenSpendableMap[u.tokenId] ?: BigInteger.ZERO) + tAtoms
                        addrSpendableTokenAtoms[u.tokenId] = (addrSpendableTokenAtoms[u.tokenId] ?: BigInteger.ZERO) + tAtoms
                        spendableUtxos.add(
                            SpendableUtxoInputSpec(
                                sourceIdHex = u.outpoint.sourceId,
                                outputIndex = u.outpoint.index,
                                isBlockReward = isReward,
                                ownerAddress = addrState.address,
                                chainType = addrState.chainType,
                                keyIndex = addrState.index,
                                coinAtoms = BigInteger.ZERO,
                                tokenId = u.tokenId,
                                tokenAtoms = tAtoms,
                                lockKind = lockKind,
                                lockValue = lockVal,
                                isUntransferredIssueNft = isUntransferredNft
                            )
                        )
                    }
                } else if (u.coinAtoms > BigInteger.ZERO) {
                    spendableUtxos.add(
                        SpendableUtxoInputSpec(
                            sourceIdHex = u.outpoint.sourceId,
                            outputIndex = u.outpoint.index,
                            isBlockReward = isReward,
                            ownerAddress = addrState.address,
                            chainType = addrState.chainType,
                            keyIndex = addrState.index,
                            coinAtoms = u.coinAtoms,
                            lockKind = lockKind,
                            lockValue = lockVal
                        )
                    )
                }
            }
            mergeReportSummaryTokens(
                report = report,
                addrSpendableTokenAtoms = addrSpendableTokenAtoms,
                addrLockedTokenAtoms = addrLockedTokenAtoms,
                tokenSpendableMap = tokenSpendableMap,
                tokenLockedMap = tokenLockedMap
            )
        }

        // Refresh known DEX orders directly via /order/{id} using real token decimals,
        // and discover newly created orders on addresses with new tx activity via Core v1.5.3
        // `GET /api/v2/address/{address}/orders` (silently skipped on pre-v1.5.3 HTTP 404 / null).
        val refreshedDexOrders = ArrayList<WalletDexLockedOrder>()
        val seenFastDexOrderIdsLower = HashSet<String>()
        var orderDiscoveryFailures = 0
        if (previousSnapshot.dexLockedOrders.isNotEmpty()) {
            coroutineScope {
                for (chunk in previousSnapshot.dexLockedOrders.chunked(6)) {
                    val fetched = chunk.map { ord ->
                        async { ord to indexer.fetchOrderDetail(ord.orderId) }
                    }.awaitAll()
                    for ((ord, detailObj) in fetched) {
                        if (detailObj != null) {
                            val parsed = parseWalletDexLockedOrder(detailObj, fallbackOrder = ord)
                            if (parsed != null && seenFastDexOrderIdsLower.add(parsed.orderId.lowercase())) {
                                refreshedDexOrders.add(parsed)
                            }
                        } else {
                            // Preserve known order safely when detail endpoint is unavailable/rate-limited
                            if (seenFastDexOrderIdsLower.add(ord.orderId.lowercase())) {
                                refreshedDexOrders.add(ord)
                            }
                        }
                    }
                }
            }
        }
        if (changedTxAddresses.isNotEmpty()) {
            val fastOrderWalk = walkMultiAddressOrders(changedTxAddresses.toList())
            when (fastOrderWalk.status) {
                AddressOrdersFetchStatus.OK -> {
                    for (obj in fastOrderWalk.orders) {
                        val concludeDest = obj.optCleanString("conclude_destination")
                            .ifBlank { obj.optCleanString("conclude_key") }
                        if (concludeDest.isNotBlank() && concludeDest.lowercase() !in ownLowerSet) continue
                        val parsedOrd = parseWalletDexLockedOrder(obj) ?: continue
                        if (seenFastDexOrderIdsLower.add(parsedOrd.orderId.lowercase())) {
                            refreshedDexOrders.add(parsedOrd)
                        }
                    }
                    if (!fastOrderWalk.complete) {
                        orderDiscoveryFailures++
                    }
                }
                AddressOrdersFetchStatus.CATCHUP_OR_RETRY,
                AddressOrdersFetchStatus.STALE_CURSOR -> {
                    orderDiscoveryFailures++
                }
                AddressOrdersFetchStatus.NOT_SUPPORTED,
                AddressOrdersFetchStatus.ERROR -> {
                    // Pre-v1.5.3 API server (404/null): defer new-order discovery to full scan
                }
            }
        }
        val dexOrdersLockedMlAtoms = refreshedDexOrders.fold(BigInteger.ZERO) { acc, o -> acc + o.lockedMlAtoms }
        refreshedDexOrders.forEach { ord ->
            if (!ord.giveTokenId.isNullOrBlank() && ord.remainingGiveAtoms > BigInteger.ZERO) {
                tokenLockedMap[ord.giveTokenId] = (tokenLockedMap[ord.giveTokenId] ?: BigInteger.ZERO) + ord.remainingGiveAtoms
            }
            val filledAsk = (ord.initiallyAskedAtoms - ord.remainingAskAtoms).max(BigInteger.ZERO)
            if (!ord.askTokenId.isNullOrBlank() && filledAsk > BigInteger.ZERO) {
                tokenLockedMap[ord.askTokenId] = (tokenLockedMap[ord.askTokenId] ?: BigInteger.ZERO) + filledAsk
            }
        }

        val fastTransientErrors = allAddrResults.count {
            it.second.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR
        } + delegationDetailFailures + delegationListingFailures + orderDiscoveryFailures
        val fastCompleteVerified = fastTransientErrors == 0 && previousSnapshot.isCompleteGapVerified
        val preservePrevFastTokens = !fastCompleteVerified || fastHasTruncatedListing

        val prevTokenHoldingsById = previousSnapshot.tokenHoldings.associateBy { it.tokenId }
        val allTokenIds = LinkedHashSet<String>().apply {
            addAll(tokenSpendableMap.keys)
            addAll(tokenLockedMap.keys)
            if (preservePrevFastTokens) {
                // Never clobber previously verified token holdings when any fast-path address failed or truncated
                previousSnapshot.tokenHoldings.forEach { add(it.tokenId) }
            }
        }.toList()
        val holdings = coroutineScope {
            allTokenIds.map { tid ->
                async {
                    val spendAtoms = tokenSpendableMap[tid] ?: BigInteger.ZERO
                    val lockAtoms = tokenLockedMap[tid] ?: BigInteger.ZERO
                    val prev = prevTokenHoldingsById[tid]
                    if (prev != null) {
                        if (preservePrevFastTokens && spendAtoms == BigInteger.ZERO && lockAtoms == BigInteger.ZERO) {
                            prev
                        } else {
                            prev.copy(spendableAtoms = spendAtoms, lockedAtoms = lockAtoms)
                        }
                    } else {
                        val (sym, decimals, iconUrl) = indexer.resolveTokenDecimalsAndSymbol(tid)
                        val isNft = decimals == 0 && (spendAtoms + lockAtoms) == BigInteger.ONE
                        WalletAssetHolding(
                            tokenId = tid,
                            symbol = sym.ifBlank { tid.take(12) },
                            decimals = if (isNft) 0 else decimals,
                            spendableAtoms = spendAtoms,
                            lockedAtoms = lockAtoms,
                            isNft = isNft,
                            iconUrl = iconUrl
                        )
                    }
                }
            }.awaitAll()
        }.sortedWith(compareBy<WalletAssetHolding> { it.isNft }.thenByDescending { it.totalAtoms })

        val maxUsedExtIdx = allDerived
            .filter { it.chainType == HdChainType.EXTERNAL && it.isUsed }
            .maxOfOrNull { it.index } ?: -1
        val maxUsedChgIdx = allDerived
            .filter { it.chainType == HdChainType.CHANGE && it.isUsed }
            .maxOfOrNull { it.index } ?: -1
        val nextReceiveIdx = maxOf(previousSnapshot.nextUnusedReceiveIndex, maxUsedExtIdx + 1)
        val nextChangeIdx = maxOf(previousSnapshot.nextUnusedChangeIndex, maxUsedChgIdx + 1)
        val nextReceiveAddr = allDerived.firstOrNull { it.chainType == HdChainType.EXTERNAL && it.index == nextReceiveIdx }?.address
            ?: cryptoEngine.deriveReceivingAddress(accountPubKeyBlob, nextReceiveIdx)
        val nextChangeAddr = allDerived.firstOrNull { it.chainType == HdChainType.CHANGE && it.index == nextChangeIdx }?.address
            ?: cryptoEngine.deriveChangeAddress(accountPubKeyBlob, nextChangeIdx)

        val delegations = directDelegationUpdates.values.toList()
        val enrichedUnbondingLocks = enrichUnbondingLocksWithDelegations(unbondingLocks, delegations)
        val stakedMlAtoms = delegations.fold(BigInteger.ZERO) { acc, d -> acc + d.balanceAtoms }
        val mergedTxIds = LinkedHashSet<String>().apply {
            addAll(newlySeenTxIds)
            addAll(previousSnapshot.mergedTransactionIds)
        }.toList()

        val fastSnapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = previousSnapshot.primaryReceiveAddress.ifBlank { primaryAddr0 },
            nextUnusedReceiveAddress = nextReceiveAddr,
            nextUnusedReceiveIndex = nextReceiveIdx,
            nextUnusedChangeAddress = nextChangeAddr,
            nextUnusedChangeIndex = nextChangeIdx,
            chainTipHeight = chainTip,
            spendableMlAtoms = spendableMlAtoms,
            stakedMlAtoms = stakedMlAtoms,
            unbondingLockedMlAtoms = unbondingLockedMlAtoms,
            dexLockedMlAtoms = dexOrdersLockedMlAtoms + htlcLockedMlAtoms,
            derivedAddresses = allDerived,
            spendableUtxos = spendableUtxos,
            delegations = delegations,
            unbondingLocks = enrichedUnbondingLocks,
            dexLockedOrders = refreshedDexOrders,
            htlcPositions = htlcPositions,
            tokenHoldings = holdings,
            mergedTransactionIds = mergedTxIds,
            syncedAtMs = System.currentTimeMillis(),
            transientErrorCount = if (fastTransientErrors > 0) fastTransientErrors else previousSnapshot.transientErrorCount,
            isCompleteGapVerified = fastCompleteVerified,
            lastFullGapAuditAtMs = previousSnapshot.lastFullGapAuditAtMs,
            hasTruncatedApiListing = fastHasTruncatedListing || previousSnapshot.hasTruncatedApiListing
        )
        FastPathSyncResult(
            snapshot = fastSnapshot,
            verifiedReportsByLower = verifiedReportsByLower
        )
    }

    suspend fun syncAccount(
        accountPubKeyBlob: ByteArray,
        previousSnapshot: NonCustodialWalletSnapshot? = null,
        preVerifiedReportsByLower: Map<String, AddressUtxoReconciliationReport> = emptyMap(),
        politeBackgroundMode: Boolean = false
    ): NonCustodialWalletSnapshot = withContext(Dispatchers.IO) {
        val prevAddrStateByLower = previousSnapshot?.derivedAddresses
            ?.associateBy { it.address.lowercase() }
            .orEmpty()
        val prevHintsByLower = buildPreviousHintsMap(previousSnapshot)
        val effectiveBatchSize = if (politeBackgroundMode) minOf(batchSize, 3) else batchSize

        val inlineRetryBudget = AtomicInteger(2)
        val (chainTip, externalBranch, changeBranch) = coroutineScope {
            val tipDef = async { indexer.fetchChainTipHeight() ?: previousSnapshot?.chainTipHeight ?: 0L }
            val extDef = async {
                scanBranch(
                    accountPubKeyBlob = accountPubKeyBlob,
                    chainType = HdChainType.EXTERNAL,
                    prevHintsByLower = prevHintsByLower,
                    inlineRetryBudget = inlineRetryBudget,
                    preVerifiedReportsByLower = preVerifiedReportsByLower,
                    branchBatchSize = effectiveBatchSize
                )
            }
            val chgDef = async {
                scanBranch(
                    accountPubKeyBlob = accountPubKeyBlob,
                    chainType = HdChainType.CHANGE,
                    prevHintsByLower = prevHintsByLower,
                    inlineRetryBudget = inlineRetryBudget,
                    preVerifiedReportsByLower = preVerifiedReportsByLower,
                    branchBatchSize = effectiveBatchSize
                )
            }
            Triple(tipDef.await(), extDef.await(), chgDef.await())
        }

        val scannedDerived = externalBranch.addresses + changeBranch.addresses
        val totalTransientErrors = externalBranch.transientErrorCount + changeBranch.transientErrorCount
        val lastErrorStatus = if (externalBranch.lastErrorHttpStatus != 0) {
            externalBranch.lastErrorHttpStatus
        } else {
            changeBranch.lastErrorHttpStatus
        }
        val scannedUsedAddresses = scannedDerived.filter { it.isUsed }
        if (scannedUsedAddresses.isEmpty() && totalTransientErrors > 0 && previousSnapshot == null) {
            throw WalletIndexerTransientException(
                httpStatus = lastErrorStatus,
                message = when {
                    lastErrorStatus == 429 -> "Mainnet API v2 rate-limited (HTTP 429)"
                    lastErrorStatus == 503 -> "Mainnet API v2 catching up or temporarily unavailable (HTTP 503)"
                    lastErrorStatus >= 500 -> "Mainnet API v2 busy (HTTP $lastErrorStatus)"
                    else -> "Mainnet API v2 temporarily unreachable"
                }
            )
        }

        val reportByAddr = externalBranch.reportsByAddr + changeBranch.reportsByAddr
        val utxosByAddr = externalBranch.spendableByAddr + changeBranch.spendableByAddr
        var anyTruncatedApiListing = reportByAddr.values.any { it.hasTruncatedApiListing }
        val isBranchScanComplete = totalTransientErrors == 0 &&
            !externalBranch.wasTruncatedByErrors &&
            !changeBranch.wasTruncatedByErrors
        val freshlyVerifiedLowers = HashSet<String>()
        for ((lower, rep) in reportByAddr) {
            if (rep.status != UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR) {
                freshlyVerifiedLowers.add(lower)
            }
        }
        if (freshlyVerifiedLowers.isEmpty() && totalTransientErrors > 0) {
            throw WalletIndexerTransientException(
                httpStatus = lastErrorStatus,
                message = when {
                    lastErrorStatus == 429 -> "Mainnet API v2 rate-limited (HTTP 429)"
                    lastErrorStatus == 503 -> "Mainnet API v2 catching up or temporarily unavailable (HTTP 503)"
                    lastErrorStatus >= 500 -> "Mainnet API v2 busy (HTTP $lastErrorStatus)"
                    else -> "Mainnet API v2 temporarily unreachable"
                }
            )
        }

        // On incomplete/rate-limited scans, never lose previously verified addresses that failed or
        // were truncated past the error cutoff.
        val allDerived: List<DerivedHdAddressState> = if (!isBranchScanComplete && previousSnapshot != null) {
            val mergedDerivedByLower = LinkedHashMap<String, DerivedHdAddressState>()
            previousSnapshot.derivedAddresses.forEach { mergedDerivedByLower[it.address.lowercase()] = it }
            scannedDerived.forEach { state ->
                val lower = state.address.lowercase()
                if (lower in freshlyVerifiedLowers || lower !in mergedDerivedByLower) {
                    mergedDerivedByLower[lower] = state
                }
            }
            mergedDerivedByLower.values.sortedWith(
                compareBy<DerivedHdAddressState> { it.chainType.ordinal }.thenBy { it.index }
            )
        } else {
            scannedDerived
        }
        val usedAddresses = allDerived.filter { it.isUsed }
        val ownLowerSet = allDerived.mapTo(HashSet()) { it.address.lowercase() }

        var spendableMlAtoms = BigInteger.ZERO
        var unbondingLockedMlAtoms = BigInteger.ZERO
        var htlcLockedMlAtoms = BigInteger.ZERO

        val spendableUtxos = ArrayList<SpendableUtxoInputSpec>()
        val unbondingLocks = ArrayList<WalletUnbondingLockPosition>()
        val htlcPositions = ArrayList<WalletHtlcPosition>()
        val seenHtlcKeys = HashSet<String>()
        val txHeightCache = HashMap<String, Long?>()
        val txFundingMetaCache = HashMap<String, TxFundingMetadata?>()
        previousSnapshot?.htlcPositions?.forEach { prevH ->
            val prevKey = prevH.sourceTxId.trim().lowercase()
            if (prevKey.isNotBlank() && prevH.fundingBlockHeight != null) {
                txHeightCache[prevKey] = prevH.fundingBlockHeight
            }
        }
        previousSnapshot?.unbondingLocks?.forEach { prevLk ->
            if (prevLk.lockType == MintlayerLockType.POOL_STAKER_LOCK) return@forEach
            val prevKey = prevLk.sourceTxId.trim().lowercase()
            if (prevKey.isNotBlank()) {
                if (prevLk.fundingBlockHeight != null) {
                    txHeightCache[prevKey] = prevLk.fundingBlockHeight
                }
                val prevNeedsHeight = prevLk.lockType == MintlayerLockType.FOR_BLOCK_COUNT ||
                    prevLk.lockType == MintlayerLockType.FOR_SECONDS
                if (!prevLk.isPendingMempool &&
                    prevLk.metadataResolved &&
                    (!prevNeedsHeight || prevLk.fundingBlockHeight != null)
                ) {
                    txFundingMetaCache[prevKey] = TxFundingMetadata(
                        blockHeight = prevLk.fundingBlockHeight,
                        blockTimestampSec = prevLk.fundingBlockTimestampSec,
                        originKind = prevLk.originKind,
                        originPoolId = prevLk.originPoolId,
                        originDelegationId = prevLk.originDelegationId
                    )
                }
            }
        }
        val tokenSpendableMap = LinkedHashMap<String, BigInteger>()
        val tokenLockedMap = LinkedHashMap<String, BigInteger>()
        val mergedTxIds = LinkedHashSet<String>()

        // When a scan was truncated or hit transient errors, preserve cached UTXOs/locks/HTLCs for
        // addresses that were NOT freshly verified so verified holdings are never clobbered.
        if (!isBranchScanComplete && previousSnapshot != null) {
            previousSnapshot.spendableUtxos
                .filter { it.ownerAddress.lowercase() !in freshlyVerifiedLowers }
                .forEach { spec ->
                    spendableUtxos.add(spec)
                    if (!spec.tokenId.isNullOrBlank() && spec.tokenAtoms > BigInteger.ZERO) {
                        tokenSpendableMap[spec.tokenId] =
                            (tokenSpendableMap[spec.tokenId] ?: BigInteger.ZERO) + spec.tokenAtoms
                    }
                }
            val carriedLockedCoinByAddrFull = HashMap<String, BigInteger>()
            for (prevLk in previousSnapshot.unbondingLocks) {
                val destLower = prevLk.destinationAddress.lowercase()
                if (destLower !in freshlyVerifiedLowers) {
                    carriedLockedCoinByAddrFull[destLower] =
                        (carriedLockedCoinByAddrFull[destLower] ?: BigInteger.ZERO) + prevLk.amountAtoms
                    if (prevLk.lockType == MintlayerLockType.POOL_STAKER_LOCK) {
                        unbondingLockedMlAtoms += prevLk.amountAtoms
                        continue
                    }
                    val resolved = resolveUnbondingLockDetails(
                        lockType = prevLk.lockType,
                        lockValue = prevLk.lockValue.takeIf { it > 0L },
                        sourceTxId = prevLk.sourceTxId,
                        chainTip = chainTip,
                        txHeightCache = txHeightCache,
                        txFundingMetaCache = txFundingMetaCache
                    )
                    val prevNeedsHeight = prevLk.lockType == MintlayerLockType.FOR_BLOCK_COUNT ||
                        prevLk.lockType == MintlayerLockType.FOR_SECONDS
                    val effFundingHeight = resolved.fundingBlockHeight ?: prevLk.fundingBlockHeight
                    val effMetaResolved = (resolved.metadataResolved || prevLk.metadataResolved) &&
                        (!prevNeedsHeight || effFundingHeight != null)
                    val effPendingMempool = when {
                        effFundingHeight != null || resolved.isConfirmedBlockIdKnown -> false
                        resolved.isPendingMempool -> true
                        resolved.metadataResolved -> false
                        else -> prevLk.isPendingMempool
                    }
                    unbondingLocks.add(
                        prevLk.copy(
                            remainingBlocksEstimate = resolved.remainingBlocks ?: prevLk.remainingBlocksEstimate,
                            fundingBlockHeight = effFundingHeight,
                            fundingBlockTimestampSec = resolved.fundingBlockTimestampSec ?: prevLk.fundingBlockTimestampSec,
                            originKind = if (resolved.originKind != UnbondingLockOriginKind.MATURITY_LOCK) resolved.originKind else prevLk.originKind,
                            originPoolId = resolved.originPoolId.ifBlank { prevLk.originPoolId },
                            originDelegationId = resolved.originDelegationId.ifBlank { prevLk.originDelegationId },
                            isPendingMempool = effPendingMempool,
                            metadataResolved = effMetaResolved
                        )
                    )
                    unbondingLockedMlAtoms += prevLk.amountAtoms
                }
            }
            previousSnapshot.htlcPositions
                .filter {
                    it.spendAddress.lowercase() !in freshlyVerifiedLowers &&
                        it.refundAddress.lowercase() !in freshlyVerifiedLowers
                }
                .forEach { prevH ->
                    val dedupKey = "${prevH.sourceTxId.trim().lowercase()}:${prevH.outputIndex}"
                    if (seenHtlcKeys.add(dedupKey)) {
                        val updatedRem = computeRemainingBlocksFromKnownHeight(
                            lockKind = prevH.refundLockKind,
                            lockValue = prevH.refundTimelockBlocks,
                            fundingBlockHeight = prevH.fundingBlockHeight,
                            chainTip = chainTip
                        ) ?: prevH.remainingBlocksEstimate
                        val updatedH = prevH.copy(remainingBlocksEstimate = updatedRem)
                        htlcPositions.add(updatedH)
                        if (!updatedH.tokenId.isNullOrBlank() && updatedH.amountAtoms > BigInteger.ZERO) {
                            tokenLockedMap[updatedH.tokenId] =
                                (tokenLockedMap[updatedH.tokenId] ?: BigInteger.ZERO) + updatedH.amountAtoms
                        } else if (updatedH.tokenId.isNullOrBlank() && updatedH.amountAtoms > BigInteger.ZERO) {
                            htlcLockedMlAtoms += updatedH.amountAtoms
                            val spLower = updatedH.spendAddress.trim().lowercase()
                            val rfLower = updatedH.refundAddress.trim().lowercase()
                            if (spLower.isNotBlank()) {
                                carriedLockedCoinByAddrFull[spLower] =
                                    (carriedLockedCoinByAddrFull[spLower] ?: BigInteger.ZERO) + updatedH.amountAtoms
                            }
                            if (rfLower.isNotBlank() && rfLower != spLower) {
                                carriedLockedCoinByAddrFull[rfLower] =
                                    (carriedLockedCoinByAddrFull[rfLower] ?: BigInteger.ZERO) + updatedH.amountAtoms
                            }
                        }
                    }
                }
            for (addrState in allDerived) {
                val lower = addrState.address.lowercase()
                if (lower !in freshlyVerifiedLowers && addrState.lockedAtoms > BigInteger.ZERO) {
                    val residualLocked = (addrState.lockedAtoms - (carriedLockedCoinByAddrFull[lower] ?: BigInteger.ZERO))
                        .max(BigInteger.ZERO)
                    unbondingLockedMlAtoms += residualLocked
                }
            }
            previousSnapshot.mergedTransactionIds.forEach { mergedTxIds.add(it) }
        } else if (anyTruncatedApiListing && previousSnapshot != null) {
            previousSnapshot.mergedTransactionIds.forEach { mergedTxIds.add(it) }
        }

        // Aggregate exact atom totals & spendable UTXOs across all discovered addresses
        for (addrState in allDerived) {
            addrState.txHistoryIds.forEach { mergedTxIds.add(it) }
            val lower = addrState.address.lowercase()
            val report = reportByAddr[lower]
            if (report == null || report.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR) {
                if (!isBranchScanComplete && previousSnapshot != null) {
                    spendableMlAtoms += addrState.liquidAtoms
                }
                continue
            }
            spendableMlAtoms += report.liquidAtoms
            var addrHtlcCoinAtoms = BigInteger.ZERO
            var addrUnbondingFromOutpoints = BigInteger.ZERO
            val addrSpendableTokenAtoms = HashMap<String, BigInteger>()
            val addrLockedTokenAtoms = HashMap<String, BigInteger>()
            for (htlcUtxo in report.htlcOutpoints) {
                val added = ingestHtlcUtxo(
                    htlcUtxo = htlcUtxo,
                    fallbackAddress = addrState.address,
                    ownLowerSet = ownLowerSet,
                    chainTip = chainTip,
                    txHeightCache = txHeightCache,
                    seenHtlcKeys = seenHtlcKeys,
                    htlcPositions = htlcPositions,
                    tokenLockedMap = tokenLockedMap
                )
                htlcLockedMlAtoms += added
                addrHtlcCoinAtoms += added
            }
            if (report.lockedOutpoints.isNotEmpty()) {
                for (locked in report.lockedOutpoints) {
                    if (locked.lockType == MintlayerLockType.HTLC_CONTRACT ||
                        locked.utxoType.equals("Htlc", ignoreCase = true)
                    ) {
                        val added = ingestHtlcUtxo(
                            htlcUtxo = locked,
                            fallbackAddress = addrState.address,
                            ownLowerSet = ownLowerSet,
                            chainTip = chainTip,
                            txHeightCache = txHeightCache,
                            seenHtlcKeys = seenHtlcKeys,
                            htlcPositions = htlcPositions,
                            tokenLockedMap = tokenLockedMap
                        )
                        htlcLockedMlAtoms += added
                        addrHtlcCoinAtoms += added
                        continue
                    }
                    if (locked.isTokenV1 && locked.tokenId.isNotBlank()) {
                        val tAtoms = locked.rawTokenAtoms ?: BigInteger.ZERO
                        if (tAtoms > BigInteger.ZERO) {
                            tokenLockedMap[locked.tokenId] =
                                (tokenLockedMap[locked.tokenId] ?: BigInteger.ZERO) + tAtoms
                            addrLockedTokenAtoms[locked.tokenId] =
                                (addrLockedTokenAtoms[locked.tokenId] ?: BigInteger.ZERO) + tAtoms
                        }
                    } else if (locked.coinAtoms > BigInteger.ZERO) {
                        val isActivePoolStakerUtxo =
                            locked.lockType == MintlayerLockType.POOL_STAKER_LOCK ||
                                locked.utxoType.equals("CreateStakePool", ignoreCase = true) ||
                                locked.utxoType.equals("ProduceBlockFromStake", ignoreCase = true)
                        unbondingLockedMlAtoms += locked.coinAtoms
                        addrUnbondingFromOutpoints += locked.coinAtoms
                        if (!isActivePoolStakerUtxo) {
                            val resolved = resolveUnbondingLockDetails(
                                lockType = locked.lockType,
                                lockValue = locked.lockValue,
                                sourceTxId = locked.outpoint.sourceId,
                                chainTip = chainTip,
                                txHeightCache = txHeightCache,
                                txFundingMetaCache = txFundingMetaCache
                            )
                            unbondingLocks.add(
                                WalletUnbondingLockPosition(
                                    sourceTxId = locked.outpoint.sourceId,
                                    outputIndex = locked.outpoint.index,
                                    destinationAddress = locked.destination.ifBlank { addrState.address },
                                    amountAtoms = locked.coinAtoms,
                                    lockType = locked.lockType,
                                    lockValue = locked.lockValue ?: 0L,
                                    remainingBlocksEstimate = resolved.remainingBlocks,
                                    fundingBlockHeight = resolved.fundingBlockHeight,
                                    fundingBlockTimestampSec = resolved.fundingBlockTimestampSec,
                                    originKind = resolved.originKind,
                                    originPoolId = resolved.originPoolId,
                                    originDelegationId = resolved.originDelegationId,
                                    isPendingMempool = resolved.isPendingMempool,
                                    metadataResolved = resolved.metadataResolved
                                )
                            )
                        }
                    }
                }
                if (report.isAllUtxosTruncated && report.lockedAtoms > BigInteger.ZERO) {
                    val unlistedLocked = (report.lockedAtoms - addrHtlcCoinAtoms - addrUnbondingFromOutpoints)
                        .max(BigInteger.ZERO)
                    unbondingLockedMlAtoms += unlistedLocked
                }
            } else if (report.lockedAtoms > BigInteger.ZERO) {
                val nonHtlcLocked = (report.lockedAtoms - addrHtlcCoinAtoms).max(BigInteger.ZERO)
                unbondingLockedMlAtoms += nonHtlcLocked
            }

            val rawSpendable = utxosByAddr[lower].orEmpty()
            for (u in rawSpendable) {
                if (!u.outpoint.hasExplicitOutpoint) continue
                if (u.utxoType.equals("Htlc", ignoreCase = true) ||
                    u.lockType == MintlayerLockType.HTLC_CONTRACT
                ) {
                    htlcLockedMlAtoms += ingestHtlcUtxo(
                        htlcUtxo = u,
                        fallbackAddress = addrState.address,
                        ownLowerSet = ownLowerSet,
                        chainTip = chainTip,
                        txHeightCache = txHeightCache,
                        seenHtlcKeys = seenHtlcKeys,
                        htlcPositions = htlcPositions,
                        tokenLockedMap = tokenLockedMap
                    )
                    continue
                }
                if (u.utxoType.isNotBlank() &&
                    !u.utxoType.equals("Transfer", ignoreCase = true) &&
                    !u.utxoType.equals("LockThenTransfer", ignoreCase = true) &&
                    !u.utxoType.equals("IssueNft", ignoreCase = true)
                ) {
                    continue
                }
                val dest = u.destination.ifBlank { addrState.address }
                if (!dest.equals(addrState.address, ignoreCase = true)) continue
                val lockKind = mapLockKind(u.lockType)
                val lockVal = u.lockValue ?: 0L
                val isReward = u.outpoint.sourceType.contains("BlockReward", ignoreCase = true)
                val isUntransferredNft = u.utxoType.equals("IssueNft", ignoreCase = true)

                if ((u.isTokenV1 || isUntransferredNft) && u.tokenId.isNotBlank()) {
                    val tAtoms = u.rawTokenAtoms ?: if (isUntransferredNft) BigInteger.ONE else BigInteger.ZERO
                    if (tAtoms > BigInteger.ZERO) {
                        tokenSpendableMap[u.tokenId] = (tokenSpendableMap[u.tokenId] ?: BigInteger.ZERO) + tAtoms
                        addrSpendableTokenAtoms[u.tokenId] = (addrSpendableTokenAtoms[u.tokenId] ?: BigInteger.ZERO) + tAtoms
                        spendableUtxos.add(
                            SpendableUtxoInputSpec(
                                sourceIdHex = u.outpoint.sourceId,
                                outputIndex = u.outpoint.index,
                                isBlockReward = isReward,
                                ownerAddress = addrState.address,
                                chainType = addrState.chainType,
                                keyIndex = addrState.index,
                                coinAtoms = BigInteger.ZERO,
                                tokenId = u.tokenId,
                                tokenAtoms = tAtoms,
                                lockKind = lockKind,
                                lockValue = lockVal,
                                isUntransferredIssueNft = isUntransferredNft
                            )
                        )
                    }
                } else if (u.coinAtoms > BigInteger.ZERO) {
                    spendableUtxos.add(
                        SpendableUtxoInputSpec(
                            sourceIdHex = u.outpoint.sourceId,
                            outputIndex = u.outpoint.index,
                            isBlockReward = isReward,
                            ownerAddress = addrState.address,
                            chainType = addrState.chainType,
                            keyIndex = addrState.index,
                            coinAtoms = u.coinAtoms,
                            lockKind = lockKind,
                            lockValue = lockVal
                        )
                    )
                }
            }
            mergeReportSummaryTokens(
                report = report,
                addrSpendableTokenAtoms = addrSpendableTokenAtoms,
                addrLockedTokenAtoms = addrLockedTokenAtoms,
                tokenSpendableMap = tokenSpendableMap,
                tokenLockedMap = tokenLockedMap
            )
        }

        // Query delegations for active addresses (deduped by delegation_id).
        // When previousSnapshot is complete, only re-query changed/new addresses + existing delegation
        // owner addresses + 0/0, slashing 200+ redundant calls on large HD wallets to ~3-6 calls.
        val delegationsById = LinkedHashMap<String, WalletDelegationPosition>()
        val prevDelegationsByOwnerLower = HashMap<String, MutableList<WalletDelegationPosition>>()
        previousSnapshot?.delegations?.forEach { prevDlg ->
            val spendKey = prevDlg.spendDestination.trim().lowercase()
            if (spendKey.isNotBlank()) prevDelegationsByOwnerLower.getOrPut(spendKey) { ArrayList() }.add(prevDlg)
            val discKey = prevDlg.discoveredAtAddress.trim().lowercase()
            if (discKey.isNotBlank() && discKey != spendKey) {
                prevDelegationsByOwnerLower.getOrPut(discKey) { ArrayList() }.add(prevDlg)
            }
            if (!isBranchScanComplete) {
                // Seed previously verified delegations so truncated/rate-limited scans never wipe pool state
                delegationsById[prevDlg.delegationId.lowercase()] = prevDlg
            }
        }
        val targetDelegationAddresses: List<String> = if (previousSnapshot != null && previousSnapshot.isCompleteGapVerified) {
            val addrSet = LinkedHashSet<String>()
            allDerived.firstOrNull { it.chainType == HdChainType.EXTERNAL && it.index == 0 }
                ?.let { addrSet.add(it.address) }
            previousSnapshot.delegations.forEach { prevDlg ->
                val spend = prevDlg.spendDestination.trim()
                if (spend.isNotBlank() && spend.lowercase() in ownLowerSet) addrSet.add(spend)
                val disc = prevDlg.discoveredAtAddress.trim()
                if (disc.isNotBlank() && disc.lowercase() in ownLowerSet) addrSet.add(disc)
            }
            usedAddresses.forEach { state ->
                val lower = state.address.lowercase()
                val prev = prevAddrStateByLower[lower]
                val rep = reportByAddr[lower]
                if (prev == null ||
                    prev.txHistoryIds != state.txHistoryIds ||
                    rep?.isTransactionHistoryTruncated == true
                ) {
                    addrSet.add(state.address)
                }
            }
            addrSet.toList().ifEmpty { allDerived.take(1).map { it.address } }
        } else {
            usedAddresses.ifEmpty { allDerived.take(1) }.map { it.address }
        }
        var delegationFetchFailedForKnownOwner = false
        val delegationChunkSize = 8
        coroutineScope {
            targetDelegationAddresses.chunked(delegationChunkSize).forEach { chunk ->
                val results = chunk.map { addr ->
                    async { addr to indexer.fetchDelegationsListing(addr) }
                }.awaitAll()
                for ((addr, listing) in results) {
                    if (listing == null) {
                        val knownForAddr = prevDelegationsByOwnerLower[addr.lowercase()].orEmpty()
                        if (knownForAddr.isNotEmpty()) {
                            delegationFetchFailedForKnownOwner = true
                            knownForAddr.forEach { prevDlg ->
                                delegationsById.putIfAbsent(prevDlg.delegationId.lowercase(), prevDlg)
                            }
                        }
                        continue
                    }
                    if (listing.isTruncated) {
                        anyTruncatedApiListing = true
                    }
                    val arr = listing.items
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val dlgId = obj.optString("delegation_id", "").trim()
                        val poolId = obj.optString("pool_id", "").trim()
                        if (dlgId.isBlank()) continue
                        val balObj = obj.optJSONObject("balance")
                        val atoms = parseAtomsFlexible(balObj, obj.opt("balance"))
                        val nonce = obj.optString("next_nonce", "").trim().toLongOrNull()
                            ?: obj.optLong("next_nonce", 0L)
                        val creationHeight = obj.optLong("creation_block_height", -1L).takeIf { it >= 0L }
                        // Include active 0-balance newly created delegations too so users can immediately top-up/stake into them!
                        delegationsById[dlgId.lowercase()] = WalletDelegationPosition(
                            delegationId = dlgId,
                            poolId = poolId,
                            spendDestination = obj.optString("spend_destination", addr).ifBlank { addr },
                            balanceAtoms = atoms.max(BigInteger.ZERO),
                            nextNonce = nonce,
                            creationBlockHeight = creationHeight,
                            discoveredAtAddress = addr
                        )
                    }
                    // Core v1.5.0: when /address/{addr}/delegations is truncated at 1,000 items,
                    // never drop previously verified delegations for this address that may lie past row 1,000.
                    if (listing.isTruncated) {
                        prevDelegationsByOwnerLower[addr.lowercase()].orEmpty().forEach { prevDlg ->
                            delegationsById.putIfAbsent(prevDlg.delegationId.lowercase(), prevDlg)
                        }
                    }
                }
            }
        }
        val delegations = delegationsById.values.toList()
        val stakedMlAtoms = delegations.fold(BigInteger.ZERO) { acc, d -> acc + d.balanceAtoms }

        // Check unconcluded native DEX (mordr1) orders owned by any derived address for DEX-locked ML & MLS-01 tokens.
        // Core v1.5.3+ prefers exact per-address discovery (`GET /api/v2/address/{address}/orders` with
        // tip-pinned cursors verified across all pages & addresses); pre-v1.5.3 servers (HTTP 404 or null)
        // seamlessly fall back to global `/api/v2/order` pagination.
        val dexOrders = ArrayList<WalletDexLockedOrder>()
        val seenDexOrderIdsLower = HashSet<String>()
        var dexOrdersLockedMlAtoms = BigInteger.ZERO
        var allOrderPagesComplete = false
        var orderDiscoveryCatchupFailed = false
        if (usedAddresses.isNotEmpty()) {
            val targetOrderAddresses = LinkedHashSet<String>().apply {
                usedAddresses.forEach { add(it.address) }
                allDerived.firstOrNull { it.chainType == HdChainType.EXTERNAL && it.index == 0 }
                    ?.let { add(it.address) }
                previousSnapshot?.dexLockedOrders?.forEach { prevOrd ->
                    val dest = prevOrd.concludeDestination.trim()
                    if (dest.isNotBlank() && dest.lowercase() in ownLowerSet) add(dest)
                }
            }.toList()

            val orderWalk = walkMultiAddressOrders(targetOrderAddresses)
            var useLegacyGlobalOrderScan = false
            when (orderWalk.status) {
                AddressOrdersFetchStatus.OK -> {
                    for (obj in orderWalk.orders) {
                        val concludeDest = obj.optCleanString("conclude_destination")
                            .ifBlank { obj.optCleanString("conclude_key") }
                        if (concludeDest.isNotBlank() && concludeDest.lowercase() !in ownLowerSet) continue
                        val parsedOrd = parseWalletDexLockedOrder(obj) ?: continue
                        if (!seenDexOrderIdsLower.add(parsedOrd.orderId.lowercase())) continue
                        dexOrdersLockedMlAtoms += parsedOrd.lockedMlAtoms
                        if (!parsedOrd.giveTokenId.isNullOrBlank() && parsedOrd.remainingGiveAtoms > BigInteger.ZERO) {
                            tokenLockedMap[parsedOrd.giveTokenId] =
                                (tokenLockedMap[parsedOrd.giveTokenId] ?: BigInteger.ZERO) + parsedOrd.remainingGiveAtoms
                        }
                        val filledAskAtoms = (parsedOrd.initiallyAskedAtoms - parsedOrd.remainingAskAtoms).max(BigInteger.ZERO)
                        if (!parsedOrd.askTokenId.isNullOrBlank() && filledAskAtoms > BigInteger.ZERO) {
                            tokenLockedMap[parsedOrd.askTokenId] =
                                (tokenLockedMap[parsedOrd.askTokenId] ?: BigInteger.ZERO) + filledAskAtoms
                        }
                        dexOrders.add(parsedOrd)
                    }
                    allOrderPagesComplete = orderWalk.complete
                }
                AddressOrdersFetchStatus.NOT_SUPPORTED -> {
                    useLegacyGlobalOrderScan = true
                }
                AddressOrdersFetchStatus.STALE_CURSOR -> {
                    if (previousSnapshot == null) {
                        // Cold restore hit 3 consecutive tip shifts: fall back to global /api/v2/order
                        // so initial discovery still surfaces active orders instead of returning empty.
                        useLegacyGlobalOrderScan = true
                    } else {
                        orderDiscoveryCatchupFailed = true
                    }
                }
                AddressOrdersFetchStatus.CATCHUP_OR_RETRY -> {
                    orderDiscoveryCatchupFailed = true
                }
                AddressOrdersFetchStatus.ERROR -> {
                    orderDiscoveryCatchupFailed = true
                }
            }

            if (useLegacyGlobalOrderScan) {
                var orderPageOffset = 0
                val orderPageSize = 100
                for (page in 0 until 5) {
                    val openOrders = indexer.fetchOpenOrders(offset = orderPageOffset, items = orderPageSize) ?: break
                    for (i in 0 until openOrders.length()) {
                        val obj = openOrders.optJSONObject(i) ?: continue
                        val concludeDest = obj.optCleanString("conclude_destination")
                            .ifBlank { obj.optCleanString("conclude_key") }
                        if (concludeDest.lowercase() !in ownLowerSet) continue
                        val parsedOrd = parseWalletDexLockedOrder(obj) ?: continue
                        if (!seenDexOrderIdsLower.add(parsedOrd.orderId.lowercase())) continue
                        dexOrdersLockedMlAtoms += parsedOrd.lockedMlAtoms
                        if (!parsedOrd.giveTokenId.isNullOrBlank() && parsedOrd.remainingGiveAtoms > BigInteger.ZERO) {
                            tokenLockedMap[parsedOrd.giveTokenId] =
                                (tokenLockedMap[parsedOrd.giveTokenId] ?: BigInteger.ZERO) + parsedOrd.remainingGiveAtoms
                        }
                        val filledAskAtoms = (parsedOrd.initiallyAskedAtoms - parsedOrd.remainingAskAtoms).max(BigInteger.ZERO)
                        if (!parsedOrd.askTokenId.isNullOrBlank() && filledAskAtoms > BigInteger.ZERO) {
                            tokenLockedMap[parsedOrd.askTokenId] =
                                (tokenLockedMap[parsedOrd.askTokenId] ?: BigInteger.ZERO) + filledAskAtoms
                        }
                        dexOrders.add(parsedOrd)
                    }
                    if (openOrders.length() < orderPageSize) {
                        allOrderPagesComplete = true
                        break
                    }
                    orderPageOffset += orderPageSize
                }
            }

            // If DEX order pagination truncated (full final page or transient error), never assume
            // previously known orders are concluded — query each missing order directly by ID.
            if (!allOrderPagesComplete && previousSnapshot != null && previousSnapshot.dexLockedOrders.isNotEmpty()) {
                val missingPrevOrders = previousSnapshot.dexLockedOrders.filter {
                    it.orderId.lowercase() !in seenDexOrderIdsLower
                }
                if (missingPrevOrders.isNotEmpty()) {
                    coroutineScope {
                        missingPrevOrders.chunked(6).forEach { chunk ->
                            val fetched = chunk.map { prevOrd ->
                                async { prevOrd to indexer.fetchOrderDetail(prevOrd.orderId) }
                            }.awaitAll()
                            for ((prevOrd, detailObj) in fetched) {
                                val resolvedOrd = if (detailObj != null) {
                                    parseWalletDexLockedOrder(detailObj, fallbackOrder = prevOrd)
                                } else {
                                    // Keep previously known order when direct lookup fails
                                    prevOrd
                                }
                                if (resolvedOrd != null && seenDexOrderIdsLower.add(resolvedOrd.orderId.lowercase())) {
                                    dexOrdersLockedMlAtoms += resolvedOrd.lockedMlAtoms
                                    if (!resolvedOrd.giveTokenId.isNullOrBlank() && resolvedOrd.remainingGiveAtoms > BigInteger.ZERO) {
                                        tokenLockedMap[resolvedOrd.giveTokenId] =
                                            (tokenLockedMap[resolvedOrd.giveTokenId] ?: BigInteger.ZERO) + resolvedOrd.remainingGiveAtoms
                                    }
                                    val filledAskAtoms = (resolvedOrd.initiallyAskedAtoms - resolvedOrd.remainingAskAtoms).max(BigInteger.ZERO)
                                    if (!resolvedOrd.askTokenId.isNullOrBlank() && filledAskAtoms > BigInteger.ZERO) {
                                        tokenLockedMap[resolvedOrd.askTokenId] =
                                            (tokenLockedMap[resolvedOrd.askTokenId] ?: BigInteger.ZERO) + filledAskAtoms
                                    }
                                    dexOrders.add(resolvedOrd)
                                }
                            }
                        }
                    }
                }
            }
        }

        val isCompleteGap = isBranchScanComplete && !delegationFetchFailedForKnownOwner && !orderDiscoveryCatchupFailed
        val preservePrevTokens = (!isCompleteGap || anyTruncatedApiListing) && previousSnapshot != null

        // Resolve MLS-01 token & NFT holdings metadata (preserving verified holdings on incomplete/truncated sync)
        val prevTokenHoldingsById = previousSnapshot?.tokenHoldings?.associateBy { it.tokenId }.orEmpty()
        val allTokenIds = LinkedHashSet<String>().apply {
            addAll(tokenSpendableMap.keys)
            addAll(tokenLockedMap.keys)
            if (preservePrevTokens) {
                previousSnapshot!!.tokenHoldings.forEach { add(it.tokenId) }
            }
        }.toList()
        val holdings = coroutineScope {
            allTokenIds.map { tid ->
                async {
                    val spendAtoms = tokenSpendableMap[tid] ?: BigInteger.ZERO
                    val lockAtoms = tokenLockedMap[tid] ?: BigInteger.ZERO
                    val prev = prevTokenHoldingsById[tid]
                    if (preservePrevTokens && prev != null && spendAtoms == BigInteger.ZERO && lockAtoms == BigInteger.ZERO) {
                        prev
                    } else {
                        val (sym, decimals, iconUrl) = indexer.resolveTokenDecimalsAndSymbol(tid)
                        var isNft = decimals == 0 && (spendAtoms + lockAtoms) == BigInteger.ONE
                        var nftName = ""
                        var nftDesc = ""
                        if (isNft || sym.isBlank()) {
                            val nftJson = indexer.fetchNftMetadata(tid)
                            if (nftJson != null && (nftJson.has("name") || nftJson.has("ticker") || nftJson.has("owner"))) {
                                isNft = true
                                nftName = extractStringOrNested(nftJson, "name")
                                nftDesc = extractStringOrNested(nftJson, "description")
                            }
                        }
                        WalletAssetHolding(
                            tokenId = tid,
                            symbol = sym.ifBlank { nftName.ifBlank { prev?.symbol?.takeIf { it.isNotBlank() } ?: tid.take(12) } },
                            decimals = if (isNft) 0 else decimals,
                            spendableAtoms = spendAtoms,
                            lockedAtoms = lockAtoms,
                            isNft = isNft,
                            iconUrl = iconUrl.ifBlank { prev?.iconUrl.orEmpty() },
                            nftName = nftName.ifBlank { prev?.nftName.orEmpty() },
                            nftDescription = nftDesc.ifBlank { prev?.nftDescription.orEmpty() }
                        )
                    }
                }
            }.awaitAll()
        }.sortedWith(compareBy<WalletAssetHolding> { it.isNft }.thenByDescending { it.totalAtoms })

        val nextReceiveIdx = if (isCompleteGap || previousSnapshot == null) {
            externalBranch.nextUnusedIndex
        } else {
            maxOf(externalBranch.nextUnusedIndex, previousSnapshot.nextUnusedReceiveIndex)
        }
        val nextChangeIdx = if (isCompleteGap || previousSnapshot == null) {
            changeBranch.nextUnusedIndex
        } else {
            maxOf(changeBranch.nextUnusedIndex, previousSnapshot.nextUnusedChangeIndex)
        }
        val primaryAddr = allDerived.firstOrNull { it.chainType == HdChainType.EXTERNAL && it.index == 0 }?.address
            ?: cryptoEngine.deriveReceivingAddress(accountPubKeyBlob, 0)
        val nextReceiveAddr = allDerived.firstOrNull { it.chainType == HdChainType.EXTERNAL && it.index == nextReceiveIdx }?.address
            ?: cryptoEngine.deriveReceivingAddress(accountPubKeyBlob, nextReceiveIdx)
        val nextChangeAddr = allDerived.firstOrNull { it.chainType == HdChainType.CHANGE && it.index == nextChangeIdx }?.address
            ?: cryptoEngine.deriveChangeAddress(accountPubKeyBlob, nextChangeIdx)

        val nowSyncMs = System.currentTimeMillis()
        val enrichedUnbondingLocks = enrichUnbondingLocksWithDelegations(unbondingLocks, delegations)
        val effectiveTransientErrors = totalTransientErrors + (if (delegationFetchFailedForKnownOwner) 1 else 0)
        NonCustodialWalletSnapshot(
            primaryReceiveAddress = primaryAddr,
            nextUnusedReceiveAddress = nextReceiveAddr,
            nextUnusedReceiveIndex = nextReceiveIdx,
            nextUnusedChangeAddress = nextChangeAddr,
            nextUnusedChangeIndex = nextChangeIdx,
            chainTipHeight = chainTip,
            spendableMlAtoms = spendableMlAtoms,
            stakedMlAtoms = stakedMlAtoms,
            unbondingLockedMlAtoms = unbondingLockedMlAtoms,
            dexLockedMlAtoms = dexOrdersLockedMlAtoms + htlcLockedMlAtoms,
            derivedAddresses = allDerived,
            spendableUtxos = spendableUtxos,
            delegations = delegations,
            unbondingLocks = enrichedUnbondingLocks,
            dexLockedOrders = dexOrders,
            htlcPositions = htlcPositions,
            tokenHoldings = holdings,
            mergedTransactionIds = mergedTxIds.toList(),
            syncedAtMs = nowSyncMs,
            transientErrorCount = effectiveTransientErrors,
            isCompleteGapVerified = isCompleteGap,
            lastFullGapAuditAtMs = if (isCompleteGap) nowSyncMs else (previousSnapshot?.lastFullGapAuditAtMs ?: 0L),
            hasTruncatedApiListing = anyTruncatedApiListing
        )
    }

    private data class BranchScanResult(
        val addresses: List<DerivedHdAddressState>,
        val nextUnusedIndex: Int,
        val reportsByAddr: Map<String, AddressUtxoReconciliationReport>,
        val spendableByAddr: Map<String, List<MintlayerParsedUtxo>>,
        val transientErrorCount: Int = 0,
        val lastErrorHttpStatus: Int = 0,
        val wasTruncatedByErrors: Boolean = false
    )

    private fun buildPreviousHintsMap(
        previousSnapshot: NonCustodialWalletSnapshot?,
        requireCompleteGapVerified: Boolean = true
    ): Map<String, PreviousAddressSyncHint> {
        if (previousSnapshot == null ||
            previousSnapshot.hasTruncatedApiListing ||
            (requireCompleteGapVerified && !previousSnapshot.isCompleteGapVerified)
        ) return emptyMap()
        val utxosByOwnerLower = previousSnapshot.spendableUtxos.groupBy { it.ownerAddress.lowercase() }
        val lockAddrsLower = HashSet<String>().apply {
            previousSnapshot.unbondingLocks.forEach { add(it.destinationAddress.lowercase()) }
            previousSnapshot.htlcPositions.forEach {
                add(it.spendAddress.lowercase())
                add(it.refundAddress.lowercase())
            }
        }
        val out = HashMap<String, PreviousAddressSyncHint>(previousSnapshot.derivedAddresses.size)
        for (addrState in previousSnapshot.derivedAddresses) {
            val lower = addrState.address.lowercase()
            val prevSpecs = utxosByOwnerLower[lower].orEmpty()
            val cachedCoinSum = prevSpecs
                .filter { it.tokenId.isNullOrBlank() }
                .fold(BigInteger.ZERO) { acc, spec -> acc + spec.coinAtoms }
            // P1-2: Do not supply a delta hint when cached spendable coin UTXOs do not reconcile
            // atom-for-atom with addrState.liquidAtoms (e.g. a prior summary-only sync with empty UTXOs).
            // Omitting the hint forces a fresh live `/spendable-utxos` & `/all-utxos` reconciliation.
            if (cachedCoinSum != addrState.liquidAtoms) {
                continue
            }
            val hasTokensOnAddr = prevSpecs.any { !it.tokenId.isNullOrBlank() }
            val hasLocksOrTokens = addrState.lockedAtoms > BigInteger.ZERO ||
                lower in lockAddrsLower ||
                hasTokensOnAddr
            val parsedSpendable = prevSpecs.map { spec ->
                MintlayerParsedUtxo(
                    outpoint = MintlayerOutpoint(
                        sourceType = if (spec.isBlockReward) "BlockReward" else "Transaction",
                        sourceId = spec.sourceIdHex,
                        index = spec.outputIndex,
                        hasExplicitOutpoint = true
                    ),
                    utxoType = when {
                        spec.isUntransferredIssueNft -> "IssueNft"
                        spec.lockKind == SpendableLockEncodingKind.NONE -> "Transfer"
                        else -> "LockThenTransfer"
                    },
                    destination = spec.ownerAddress,
                    isTokenV1 = !spec.tokenId.isNullOrBlank(),
                    tokenId = spec.tokenId.orEmpty(),
                    coinAtoms = spec.coinAtoms,
                    rawTokenAtoms = spec.tokenAtoms.takeIf { !spec.tokenId.isNullOrBlank() },
                    lockType = when (spec.lockKind) {
                        SpendableLockEncodingKind.FOR_BLOCK_COUNT -> MintlayerLockType.FOR_BLOCK_COUNT
                        SpendableLockEncodingKind.FOR_SECONDS -> MintlayerLockType.FOR_SECONDS
                        SpendableLockEncodingKind.UNTIL_HEIGHT -> MintlayerLockType.UNTIL_HEIGHT
                        SpendableLockEncodingKind.UNTIL_TIME -> MintlayerLockType.UNTIL_TIME
                        SpendableLockEncodingKind.NONE -> MintlayerLockType.NONE
                    },
                    lockValue = spec.lockValue.takeIf { it > 0L }
                )
            }
            out[lower] = PreviousAddressSyncHint(
                address = addrState.address,
                liquidAtoms = addrState.liquidAtoms,
                lockedAtoms = addrState.lockedAtoms,
                txHistoryIds = addrState.txHistoryIds,
                spendableAllOutpoints = parsedSpendable,
                hasLocksOrTokens = hasLocksOrTokens,
                utxoCrossChecked = previousSnapshot.isCompleteGapVerified
            )
        }
        return out
    }

    private suspend fun scanBranch(
        accountPubKeyBlob: ByteArray,
        chainType: HdChainType,
        prevHintsByLower: Map<String, PreviousAddressSyncHint> = emptyMap(),
        inlineRetryBudget: AtomicInteger = AtomicInteger(2),
        preVerifiedReportsByLower: Map<String, AddressUtxoReconciliationReport> = emptyMap(),
        branchBatchSize: Int = batchSize
    ): BranchScanResult = coroutineScope {
        val discovered = ArrayList<DerivedHdAddressState>()
        val reports = LinkedHashMap<String, AddressUtxoReconciliationReport>()
        val spendables = LinkedHashMap<String, List<MintlayerParsedUtxo>>()

        var currentIndex = 0
        var consecutiveUnused = 0
        var lastUsedIndex = -1
        var transientErrors = 0
        var consecutiveTransientErrors = 0
        var consecutiveCatchup503s = 0
        var lastTransientStatus = 0
        var truncatedByErrors = false

        while (consecutiveUnused < gapLimit && currentIndex < maxIndicesPerBranch) {
            val remainingGap = (gapLimit - consecutiveUnused).coerceAtLeast(1)
            val count = minOf(branchBatchSize.coerceAtLeast(1), remainingGap, maxIndicesPerBranch - currentIndex)
            val batchSpecs = (0 until count).map { offset ->
                val idx = currentIndex + offset
                val addr = when (chainType) {
                    HdChainType.EXTERNAL -> cryptoEngine.deriveReceivingAddress(accountPubKeyBlob, idx)
                    HdChainType.CHANGE -> cryptoEngine.deriveChangeAddress(accountPubKeyBlob, idx)
                }
                idx to addr
            }

            val batchResults = batchSpecs.map { (idx, addr) ->
                async {
                    val lower = addr.lowercase()
                    val preVerified = preVerifiedReportsByLower[lower]
                    var report = preVerified ?: indexer.reconcileAddressWithHint(addr, prevHintsByLower[lower])
                    val isCatchup503 = report.httpStatus == 503 &&
                        MintlayerApiV2Client.isCatchupInProgressBody(report.diagnosticDetail)
                    if (preVerified == null &&
                        report.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR &&
                        !isCatchup503 &&
                        inlineRetryBudget.decrementAndGet() >= 0
                    ) {
                        delay(450L)
                        report = indexer.reconcileAddressWithHint(addr, prevHintsByLower[lower])
                    }
                    val isUsed = report.transactionHistoryIds.isNotEmpty() ||
                        report.liquidAtoms > BigInteger.ZERO ||
                        report.lockedAtoms > BigInteger.ZERO ||
                        report.mls01Tokens.isNotEmpty() ||
                        report.htlcOutpoints.isNotEmpty()
                    val spendableList = when {
                        report.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR -> emptyList()
                        !isUsed -> emptyList()
                        report.hasEmbeddedSpendableUtxos -> report.spendableAllOutpoints
                        else -> indexer.fetchSpendableUtxos(addr)
                    }
                    Triple(idx, addr, Pair(report, spendableList))
                }
            }.awaitAll()

            for ((idx, addr, pair) in batchResults) {
                val (report, utxos) = pair
                val lower = addr.lowercase()
                reports[lower] = report
                if (report.status == UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR) {
                    // Core v1.5+: HTTP 503 "Indexing catch-up in progress" or HTTP 429 rate-limit MUST NOT be treated
                    // as an empty/unused address — never advance consecutiveUnused or fabricate a
                    // zero-balance DerivedHdAddressState for a transiently unreachable address!
                    transientErrors++
                    consecutiveTransientErrors++
                    if (report.httpStatus == 503 && MintlayerApiV2Client.isCatchupInProgressBody(report.diagnosticDetail)) {
                        consecutiveCatchup503s++
                    } else {
                        consecutiveCatchup503s = 0
                    }
                    lastTransientStatus = report.httpStatus
                } else {
                    val state = DerivedHdAddressState(
                        address = addr,
                        chainType = chainType,
                        index = idx,
                        liquidAtoms = report.liquidAtoms,
                        lockedAtoms = report.lockedAtoms,
                        txHistoryIds = report.transactionHistoryIds
                    )
                    discovered.add(state)
                    if (utxos.isNotEmpty()) {
                        spendables[lower] = utxos
                    }
                    consecutiveTransientErrors = 0
                    consecutiveCatchup503s = 0
                    if (state.isUsed || report.mls01Tokens.isNotEmpty() || report.htlcOutpoints.isNotEmpty()) {
                        lastUsedIndex = idx
                        consecutiveUnused = 0
                    } else {
                        consecutiveUnused++
                    }
                }
            }
            if (consecutiveCatchup503s >= 2 || consecutiveTransientErrors >= 3 || transientErrors >= 8) {
                truncatedByErrors = true
                break
            }
            currentIndex += count
        }

        BranchScanResult(
            addresses = discovered,
            nextUnusedIndex = (lastUsedIndex + 1).coerceAtLeast(0),
            reportsByAddr = reports,
            spendableByAddr = spendables,
            transientErrorCount = transientErrors,
            lastErrorHttpStatus = lastTransientStatus,
            wasTruncatedByErrors = truncatedByErrors || transientErrors > 0
        )
    }

    private suspend fun mergeReportSummaryTokens(
        report: AddressUtxoReconciliationReport,
        addrSpendableTokenAtoms: Map<String, BigInteger>,
        addrLockedTokenAtoms: Map<String, BigInteger>,
        tokenSpendableMap: MutableMap<String, BigInteger>,
        tokenLockedMap: MutableMap<String, BigInteger>
    ) {
        if (report.mls01Tokens.isEmpty()) return
        if (!report.isSpendableUtxosTruncated && report.status != UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED) {
            return
        }
        for (tk in report.mls01Tokens) {
            val tid = tk.tokenId.trim()
            if (tid.isBlank()) continue
            val (_, decimals, _) = indexer.resolveTokenDecimalsAndSymbol(tid)
            val scale = BigDecimal.TEN.pow(decimals.coerceIn(0, 18))
            val reportSpendAtoms = if (tk.spendableBalance.isFinite() && tk.spendableBalance > 0.0) {
                BigDecimal.valueOf(tk.spendableBalance).multiply(scale).toBigInteger()
            } else {
                BigInteger.ZERO
            }
            val reportLockAtoms = if (tk.lockedBalance.isFinite() && tk.lockedBalance > 0.0) {
                BigDecimal.valueOf(tk.lockedBalance).multiply(scale).toBigInteger()
            } else {
                BigInteger.ZERO
            }
            val alreadySpend = addrSpendableTokenAtoms[tid] ?: BigInteger.ZERO
            val alreadyLock = addrLockedTokenAtoms[tid] ?: BigInteger.ZERO
            val missingSpend = (reportSpendAtoms - alreadySpend).max(BigInteger.ZERO)
            val missingLock = (reportLockAtoms - alreadyLock).max(BigInteger.ZERO)
            if (missingSpend > BigInteger.ZERO) {
                tokenSpendableMap[tid] = (tokenSpendableMap[tid] ?: BigInteger.ZERO) + missingSpend
            }
            if (missingLock > BigInteger.ZERO) {
                tokenLockedMap[tid] = (tokenLockedMap[tid] ?: BigInteger.ZERO) + missingLock
            }
        }
    }

    private suspend fun ingestHtlcUtxo(
        htlcUtxo: MintlayerParsedUtxo,
        fallbackAddress: String,
        ownLowerSet: Set<String>,
        chainTip: Long,
        txHeightCache: MutableMap<String, Long?>,
        seenHtlcKeys: MutableSet<String>,
        htlcPositions: MutableList<WalletHtlcPosition>,
        tokenLockedMap: MutableMap<String, BigInteger>
    ): BigInteger {
        val srcId = htlcUtxo.outpoint.sourceId.trim()
        val key = "${srcId.lowercase()}:${htlcUtxo.outpoint.index}"
        if (!seenHtlcKeys.add(key)) return BigInteger.ZERO

        val lockKind = mapHtlcLockKind(htlcUtxo.htlcRefundLockKind)
        val (remBlocks, fundingHeight) = resolveHtlcRemainingBlocksAndFundingHeight(
            lockKind = lockKind,
            lockValue = htlcUtxo.lockValue,
            sourceTxId = srcId,
            chainTip = chainTip,
            txHeightCache = txHeightCache
        )
        val resolvedSpend = htlcUtxo.htlcSpendKey.ifBlank { htlcUtxo.destination.ifBlank { fallbackAddress } }
        val resolvedRefund = htlcUtxo.htlcRefundKey.trim()
        // P2-15: Preserve nullable lockValue verbatim (NEVER fabricate `?: 720L` when missing!).
        val lockVal: Long? = htlcUtxo.lockValue

        if (htlcUtxo.isTokenV1 && htlcUtxo.tokenId.isNotBlank()) {
            val tAtoms = htlcUtxo.rawTokenAtoms ?: BigInteger.ZERO
            if (tAtoms > BigInteger.ZERO) {
                tokenLockedMap[htlcUtxo.tokenId] = (tokenLockedMap[htlcUtxo.tokenId] ?: BigInteger.ZERO) + tAtoms
                val (sym, decs, _) = indexer.resolveTokenDecimalsAndSymbol(htlcUtxo.tokenId)
                htlcPositions.add(
                    WalletHtlcPosition(
                        sourceTxId = srcId,
                        outputIndex = htlcUtxo.outpoint.index,
                        amountAtoms = tAtoms,
                        tokenId = htlcUtxo.tokenId,
                        assetSymbol = sym.ifBlank { "MLS-01" },
                        decimals = decs.coerceIn(0, 18),
                        secretHashHex = htlcUtxo.htlcSecretHashHex,
                        spendAddress = resolvedSpend,
                        refundAddress = resolvedRefund,
                        refundTimelockBlocks = lockVal,
                        remainingBlocksEstimate = remBlocks,
                        canUserClaim = resolvedSpend.lowercase() in ownLowerSet,
                        canUserRefund = resolvedRefund.lowercase() in ownLowerSet,
                        refundLockKind = lockKind,
                        fundingBlockHeight = fundingHeight
                    )
                )
            }
            return BigInteger.ZERO
        } else if (htlcUtxo.coinAtoms > BigInteger.ZERO) {
            htlcPositions.add(
                WalletHtlcPosition(
                    sourceTxId = srcId,
                    outputIndex = htlcUtxo.outpoint.index,
                    amountAtoms = htlcUtxo.coinAtoms,
                    assetSymbol = "ML",
                    secretHashHex = htlcUtxo.htlcSecretHashHex,
                    spendAddress = resolvedSpend,
                    refundAddress = resolvedRefund,
                    refundTimelockBlocks = lockVal,
                    remainingBlocksEstimate = remBlocks,
                    canUserClaim = resolvedSpend.lowercase() in ownLowerSet,
                    canUserRefund = resolvedRefund.lowercase() in ownLowerSet,
                    refundLockKind = lockKind,
                    fundingBlockHeight = fundingHeight
                )
            )
            return htlcUtxo.coinAtoms
        }
        return BigInteger.ZERO
    }

    private fun mapHtlcLockKind(lockType: MintlayerLockType): SpendableLockEncodingKind = when (lockType) {
        MintlayerLockType.FOR_BLOCK_COUNT -> SpendableLockEncodingKind.FOR_BLOCK_COUNT
        MintlayerLockType.FOR_SECONDS -> SpendableLockEncodingKind.FOR_SECONDS
        MintlayerLockType.UNTIL_HEIGHT -> SpendableLockEncodingKind.UNTIL_HEIGHT
        MintlayerLockType.UNTIL_TIME -> SpendableLockEncodingKind.UNTIL_TIME
        else -> SpendableLockEncodingKind.NONE
    }

    private fun computeRemainingBlocksFromKnownHeight(
        lockKind: SpendableLockEncodingKind,
        lockValue: Long?,
        fundingBlockHeight: Long?,
        chainTip: Long
    ): Long? {
        if (lockValue == null || lockValue < 0L || chainTip <= 0L) return null
        return when (lockKind) {
            SpendableLockEncodingKind.UNTIL_HEIGHT -> (lockValue - chainTip).coerceAtLeast(0L)
            SpendableLockEncodingKind.FOR_BLOCK_COUNT -> {
                if (fundingBlockHeight != null && fundingBlockHeight >= 0L) {
                    ((fundingBlockHeight + lockValue) - chainTip).coerceAtLeast(0L)
                } else null
            }
            else -> null
        }
    }

    internal data class TxFundingMetadata(
        val blockHeight: Long? = null,
        val blockTimestampSec: Long? = null,
        val originKind: UnbondingLockOriginKind = UnbondingLockOriginKind.MATURITY_LOCK,
        val originPoolId: String = "",
        val originDelegationId: String = "",
        val blockId: String = "",
        val confirmations: Long? = null
    )

    private data class ResolvedUnbondingDetails(
        val remainingBlocks: Long? = null,
        val fundingBlockHeight: Long? = null,
        val fundingBlockTimestampSec: Long? = null,
        val originKind: UnbondingLockOriginKind = UnbondingLockOriginKind.MATURITY_LOCK,
        val originPoolId: String = "",
        val originDelegationId: String = "",
        val isPendingMempool: Boolean = false,
        val isConfirmedBlockIdKnown: Boolean = false,
        val metadataResolved: Boolean = false
    )

    private suspend fun resolveTxFundingMetaCached(
        sourceTxId: String,
        chainTip: Long,
        txHeightCache: MutableMap<String, Long?>,
        txFundingMetaCache: MutableMap<String, TxFundingMetadata?>
    ): TxFundingMetadata? {
        val txKey = sourceTxId.trim().lowercase()
        if (txKey.isBlank()) return null
        if (txFundingMetaCache.containsKey(txKey)) {
            return txFundingMetaCache[txKey]
        }
        val fetchedMeta = try {
            val (txJson, fromCache) = indexer.fetchTransactionDetailWithFreshness(txKey)
            if (txJson != null) {
                var extracted = extractTxFundingMetadata(txJson)
                if (extracted.blockHeight == null && extracted.blockId.isNotBlank()) {
                    val resolvedHeight = indexer.fetchBlockHeightById(extracted.blockId)
                        ?: if (!fromCache &&
                            extracted.confirmations != null &&
                            extracted.confirmations > 0L &&
                            chainTip > 0L
                        ) {
                            (chainTip - extracted.confirmations + 1L).coerceAtLeast(0L)
                        } else {
                            null
                        }
                    if (resolvedHeight != null) {
                        extracted = extracted.copy(blockHeight = resolvedHeight)
                    }
                }
                extracted
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        txFundingMetaCache[txKey] = fetchedMeta
        if (fetchedMeta?.blockHeight != null) {
            txHeightCache[txKey] = fetchedMeta.blockHeight
        } else if (!txHeightCache.containsKey(txKey)) {
            txHeightCache[txKey] = null
        }
        return fetchedMeta
    }

    private suspend fun resolveTxBlockHeightCached(
        sourceTxId: String,
        chainTip: Long,
        txHeightCache: MutableMap<String, Long?>
    ): Long? {
        val txKey = sourceTxId.trim().lowercase()
        if (txKey.isBlank()) return null
        if (txHeightCache.containsKey(txKey)) {
            return txHeightCache[txKey]
        }
        val fetchedHeight = try {
            val (txJson, fromCache) = indexer.fetchTransactionDetailWithFreshness(txKey)
            if (txJson != null) {
                val meta = extractTxFundingMetadata(txJson)
                meta.blockHeight ?: if (meta.blockId.isNotBlank()) {
                    indexer.fetchBlockHeightById(meta.blockId)
                        ?: if (!fromCache &&
                            meta.confirmations != null &&
                            meta.confirmations > 0L &&
                            chainTip > 0L
                        ) {
                            (chainTip - meta.confirmations + 1L).coerceAtLeast(0L)
                        } else {
                            null
                        }
                } else {
                    null
                }
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        txHeightCache[txKey] = fetchedHeight
        return fetchedHeight
    }

    private suspend fun resolveUnbondingLockDetails(
        lockType: MintlayerLockType,
        lockValue: Long?,
        sourceTxId: String,
        chainTip: Long,
        txHeightCache: MutableMap<String, Long?>,
        txFundingMetaCache: MutableMap<String, TxFundingMetadata?>
    ): ResolvedUnbondingDetails {
        val meta = if (sourceTxId.isNotBlank()) {
            resolveTxFundingMetaCached(sourceTxId, chainTip, txHeightCache, txFundingMetaCache)
        } else null
        val originKind = meta?.originKind ?: UnbondingLockOriginKind.MATURITY_LOCK
        val originPoolId = meta?.originPoolId.orEmpty()
        val originDelegationId = meta?.originDelegationId.orEmpty()
        val fundingHeight = meta?.blockHeight
        val fundingTs = meta?.blockTimestampSec
        val needsFundingHeight = lockType == MintlayerLockType.FOR_BLOCK_COUNT ||
            lockType == MintlayerLockType.FOR_SECONDS
        val metaResolved = meta != null && (!needsFundingHeight || fundingHeight != null)
        val isPendingMempool = meta != null &&
            fundingHeight == null &&
            meta.blockId.isBlank() &&
            (meta.confirmations ?: 0L) <= 0L
        val isConfirmedBlockIdKnown = meta != null && meta.blockId.isNotBlank()

        return when (lockType) {
            MintlayerLockType.UNTIL_HEIGHT -> {
                val targetH = lockValue?.takeIf { it >= 0L }
                val rem = if (targetH != null && chainTip > 0L) {
                    (targetH - chainTip).coerceAtLeast(0L)
                } else null
                ResolvedUnbondingDetails(
                    remainingBlocks = rem,
                    fundingBlockHeight = fundingHeight,
                    fundingBlockTimestampSec = fundingTs,
                    originKind = originKind,
                    originPoolId = originPoolId,
                    originDelegationId = originDelegationId,
                    isPendingMempool = isPendingMempool,
                    isConfirmedBlockIdKnown = isConfirmedBlockIdKnown,
                    metadataResolved = metaResolved
                )
            }
            MintlayerLockType.FOR_BLOCK_COUNT -> {
                val blockCount = lockValue?.takeIf { it > 0L } ?: 7_200L
                val rem = if (fundingHeight != null && fundingHeight >= 0L && chainTip > 0L) {
                    ((fundingHeight + blockCount) - chainTip).coerceAtLeast(0L)
                } else {
                    blockCount
                }
                ResolvedUnbondingDetails(
                    remainingBlocks = rem,
                    fundingBlockHeight = fundingHeight,
                    fundingBlockTimestampSec = fundingTs,
                    originKind = originKind,
                    originPoolId = originPoolId,
                    originDelegationId = originDelegationId,
                    isPendingMempool = isPendingMempool,
                    isConfirmedBlockIdKnown = isConfirmedBlockIdKnown,
                    metadataResolved = metaResolved
                )
            }
            MintlayerLockType.FOR_SECONDS, MintlayerLockType.UNTIL_TIME -> {
                ResolvedUnbondingDetails(
                    remainingBlocks = null,
                    fundingBlockHeight = fundingHeight,
                    fundingBlockTimestampSec = fundingTs,
                    originKind = originKind,
                    originPoolId = originPoolId,
                    originDelegationId = originDelegationId,
                    isPendingMempool = isPendingMempool,
                    isConfirmedBlockIdKnown = isConfirmedBlockIdKnown,
                    metadataResolved = metaResolved
                )
            }
            else -> ResolvedUnbondingDetails(
                remainingBlocks = null,
                fundingBlockHeight = fundingHeight,
                fundingBlockTimestampSec = fundingTs,
                originKind = originKind,
                originPoolId = originPoolId,
                originDelegationId = originDelegationId,
                isPendingMempool = isPendingMempool,
                isConfirmedBlockIdKnown = isConfirmedBlockIdKnown,
                metadataResolved = metaResolved
            )
        }
    }

    private fun enrichUnbondingLocksWithDelegations(
        locks: List<WalletUnbondingLockPosition>,
        delegations: List<WalletDelegationPosition>
    ): List<WalletUnbondingLockPosition> {
        val eligibleLocks = locks.filter { it.lockType != MintlayerLockType.POOL_STAKER_LOCK }
        if (eligibleLocks.isEmpty()) return emptyList()
        val poolByDelegId = delegations.associate {
            it.delegationId.trim().lowercase() to it.poolId.trim()
        }
        return eligibleLocks.map { lk ->
            if (lk.originPoolId.isBlank() && lk.originDelegationId.isNotBlank()) {
                val matchedPool = poolByDelegId[lk.originDelegationId.trim().lowercase()].orEmpty()
                if (matchedPool.isNotBlank()) lk.copy(originPoolId = matchedPool) else lk
            } else {
                lk
            }
        }.sortedWith(
            compareBy<WalletUnbondingLockPosition> { it.isMatured() }
                .thenBy { it.remainingSecondsEstimate() ?: Long.MAX_VALUE }
                .thenByDescending { it.amountAtoms }
        )
    }

    private suspend fun resolveHtlcRemainingBlocksAndFundingHeight(
        lockKind: SpendableLockEncodingKind,
        lockValue: Long?,
        sourceTxId: String,
        chainTip: Long,
        txHeightCache: MutableMap<String, Long?>
    ): Pair<Long?, Long?> {
        if (lockValue == null || lockValue < 0L) return null to null
        return when (lockKind) {
            SpendableLockEncodingKind.UNTIL_HEIGHT -> {
                val rem = if (chainTip > 0L) (lockValue - chainTip).coerceAtLeast(0L) else null
                rem to null
            }
            SpendableLockEncodingKind.FOR_BLOCK_COUNT -> {
                val fundingHeight = resolveTxBlockHeightCached(sourceTxId, chainTip, txHeightCache)
                val rem = computeRemainingBlocksFromKnownHeight(
                    lockKind = lockKind,
                    lockValue = lockValue,
                    fundingBlockHeight = fundingHeight,
                    chainTip = chainTip
                )
                rem to fundingHeight
            }
            else -> null to null
        }
    }

    private data class MultiAddressOrdersWalk(
        val status: AddressOrdersFetchStatus,
        val orders: List<JSONObject>,
        val complete: Boolean
    )

    /**
     * Walks Core v1.5.3 `GET /api/v2/address/{address}/orders` across one or more derived
     * addresses while verifying an identical `(block_id, block_height)` tip across every page
     * and address, restarting cleanly on HTTP 409 `stale_cursor` or tip shift, and aborting
     * early on HTTP 503 catch-up so upgrading indexers are never hammered across all addresses.
     */
    private suspend fun walkMultiAddressOrders(
        addresses: List<String>,
        maxPagesPerAddress: Int = 20,
        maxTipRestarts: Int = 2
    ): MultiAddressOrdersWalk {
        if (addresses.isEmpty()) {
            return MultiAddressOrdersWalk(
                status = AddressOrdersFetchStatus.OK,
                orders = emptyList(),
                complete = true
            )
        }
        val boundedPages = maxPagesPerAddress.coerceIn(1, 50)
        val boundedRestarts = maxTipRestarts.coerceIn(0, 5)
        for (restartAttempt in 0..boundedRestarts) {
            var hasSharedTip = false
            var sharedBlockId = ""
            var sharedBlockHeight = 0L
            val candidateOrders = ArrayList<JSONObject>()
            var tipMovedOrStale = false
            var endpointNotSupported = false
            var hitCatchupOrRetry = false
            var anyIncomplete = false

            for (addr in addresses) {
                var cursor: String? = null
                val seenCursors = HashSet<String>()
                var addrComplete = false
                for (pageIdx in 0 until boundedPages) {
                    val page = indexer.fetchAddressOrdersPage(address = addr, items = 50, cursor = cursor)
                    if (page == null || page.status == AddressOrdersFetchStatus.NOT_SUPPORTED) {
                        endpointNotSupported = true
                        break
                    }
                    if (page.status == AddressOrdersFetchStatus.STALE_CURSOR) {
                        tipMovedOrStale = true
                        break
                    }
                    if (page.status == AddressOrdersFetchStatus.CATCHUP_OR_RETRY) {
                        hitCatchupOrRetry = true
                        anyIncomplete = true
                        break
                    }
                    if (page.status != AddressOrdersFetchStatus.OK) {
                        anyIncomplete = true
                        break
                    }
                    if (!hasSharedTip) {
                        hasSharedTip = true
                        sharedBlockId = page.blockId
                        sharedBlockHeight = page.blockHeight
                    } else if (page.blockId != sharedBlockId || page.blockHeight != sharedBlockHeight) {
                        tipMovedOrStale = true
                        break
                    }
                    candidateOrders.addAll(page.orders)
                    if (page.complete) {
                        addrComplete = true
                        break
                    }
                    val next = page.nextCursor
                    if (next.isNullOrBlank() || !seenCursors.add(next)) {
                        anyIncomplete = true
                        break
                    }
                    cursor = next
                }
                if (endpointNotSupported || tipMovedOrStale || hitCatchupOrRetry) break
                if (!addrComplete) anyIncomplete = true
            }

            if (endpointNotSupported) {
                return MultiAddressOrdersWalk(
                    status = AddressOrdersFetchStatus.NOT_SUPPORTED,
                    orders = emptyList(),
                    complete = false
                )
            }
            if (tipMovedOrStale) {
                continue
            }
            if (hitCatchupOrRetry) {
                return MultiAddressOrdersWalk(
                    status = AddressOrdersFetchStatus.CATCHUP_OR_RETRY,
                    orders = emptyList(),
                    complete = false
                )
            }
            return MultiAddressOrdersWalk(
                status = AddressOrdersFetchStatus.OK,
                orders = candidateOrders,
                complete = !anyIncomplete
            )
        }
        return MultiAddressOrdersWalk(
            status = AddressOrdersFetchStatus.STALE_CURSOR,
            orders = emptyList(),
            complete = false
        )
    }

    private suspend fun parseWalletDexLockedOrder(
        obj: JSONObject,
        fallbackOrder: WalletDexLockedOrder? = null
    ): WalletDexLockedOrder? {
        if (MintlayerApiV2Client.isOrderConcluded(obj)) {
            return null
        }
        val orderId = obj.optCleanString("order_id").ifBlank { fallbackOrder?.orderId.orEmpty() }
        if (orderId.isBlank()) return null
        val concludeDest = obj.optCleanString("conclude_destination")
            .ifBlank { obj.optCleanString("conclude_key") }
            .ifBlank { fallbackOrder?.concludeDestination.orEmpty() }

        val giveCurr = obj.optJSONObject("give_currency")
        val askCurr = obj.optJSONObject("ask_currency")
        val giveType = giveCurr?.optCleanString("type").orEmpty()
        val askType = askCurr?.optCleanString("type").orEmpty()
        val giveTid = giveCurr?.optCleanString("token_id")?.takeIf { it.isNotEmpty() }
            ?: fallbackOrder?.giveTokenId?.takeIf { giveType.isBlank() || !giveType.equals("Coin", ignoreCase = true) }
        val askTid = askCurr?.optCleanString("token_id")?.takeIf { it.isNotEmpty() }
            ?: fallbackOrder?.askTokenId?.takeIf { askType.isBlank() || !askType.equals("Coin", ignoreCase = true) }
        val isGivingMl = giveType.equals("Coin", ignoreCase = true) || (giveType.isBlank() && giveTid == null)
        val isAskingMl = askType.equals("Coin", ignoreCase = true) || (askType.isBlank() && askTid == null)

        // Core v1.5.3 exposes explicit `give_decimals` / `ask_decimals` (null when unissued token precision is unknown).
        val explicitGiveDec = MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(obj, "give_decimals")
        val explicitAskDec = MintlayerApiV2Client.parseExplicitOrderDecimalsOrNull(obj, "ask_decimals")
        val hasExplicitNullGiveDec = MintlayerApiV2Client.hasExplicitNullOrderDecimals(obj, "give_decimals")
        val hasExplicitNullAskDec = MintlayerApiV2Client.hasExplicitNullOrderDecimals(obj, "ask_decimals")

        val (giveSymResolved, giveDecsResolved) = if (isGivingMl || giveTid == null) {
            "ML" to (explicitGiveDec ?: 11)
        } else {
            val (s, d, _) = indexer.resolveTokenDecimalsAndSymbol(giveTid)
            val resolvedSym = s.ifBlank {
                giveCurr?.optCleanString("symbol").orEmpty()
                    .ifBlank { fallbackOrder?.giveSymbol?.takeIf { it.isNotBlank() && it != "MLS-01" }.orEmpty() }
                    .ifBlank { "MLS-01" }
            }
            val resolvedDec = explicitGiveDec
                ?: if (s.isNotBlank()) d.coerceIn(0, 18)
                else if (hasExplicitNullGiveDec) 0
                else if (d in 0..18) d.coerceIn(0, 18)
                else (fallbackOrder?.giveDecimals ?: 11).coerceIn(0, 18)
            resolvedSym to resolvedDec
        }
        val (askSymResolved, askDecsResolved) = if (isAskingMl || askTid == null) {
            "ML" to (explicitAskDec ?: 11)
        } else {
            val (s, d, _) = indexer.resolveTokenDecimalsAndSymbol(askTid)
            val resolvedSym = s.ifBlank {
                askCurr?.optCleanString("symbol").orEmpty()
                    .ifBlank { fallbackOrder?.askSymbol?.takeIf { it.isNotBlank() && it != "MLS-01" }.orEmpty() }
                    .ifBlank { "MLS-01" }
            }
            val resolvedDec = explicitAskDec
                ?: if (s.isNotBlank()) d.coerceIn(0, 18)
                else if (hasExplicitNullAskDec) 0
                else if (d in 0..18) d.coerceIn(0, 18)
                else (fallbackOrder?.askDecimals ?: 11).coerceIn(0, 18)
            resolvedSym to resolvedDec
        }

        val remGiveAtoms = parseAtomsFlexible(obj.optJSONObject("give_balance"), obj.opt("give_balance"), giveDecsResolved)
        val remAskAtoms = parseAtomsFlexible(obj.optJSONObject("ask_balance"), obj.opt("ask_balance"), askDecsResolved)
        val initGiveAtoms = parseAtomsFlexible(obj.optJSONObject("initially_given"), obj.opt("initially_given"), giveDecsResolved)
            .let { if (it > BigInteger.ZERO) it else fallbackOrder?.initiallyGivenAtoms?.takeIf { prev -> prev > BigInteger.ZERO } ?: remGiveAtoms }
        val initAskAtoms = parseAtomsFlexible(obj.optJSONObject("initially_asked"), obj.opt("initially_asked"), askDecsResolved)
            .let { if (it > BigInteger.ZERO) it else fallbackOrder?.initiallyAskedAtoms?.takeIf { prev -> prev > BigInteger.ZERO } ?: remAskAtoms }
        val filledAskAtoms = (initAskAtoms - remAskAtoms).max(BigInteger.ZERO)
        val nonceText = MintlayerApiV2Client.parseOrderNonceDisplayString(obj, fallbackOrder?.nextNonce ?: 0L)
        val orderNonce = nonceText.toLongOrNull() ?: (fallbackOrder?.nextNonce ?: 0L)
        val isFrozen = MintlayerApiV2Client.isOrderFrozen(obj)

        // Core v1.5.3 exposes explicit `"concluded"` boolean: a fully filled order can still be unconcluded.
        // Only apply the zero-balance drop heuristic when the server did not include an explicit `concluded` flag.
        val hasExplicitConcludedFlag = MintlayerApiV2Client.hasExplicitOrderConcludedFlag(obj)
        if (!hasExplicitConcludedFlag &&
            remGiveAtoms == BigInteger.ZERO && remAskAtoms == BigInteger.ZERO && filledAskAtoms == BigInteger.ZERO &&
            (obj.has("give_balance") || obj.has("ask_balance"))
        ) {
            return null
        }

        val lockedMlForOrder = (if (isGivingMl) remGiveAtoms else BigInteger.ZERO) +
            (if (isAskingMl) filledAskAtoms else BigInteger.ZERO)

        return WalletDexLockedOrder(
            orderId = orderId,
            concludeDestination = concludeDest,
            lockedMlAtoms = lockedMlForOrder,
            giveSymbol = giveSymResolved,
            askSymbol = askSymResolved,
            giveDecimals = giveDecsResolved,
            askDecimals = askDecsResolved,
            giveTokenId = giveTid,
            askTokenId = askTid,
            initiallyGivenAtoms = initGiveAtoms,
            initiallyAskedAtoms = initAskAtoms,
            remainingGiveAtoms = remGiveAtoms,
            remainingAskAtoms = remAskAtoms,
            nextNonce = orderNonce,
            isFrozen = isFrozen
        )
    }

    private fun mapLockKind(lockType: MintlayerLockType): SpendableLockEncodingKind = when (lockType) {
        MintlayerLockType.FOR_BLOCK_COUNT -> SpendableLockEncodingKind.FOR_BLOCK_COUNT
        MintlayerLockType.FOR_SECONDS -> SpendableLockEncodingKind.FOR_SECONDS
        MintlayerLockType.UNTIL_HEIGHT -> SpendableLockEncodingKind.UNTIL_HEIGHT
        MintlayerLockType.UNTIL_TIME -> SpendableLockEncodingKind.UNTIL_TIME
        else -> SpendableLockEncodingKind.NONE
    }

    private fun parseAtomsFlexible(obj: JSONObject?, raw: Any?, decimals: Int = 11): BigInteger {
        val scale = BigDecimal.TEN.pow(decimals.coerceIn(0, 18))
        val amtObj = obj?.optJSONObject("amount") ?: obj
        if (amtObj != null) {
            val a = amtObj.optCleanString("atoms")
            a.toBigIntegerOrNull()?.let { return it.max(BigInteger.ZERO) }
            val dec = amtObj.optCleanString("decimal").toBigDecimalOrNull()
            if (dec != null) {
                if (dec < BigDecimal.ZERO) return BigInteger.ZERO
                return dec.multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger().max(BigInteger.ZERO)
            }
        }
        val str = raw?.toString()?.trim().orEmpty()
        str.toBigIntegerOrNull()?.let { return it.max(BigInteger.ZERO) }
        str.toBigDecimalOrNull()?.let { dec ->
            if (dec < BigDecimal.ZERO) return BigInteger.ZERO
            return dec.multiply(scale).setScale(0, RoundingMode.DOWN).toBigInteger().max(BigInteger.ZERO)
        }
        return BigInteger.ZERO
    }

    private fun extractStringOrNested(json: JSONObject, field: String): String {
        val nested = json.optJSONObject(field)
        if (nested != null) {
            return nested.optString("string", "").trim()
        }
        val flat = json.optString(field, "").trim()
        return if (flat.startsWith("{")) "" else flat
    }

    companion object {
        const val DEFAULT_GAP_LIMIT = 20
        const val DEFAULT_MAX_INDICES_PER_BRANCH = 2_000

        private fun parseNonNegativeLongField(obj: JSONObject?, key: String): Long? {
            if (obj == null || !obj.has(key) || obj.isNull(key)) return null
            return when (val raw = obj.opt(key)) {
                is Number -> raw.toLong().takeIf { it >= 0L }
                is String -> raw.trim().toLongOrNull()?.takeIf { it >= 0L }
                else -> null
            }
        }

        internal fun extractTxFundingMetadata(txJson: JSONObject): TxFundingMetadata {
            val blockObj = txJson.optJSONObject("block")
            val blockHeight = parseNonNegativeLongField(txJson, "block_height")
                ?: parseNonNegativeLongField(blockObj, "height")
                ?: parseNonNegativeLongField(blockObj, "block_height")
            val blockId = txJson.optCleanString("block_id")
                .ifBlank { blockObj?.optCleanString("id").orEmpty() }
            val confirmations = MintlayerApiV2Client.parseOptionalConfirmationsLong(txJson)

            val rawTs = when {
                txJson.optJSONObject("timestamp") != null ->
                    parseNonNegativeLongField(txJson.optJSONObject("timestamp"), "timestamp") ?: -1L
                txJson.has("timestamp") && !txJson.isNull("timestamp") ->
                    parseNonNegativeLongField(txJson, "timestamp") ?: -1L
                txJson.optJSONObject("block_timestamp") != null ->
                    parseNonNegativeLongField(txJson.optJSONObject("block_timestamp"), "timestamp") ?: -1L
                txJson.has("block_timestamp") && !txJson.isNull("block_timestamp") ->
                    parseNonNegativeLongField(txJson, "block_timestamp") ?: -1L
                else -> -1L
            }
            val blockTimestampSec = when {
                rawTs > 10_000_000_000L -> rawTs / 1000L // ms -> s
                rawTs > 1_000_000_000L -> rawTs
                else -> null
            }

            var originKind = UnbondingLockOriginKind.MATURITY_LOCK
            var originPoolId = ""
            var originDelegationId = ""

            val inputsArr = txJson.optJSONArray("inputs")
            if (inputsArr != null) {
                for (i in 0 until inputsArr.length()) {
                    val item = inputsArr.optJSONObject(i) ?: continue
                    val inputObj = item.optJSONObject("input") ?: item
                    val utxoObj = item.optJSONObject("utxo")
                    val accountObj = inputObj.optJSONObject("account")
                        ?: inputObj.optJSONObject("account_spending")
                        ?: item.optJSONObject("account")
                        ?: item.optJSONObject("account_spending")
                    val accountContentObj = accountObj?.optJSONObject("content")
                        ?: inputObj.optJSONObject("content")
                    val effectiveAccount = accountObj ?: inputObj
                    val accountType = effectiveAccount.optCleanString("account_type")
                        .ifBlank { effectiveAccount.optCleanString("type") }
                        .ifBlank { accountContentObj?.optCleanString("account_type").orEmpty() }
                        .ifBlank { accountContentObj?.optCleanString("type").orEmpty() }
                        .ifBlank { inputObj.optCleanString("account_type") }
                        .ifBlank { item.optCleanString("account_type") }
                    val inputType = inputObj.optCleanString("input_type")
                        .ifBlank { inputObj.optCleanString("type") }
                        .ifBlank { item.optCleanString("input_type") }
                    val utxoType = utxoObj?.optCleanString("type").orEmpty()
                    val candidateDelegId = accountContentObj?.optCleanString("delegation_id")
                        ?.ifBlank { effectiveAccount.optCleanString("delegation_id") }
                        ?.ifBlank { inputObj.optCleanString("delegation_id") }
                        ?.ifBlank { item.optCleanString("delegation_id") }
                        ?: effectiveAccount.optCleanString("delegation_id")
                            .ifBlank { inputObj.optCleanString("delegation_id") }
                            .ifBlank { item.optCleanString("delegation_id") }

                    if (utxoType.equals("CreateStakePool", ignoreCase = true) ||
                        utxoType.equals("ProduceBlockFromStake", ignoreCase = true) ||
                        inputType.contains("Decommission", ignoreCase = true)
                    ) {
                        originKind = UnbondingLockOriginKind.POOL_DECOMMISSION
                        val pid = utxoObj?.optCleanString("pool_id").orEmpty()
                            .ifBlank { utxoObj?.optJSONObject("data")?.optCleanString("pool_id").orEmpty() }
                            .ifBlank { accountContentObj?.optCleanString("pool_id").orEmpty() }
                            .ifBlank { inputObj.optCleanString("pool_id") }
                            .ifBlank { item.optCleanString("pool_id") }
                        if (pid.startsWith("mpool1", ignoreCase = true) && originPoolId.isBlank()) {
                            originPoolId = pid
                        }
                    } else if (accountType.equals("DelegationBalance", ignoreCase = true) ||
                        accountType.contains("Delegation", ignoreCase = true) ||
                        candidateDelegId.startsWith("mdelg1", ignoreCase = true) ||
                        candidateDelegId.startsWith("mdlg1", ignoreCase = true)
                    ) {
                        if (originKind != UnbondingLockOriginKind.POOL_DECOMMISSION) {
                            originKind = UnbondingLockOriginKind.DELEGATION_UNBOND
                        }
                        if ((candidateDelegId.startsWith("mdelg1", ignoreCase = true) ||
                                candidateDelegId.startsWith("mdlg1", ignoreCase = true)) &&
                            originDelegationId.isBlank()
                        ) {
                            originDelegationId = candidateDelegId
                        }
                        val pid = accountContentObj?.optCleanString("pool_id").orEmpty()
                            .ifBlank { effectiveAccount.optCleanString("pool_id") }
                            .ifBlank { inputObj.optCleanString("pool_id") }
                            .ifBlank { item.optCleanString("pool_id") }
                        if (pid.startsWith("mpool1", ignoreCase = true) && originPoolId.isBlank()) {
                            originPoolId = pid
                        }
                    }
                }
            }

            return TxFundingMetadata(
                blockHeight = blockHeight,
                blockTimestampSec = blockTimestampSec,
                originKind = originKind,
                originPoolId = originPoolId,
                originDelegationId = originDelegationId,
                blockId = blockId,
                confirmations = confirmations
            )
        }
    }
}
