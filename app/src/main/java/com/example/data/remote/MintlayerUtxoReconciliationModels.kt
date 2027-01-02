package com.example.data.remote

import com.example.data.model.MintlayerNetwork
import com.example.data.model.Mls01TokenBalance
import java.math.BigDecimal
import java.math.BigInteger
import org.json.JSONArray
import org.json.JSONObject

/**
 * Result of parsing an API v2 listing response under Mintlayer Core v1.5.0's capped listing
 * contract (`api-server/web-server/src/api/v2.rs`):
 *  - When <= 1,000 rows, the server returns a bare JSON array `[...]`, yielding `isTruncated = false`.
 *  - When > 1,000 rows, the server returns `{ "items": [...], "truncated": true }`, yielding
 *    `isTruncated = true`.
 */
data class ParsedApiListingResult(
    val items: JSONArray,
    val isTruncated: Boolean = false
)

/**
 * Status of a Mintlayer Core v1.5.3+ `GET /api/v2/address/{address}/orders` request.
 *  - [OK]: Valid JSON page returned at `(blockId, blockHeight)`.
 *  - [NOT_SUPPORTED]: HTTP 404 from a pre-v1.5.3 API server (caller should fall back to `/api/v2/order`).
 *  - [STALE_CURSOR]: HTTP 409 `{"error":"stale_cursor"}` (indexed tip moved; discard entire walk and restart).
 *  - [CATCHUP_OR_RETRY]: HTTP 503 (schema 31->32 upgrade / index unavailable), HTTP 429, or network failure.
 *  - [ERROR]: HTTP 400 or malformed response payload.
 */
enum class AddressOrdersFetchStatus {
    OK,
    NOT_SUPPORTED,
    STALE_CURSOR,
    CATCHUP_OR_RETRY,
    ERROR
}

data class AddressOrdersPageResult(
    val status: AddressOrdersFetchStatus,
    val blockId: String = "",
    val blockHeight: Long = 0L,
    val orders: List<JSONObject> = emptyList(),
    val nextCursor: String? = null,
    val complete: Boolean = false,
    val httpStatus: Int = 0
)

data class AddressOrdersWalkResult(
    val status: AddressOrdersFetchStatus,
    val blockId: String = "",
    val blockHeight: Long = 0L,
    val orders: List<JSONObject> = emptyList(),
    val complete: Boolean = false
)

/**
 * Configuration for [MintlayerApiV2Client], pinned by default to the official
 * Mintlayer Mainnet API v2 server (`https://api-server.mintlayer.org/api/v2`).
 */
data class MintlayerApiV2Config(
    val baseUrl: String = MintlayerNetwork.API_SERVER_V2_BASE,
    val connectTimeoutMs: Long = 12_000L,
    val readTimeoutMs: Long = 25_000L,
    val maxRetries: Int = 3,
    val baseRetryDelayMs: Long = 600L,
    val rateLimitRetryDelayMs: Long = if (baseRetryDelayMs >= 500L) 1_500L else (baseRetryDelayMs * 2L).coerceAtLeast(1L),
    val enforceStrictBech32mChecksum: Boolean = true
) {
    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')
}

/**
 * Canonical Mintlayer UTXO outpoint (`source_id` + output `index`).
 */
data class MintlayerOutpoint(
    val sourceType: String,
    val sourceId: String,
    val index: Int,
    val hasExplicitOutpoint: Boolean
) {
    val canonicalKey: String = "${sourceType.lowercase()}:${sourceId.lowercase()}:$index"
}

/**
 * Classification of Mintlayer UTXO spending conditions and lock rules.
 */
enum class MintlayerLockType(val displayLabel: String) {
    NONE("Spendable"),
    FOR_BLOCK_COUNT("Block-Count Maturity Lock"),
    FOR_SECONDS("Relative Seconds Timelock"),
    UNTIL_HEIGHT("Block-Height Timelock"),
    UNTIL_TIME("Epoch Timestamp Timelock"),
    HTLC_CONTRACT("HTLC Atomic Swap Contract"),
    POOL_STAKER_LOCK("PoS Stake Pool / Block Reward Lock"),
    UNSPECIFIED_LOCK("Protocol Locked UTXO")
}

/**
 * Single parsed entry from `/api/v2/address/{address}/spendable-utxos` or `/all-utxos`.
 */
data class MintlayerParsedUtxo(
    val outpoint: MintlayerOutpoint,
    val utxoType: String,
    val destination: String,
    val isTokenV1: Boolean,
    val tokenId: String = "",
    val coinAtoms: BigInteger = BigInteger.ZERO,
    val rawTokenAtoms: BigInteger? = null,
    val rawTokenDecimal: BigDecimal? = null,
    val lockType: MintlayerLockType = MintlayerLockType.NONE,
    val lockValue: Long? = null,
    val htlcSecretHashHex: String = "",
    val htlcSpendKey: String = "",
    val htlcRefundKey: String = "",
    val htlcRefundLockKind: MintlayerLockType = MintlayerLockType.UNSPECIFIED_LOCK
)

/**
 * On-chain MLS-01 fungible token metadata resolved from `GET /api/v2/token/{token_id}`.
 */
data class Mls01TokenMetadata(
    val tokenId: String,
    val symbol: String,
    val numberOfDecimals: Int,
    val isLocked: Boolean = false,
    val metadataUri: String = "",
    val iconUrl: String = ""
)

/**
 * Outcome of 3-way Mintlayer Mainnet API v2 address accounting reconciliation
 * (`/address/{addr}` vs `/address/{addr}/spendable-utxos` vs `/address/{addr}/all-utxos`).
 */
enum class UtxoReconciliationStatus(
    val badgeLabel: String,
    val isAuthoritativeUtxoSet: Boolean
) {
    EXACT_UTXO_AND_SUMMARY_MATCH(
        badgeLabel = "EXACT UTXO MATCH • 0 ATOM DRIFT",
        isAuthoritativeUtxoSet = true
    ),
    UTXO_AUTHORITATIVE_RESOLVED(
        badgeLabel = "UTXO SET AUTHORITATIVE • OUTPOINTS RECONCILED",
        isAuthoritativeUtxoSet = true
    ),
    TIP_SKEW_AUTO_RECONCILED(
        badgeLabel = "TIP-SKEW RE-SYNCED • EXACT UTXO MATCH",
        isAuthoritativeUtxoSet = true
    ),
    PARTIAL_SPENDABLE_UTXO_VERIFIED(
        badgeLabel = "SPENDABLE UTXOS VERIFIED • SUMMARY LOCKED",
        isAuthoritativeUtxoSet = true
    ),
    SUMMARY_ONLY_VERIFIED(
        badgeLabel = "INDEXER SUMMARY VERIFIED",
        isAuthoritativeUtxoSet = false
    ),
    UNINDEXED_ZERO_ADDRESS(
        badgeLabel = "0 UTXOS ON MAINNET",
        isAuthoritativeUtxoSet = true
    ),
    REJECTED_NON_MAINNET_OR_MALFORMED(
        badgeLabel = "NON-MAINNET OR INVALID ADDRESS",
        isAuthoritativeUtxoSet = false
    ),
    TRANSIENT_INDEXER_ERROR(
        badgeLabel = "SYNC RETRY PENDING",
        isAuthoritativeUtxoSet = false
    )
}

/**
 * Complete atom-exact accounting & reconciliation dossier for a single Mintlayer Mainnet address.
 */
data class AddressUtxoReconciliationReport(
    val address: String,
    val status: UtxoReconciliationStatus,
    val httpStatus: Int,
    val chainTipHeight: Long? = null,
    val liquidAtoms: BigInteger = BigInteger.ZERO,
    val lockedAtoms: BigInteger = BigInteger.ZERO,
    val summaryLiquidAtoms: BigInteger = BigInteger.ZERO,
    val summaryLockedAtoms: BigInteger = BigInteger.ZERO,
    val tipSkewRetried: Boolean = false,
    val spendableCoinUtxoCount: Int = 0,
    val lockedCoinUtxoCount: Int = 0,
    val timelockUtxoCount: Int = 0,
    val htlcUtxoCount: Int = 0,
    val stakerLockUtxoCount: Int = 0,
    val spendableOutpoints: List<MintlayerParsedUtxo> = emptyList(),
    val spendableAllOutpoints: List<MintlayerParsedUtxo> = emptyList(),
    val hasEmbeddedSpendableUtxos: Boolean = false,
    val lockedOutpoints: List<MintlayerParsedUtxo> = emptyList(),
    val htlcOutpoints: List<MintlayerParsedUtxo> = emptyList(),
    val mls01Tokens: List<Mls01TokenBalance> = emptyList(),
    val transactionHistoryIds: List<String> = emptyList(),
    val diagnosticDetail: String? = null,
    val isTransactionHistoryTruncated: Boolean = false,
    val isSpendableUtxosTruncated: Boolean = false,
    val isAllUtxosTruncated: Boolean = false
) {
    val hasTruncatedApiListing: Boolean
        get() = isTransactionHistoryTruncated || isSpendableUtxosTruncated || isAllUtxosTruncated
    val totalCoinAtoms: BigInteger = liquidAtoms + lockedAtoms
    val liquidBalanceMl: Double = MintlayerNetwork.atomsBigIntegerToDecimalMl(liquidAtoms)
    val lockedBalanceMl: Double = MintlayerNetwork.atomsBigIntegerToDecimalMl(lockedAtoms)
    val totalCoinBalanceMl: Double = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalCoinAtoms)
    val liquidDriftAtoms: BigInteger = liquidAtoms - summaryLiquidAtoms
    val lockedDriftAtoms: BigInteger = lockedAtoms - summaryLockedAtoms
    val isZeroDriftMatch: Boolean =
        liquidDriftAtoms == BigInteger.ZERO && lockedDriftAtoms == BigInteger.ZERO
    val totalCoinUtxoCount: Int = spendableCoinUtxoCount + lockedCoinUtxoCount
    val utxoCrossChecked: Boolean = status.isAuthoritativeUtxoSet && httpStatus in 200..299
    val succeeded: Boolean =
        (httpStatus in 200..299 &&
            status != UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR &&
            status != UtxoReconciliationStatus.REJECTED_NON_MAINNET_OR_MALFORMED) ||
            status == UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS
    val auditSummaryLabel: String = status.badgeLabel
}

/**
 * Aggregated reconciliation result across a set of Mojito HD cluster addresses.
 */
data class ClusterUtxoReconciliationReport(
    val addressReports: Map<String, AddressUtxoReconciliationReport>,
    val totalLiquidAtoms: BigInteger,
    val totalLockedAtoms: BigInteger,
    val totalLiquidDriftAtoms: BigInteger,
    val totalLockedDriftAtoms: BigInteger,
    val spendableCoinUtxoCount: Int,
    val lockedCoinUtxoCount: Int,
    val timelockUtxoCount: Int,
    val htlcUtxoCount: Int,
    val stakerLockUtxoCount: Int,
    val tipSkewRetryCount: Int,
    val allUtxoEndpointsVerified: Boolean,
    val mls01Tokens: List<Mls01TokenBalance>,
    val hasTruncatedApiListing: Boolean = false
) {
    val totalCoinAtoms: BigInteger = totalLiquidAtoms + totalLockedAtoms
    val totalLiquidMl: Double = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalLiquidAtoms)
    val totalLockedMl: Double = MintlayerNetwork.atomsBigIntegerToDecimalMl(totalLockedAtoms)
    val isZeroDriftCluster: Boolean =
        totalLiquidDriftAtoms == BigInteger.ZERO && totalLockedDriftAtoms == BigInteger.ZERO
}

/**
 * Watch-only prior state hint for a previously synced Mintlayer address, allowing incremental
 * delta sync to skip redundant `/spendable-utxos` and `/all-utxos` calls when `/address/{addr}`
 * reports identical `transaction_history` and balances.
 */
data class PreviousAddressSyncHint(
    val address: String,
    val liquidAtoms: BigInteger,
    val lockedAtoms: BigInteger,
    val txHistoryIds: List<String>,
    val spendableAllOutpoints: List<MintlayerParsedUtxo> = emptyList(),
    val hasLocksOrTokens: Boolean = false,
    val utxoCrossChecked: Boolean = true
)
