package com.example.poolops

import android.net.Uri
import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt

open class PoolOpsHttpStatusException(
    val httpCode: Int,
    message: String
) : IllegalStateException(message)

class PoolOpsServerRejectedException(
    httpCode: Int,
    message: String
) : PoolOpsHttpStatusException(httpCode, message)

enum class PoolOpsNodeStatus(val badgeLabel: String) {
    HEALTHY("HEALTHY"),
    SYNCING("SYNCING"),
    DEGRADED("DEGRADED"),
    STAKING_PAUSED("STAKING PAUSED"),
    OFFLINE("OFFLINE");

    companion object {
        fun fromWire(raw: String?): PoolOpsNodeStatus {
            return when (raw?.trim()?.uppercase(Locale.US)) {
                "HEALTHY" -> HEALTHY
                "SYNCING" -> SYNCING
                "DEGRADED" -> DEGRADED
                "STAKING_PAUSED", "PAUSED" -> STAKING_PAUSED
                else -> OFFLINE
            }
        }
    }
}

data class PoolOpsPairingConfig(
    val nodeId: String,
    val label: String,
    val baseUrl: String,
    val certFingerprintSha256: String = "",
    val pairedAtMs: Long = System.currentTimeMillis()
)

data class ParsedPoolOpsPairingUri(
    val version: Int,
    val baseUrl: String,
    val token: String,
    val nodeId: String,
    val label: String,
    val certFingerprintSha256: String
) {
    override fun toString(): String {
        return "ParsedPoolOpsPairingUri(version=$version, baseUrl=$baseUrl, nodeId=$nodeId, label=$label, token=<REDACTED>)"
    }
}

data class PoolOpsTransportValidation(
    val isValid: Boolean,
    val normalizedBaseUrl: String = "",
    val isPrivateHttpOrigin: Boolean = false,
    val requiresPrivateHttpConfirmation: Boolean = false,
    val errorMessage: String = ""
)

data class PoolOpsSyncTelemetry(
    val isSynced: Boolean = false,
    val syncProgressPct: Double = 0.0,
    val isInitialBlockDownload: Boolean = false,
    val bestBlockHeight: Long = 0L,
    val bestBlockId: String = "",
    val bestBlockTimestampSec: Long = 0L,
    val tipLagSeconds: Long = 0L,
    val peerCount: Int = 0
)

data class PoolOpsStakingTelemetry(
    val stakingEnabled: Boolean = false,
    val activePoolsOperated: Int = 0,
    val walletLocked: Boolean = false,
    val lastBlockProducedHeight: Long = 0L,
    val lastBlockProducedAtMs: Long = 0L,
    val blocksProduced24h: Int = 0,
    val blocksProduced7d: Int = 0,
    val blocksProduced30d: Int = 0,
    val expectedBlocks7d: Double = 0.0,
    val uptimeSeconds: Long = 0L
)

data class PoolOpsNetworkPulseTelemetry(
    val currentHeight: Long = 0L,
    val targetBlockTimeSec: Int = 120,
    val observedAvgBlockTimeSec: Double? = null,
    val lastBlockTimestamp: String = "",
    val sampleCount: Int = 0
)

data class PoolOpsFleetYieldTelemetry(
    val activePoolCount: Int = 0,
    val totalPledgeMl: Double = 0.0,
    val totalDelegatedMl: Double = 0.0,
    val totalFleetStakeMl: Double = 0.0,
    val blocks24h: Int = 0,
    val blocks7d: Int = 0,
    val blocks30d: Int = 0,
    val estDailyYieldMl: Double = 0.0,
    val estMonthlyYieldMl: Double = 0.0
)

data class PoolOpsHarvestQueueTelemetry(
    val eligiblePoolCount: Int = 0,
    val nextBatchCount: Int = 0,
    val remainingAfterNextBatch: Int = 0,
    val inMempoolCooldownCount: Int = 0,
    val maxPerTick: Int = 5,
    val lastHarvestAt: String = "",
    val totalAutoHarvestedMl: Double = 0.0,
    val nextAutopilotSyncInSec: Int? = null
)

data class PoolOpsRpcIndexerTelemetry(
    val walletRpcLastLatencyMs: Long? = null,
    val walletRpcAvgLatencyMs: Long? = null,
    val walletRpcErrorCount: Int = 0,
    val nodeRpcLastLatencyMs: Long? = null,
    val indexerFreshPools: Int = 0,
    val indexerStalePools: Int = 0,
    val indexerTotalPools: Int = 0,
    val indexer429Count: Int = 0,
    val indexerErrorCount: Int = 0
)

data class PoolOpsPcSafetyTelemetry(
    val activeTier: String = "conservative",
    val activePools: Int = 0,
    val maxSafePools: Int = 0,
    val globalHardCap: Int = 250,
    val ramUsedPct: Double = 0.0,
    val ramUsedGb: Double = 0.0,
    val ramTotalGb: Double = 0.0,
    val ramPressureGatePct: Double = 90.0,
    val ramPressureBlocked: Boolean = false,
    val ssdFreeGb: Double = 0.0,
    val lowDiskBrakeActive: Boolean = false,
    val lowDiskThresholdGb: Double = 5.0
)

data class PoolOpsAnomalyItem(
    val id: String = "",
    val severity: String = "warning",
    val title: String = "",
    val detail: String = "",
    val poolId: String = ""
)

data class PoolOpsRedistributionTransfer(
    val id: String = "",
    val timestamp: String = "",
    val direction: String = "auto_fill_in", // harvest_out | auto_fill_in
    val poolLabel: String = "",
    val amountMl: Double = 0.0,
    val txHash: String = ""
)

data class PoolOpsRewardStrategyTelemetry(
    val mode: String = "sweep_to_wallet", // sweep_to_wallet | hold_and_accumulate | auto_fill_pools
    val launchBehavior: String = "manual_hold", // auto_launch | manual_hold
    val autoFillPhase: String = "accumulating_next_pool", // filling_pool | accumulating_next_pool | saturated_at_cap | paused
    val autoFillPoolSelection: String = "lowest_saturation", // lowest_saturation | selected_pool
    val autoFillTargetSaturationPct: Double = 100.0,
    val autoFillTargetCapMl: Double = 0.0,
    val autoFillActivePoolId: String = "",
    val autoFillActivePoolLabel: String = "",
    val autoFillActivePoolSaturationPct: Double? = null,
    val autoFillRemainingToTargetMl: Double = 0.0,
    val autoFillTotalFleetRemainingMl: Double = 0.0,
    val autoFillMinBatchMl: Double = 100.0,
    val harvestThresholdMl: Double = 0.0,
    val autoFillTotalStakedMl: Double = 0.0,
    val autoFillLastStakedAt: String = "",
    val autoFillStatusSummary: String = "",
    val nextPoolNumber: Int = 1,
    val nextPoolReserveMl: Double = 0.0,
    val nextPoolRequiredMl: Double = 40_025.0,
    val nextPoolProgressPct: Double = 0.0,
    val readyToLaunchPool: Boolean = false,
    val stagingSpendableMl: Double = 0.0,
    val flowHarvestedOutMl: Double = 0.0,
    val flowHarvestedOutCount: Int = 0,
    val flowLastHarvestOutAt: String = "",
    val flowMaturingHarvestMl: Double = 0.0,
    val flowMaturingHarvestCount: Int = 0,
    val flowNextMaturingBlocks: Long? = null,
    val flowAutoFilledInMl: Double = 0.0,
    val flowAutoFilledInCount: Int = 0,
    val flowRecentTransfers: List<PoolOpsRedistributionTransfer> = emptyList()
)

data class PoolOpsCompanionTelemetry(
    val nodeDaemonReachable: Boolean = false,
    val walletDaemonReachable: Boolean = false,
    val walletLiquidMl: Double = 0.0,
    val walletPendingRewardsMl: Double = 0.0,
    val networkPulse: PoolOpsNetworkPulseTelemetry = PoolOpsNetworkPulseTelemetry(),
    val fleetYield: PoolOpsFleetYieldTelemetry = PoolOpsFleetYieldTelemetry(),
    val harvestQueue: PoolOpsHarvestQueueTelemetry = PoolOpsHarvestQueueTelemetry(),
    val rewardStrategy: PoolOpsRewardStrategyTelemetry? = null,
    val rpcIndexer: PoolOpsRpcIndexerTelemetry = PoolOpsRpcIndexerTelemetry(),
    val pcSafety: PoolOpsPcSafetyTelemetry = PoolOpsPcSafetyTelemetry(),
    val anomalies: List<PoolOpsAnomalyItem> = emptyList()
)

data class PoolOpsCoreUpgradeReadiness(
    val targetVersion: String = CORE_RECOMMENDED_VERSION,
    val recommendedVersion: String = CORE_RECOMMENDED_VERSION,
    val installedVersion: String = "",
    val nodeDaemonVersion: String = "",
    val walletDaemonVersion: String = "",
    val consensusForkHeight: Long = CORE_V150_MAINNET_FORK_HEIGHT,
    val blocksRemaining: Long? = null,
    val isNodeReady: Boolean = false,
    val upgradeRequired: Boolean = false,
    val statusLabel: String = "",
    val warningMessage: String = "",
    val detail: String = "",
    val supportedCoreRange: String = SUPPORTED_CORE_RANGE,
    val compatibilityStatus: String = "",
    val requiresPoolOpsUpdate: Boolean = false,
    val daemonVersionSkew: Boolean = false,
    val daemonVersionSkewCritical: Boolean = false,
    val headline: String = ""
) {
    data class ParsedCoreSemver(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val prerelease: String? = null
    ) : Comparable<ParsedCoreSemver> {
        val isPrerelease: Boolean get() = !prerelease.isNullOrBlank()
        val versionString: String get() = "$major.$minor.$patch"

        override fun compareTo(other: ParsedCoreSemver): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            return patch.compareTo(other.patch)
        }
    }

    companion object {
        const val CORE_RECOMMENDED_VERSION = "1.5.3"
        const val CORE_MAX_AUDITED_VERSION = CORE_RECOMMENDED_VERSION
        const val CORE_MAX_AUDITED_MAJOR = 1
        const val CORE_MAX_AUDITED_MINOR = 5
        const val CORE_MAX_AUDITED_PATCH = 3
        const val CORE_V150_TARGET_VERSION = CORE_RECOMMENDED_VERSION
        const val CORE_V150_MAINNET_FORK_HEIGHT = 806_500L
        const val SUPPORTED_CORE_RANGE = "v1.5.0-v1.5.3 (>=1.5.0 <=1.5.3)"
        const val COMPAT_STATUS_COMPATIBLE = "compatible"
        const val COMPAT_STATUS_UPGRADE_REQUIRED = "upgrade_required_below_min"
        const val COMPAT_STATUS_UNSUPPORTED_NEWER = "unsupported_newer_core"
        const val COMPAT_STATUS_PRERELEASE_BLOCKED = "prerelease_blocked"

        private val SEMVER_EXTRACT_REGEX = Regex(
            """(?i)(?:^|[\s/(\[:_-])v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?(?=$|[\s,)\];])"""
        )

        /**
         * Normalizes target version labels (e.g. `"v1.5.3"`, `"vv1.5.3"`, `"1.5.3"`) by stripping
         * leading `v`/`V` prefixes so UI strings never render `"vv1.5.3"`.
         */
        fun normalizeTargetVersion(raw: String?): String {
            val cleaned = raw?.trim().orEmpty().trimStart('v', 'V').trim()
            return cleaned.ifBlank { CORE_RECOMMENDED_VERSION }
        }

        /**
         * Extracts semantic version components from free-form Mintlayer Core version strings such as
         * `"mintlayer-core v1.5.1 (RBB Lab Official)"`, `"v1.5.0"`, or `"1.5.1-rc1"`.
         */
        fun parseSemver(rawVersion: String?): ParsedCoreSemver? {
            val input = rawVersion?.trim().orEmpty()
            if (input.isEmpty()) return null
            val match = SEMVER_EXTRACT_REGEX.find(input) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val pre = match.groupValues[4].trim().takeIf { it.isNotEmpty() }
            return ParsedCoreSemver(major = major, minor = minor, patch = patch, prerelease = pre)
        }

        /**
         * Classifies a Mintlayer Core version string against the ML-PoolOps audited stable-only
         * compatibility policy (`>=1.5.0 <=1.5.3`, no prereleases; blocks unaudited `v1.5.4+`
         * and `v1.6.0+` until a new ML-PoolOps release audits and approves them).
         */
        fun classifyCoreCompatibility(
            rawVersion: String?,
            minMajor: Int = 1,
            minMinor: Int = 5,
            minPatch: Int = 0,
            maxMajor: Int = CORE_MAX_AUDITED_MAJOR,
            maxMinor: Int = CORE_MAX_AUDITED_MINOR,
            maxPatch: Int = CORE_MAX_AUDITED_PATCH
        ): String {
            val parsed = parseSemver(rawVersion) ?: return ""
            if (parsed.isPrerelease) return COMPAT_STATUS_PRERELEASE_BLOCKED
            val meetsMin = when {
                parsed.major != minMajor -> parsed.major > minMajor
                parsed.minor != minMinor -> parsed.minor > minMinor
                else -> parsed.patch >= minPatch
            }
            if (!meetsMin) return COMPAT_STATUS_UPGRADE_REQUIRED
            val withinMaxAudited = when {
                parsed.major != maxMajor -> parsed.major < maxMajor
                parsed.minor != maxMinor -> parsed.minor < maxMinor
                else -> parsed.patch <= maxPatch
            }
            return if (withinMaxAudited) COMPAT_STATUS_COMPATIBLE else COMPAT_STATUS_UNSUPPORTED_NEWER
        }

        /**
         * Checks whether a Mintlayer Core `node_version` string (e.g.
         * `"mintlayer-core v1.5.1 (RBB Lab Official)"`, `"1.5.0"`, `"v1.5.3"`) satisfies the
         * ML-PoolOps audited stable Core range `>=1.5.0 <=1.5.3` (rejecting prereleases
         * such as `-rc1` and unaudited newer releases `>=1.5.4`).
         * Returns `null` when no semver can be parsed.
         */
        fun isVersionAtLeast(
            rawVersion: String?,
            minMajor: Int = 1,
            minMinor: Int = 5,
            minPatch: Int = 0,
            maxMajor: Int = CORE_MAX_AUDITED_MAJOR,
            maxMinor: Int = CORE_MAX_AUDITED_MINOR,
            maxPatch: Int = CORE_MAX_AUDITED_PATCH
        ): Boolean? {
            val status = classifyCoreCompatibility(
                rawVersion = rawVersion,
                minMajor = minMajor,
                minMinor = minMinor,
                minPatch = minPatch,
                maxMajor = maxMajor,
                maxMinor = maxMinor,
                maxPatch = maxPatch
            )
            return if (status.isEmpty()) null else status == COMPAT_STATUS_COMPATIBLE
        }
    }
}

data class PoolOpsHealthSnapshot(
    val schemaVersion: Int = 1,
    val timestampMs: Long = System.currentTimeMillis(),
    val nodeId: String = "",
    val network: String = "mainnet",
    val nodeVersion: String = "",
    val poolopsVersion: String = "",
    val sync: PoolOpsSyncTelemetry = PoolOpsSyncTelemetry(),
    val staking: PoolOpsStakingTelemetry = PoolOpsStakingTelemetry(),
    val status: PoolOpsNodeStatus = PoolOpsNodeStatus.OFFLINE,
    val latencyMs: Long = 0L,
    val errorNote: String = "",
    val telemetry: PoolOpsCompanionTelemetry? = null,
    val upgradeReadiness: PoolOpsCoreUpgradeReadiness? = null
)

data class PoolOpsPoolSnapshot(
    val poolId: String,
    val poolName: String,
    val role: String = "OPERATED", // OPERATED | WATCHED
    val operatorAddress: String = "",
    val decommissionDestination: String = "",
    val vrfPublicKey: String = "",
    val isDecommissioned: Boolean = false,
    val statusLabel: String = "",
    val totalStakedMl: Double = 0.0,
    val operatorPledgeMl: Double = 0.0,
    val delegatedBalanceMl: Double = 0.0,
    val marginPercent: Double = 0.0,
    val costPerBlockMl: Double = 0.0,
    val effectiveApyPercent: Double = 0.0,
    val saturationPercent: Double = 0.0,
    val delegatorCount: Int = 0,
    val blocksProduced24h: Int = 0,
    val blocksProduced7d: Int = 0,
    val blocksProduced30d: Int = 0,
    val blocksSignedTotal: Int = 0,
    val rewardsEarned24hMl: Double = 0.0,
    val lastParameterChangeHeight: Long = 0L,
    val healthFlags: List<String> = emptyList(),
    val unbondingStartHeight: Long? = null,
    val unbondingBlocksRemaining: Long = 0L,
    val unbondingTotalBlocks: Long = 7_200L,
    val unbondingUnlockHeight: Long? = null,
    val unbondingEtaSeconds: Long = 0L,
    val isAutoFillTarget: Boolean = false,
    val harvestedOutMl: Double = 0.0,
    val lastHarvestOutAt: String = "",
    val maturingOutMl: Double = 0.0,
    val autoFilledInMl: Double = 0.0,
    val lastAutoFillInAt: String = "",
    val netAutoFillFlowMl: Double = 0.0
) {
    val isUnbonding: Boolean
        get() = statusLabel.equals("UNBONDING_LOCK", ignoreCase = true) ||
            unbondingBlocksRemaining > 0L

    val unbondingProgressFraction: Float
        get() {
            val total = unbondingTotalBlocks.coerceAtLeast(1L)
            if (statusLabel.equals("SWEPT_COMPLETE", ignoreCase = true)) return 1f
            val rem = unbondingBlocksRemaining.coerceIn(0L, total)
            return ((total - rem).toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    fun withLiveChainHeight(chainTipHeight: Long): PoolOpsPoolSnapshot {
        if (chainTipHeight <= 0L || !isUnbonding) return this
        val total = unbondingTotalBlocks.coerceAtLeast(1L)
        val targetUnlock = unbondingUnlockHeight
            ?: unbondingStartHeight?.takeIf { it > 0L }?.let { it + total }
            ?: return this
        val liveRem = (targetUnlock - chainTipHeight).coerceAtLeast(0L)
        val liveEta = (liveRem * com.example.wallet.MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC).toLong()
        if (unbondingBlocksRemaining == liveRem && unbondingUnlockHeight == targetUnlock && unbondingEtaSeconds == liveEta) {
            return this
        }
        return copy(
            unbondingBlocksRemaining = liveRem,
            unbondingUnlockHeight = targetUnlock,
            unbondingEtaSeconds = liveEta
        )
    }
}

data class PoolOpsUnbondingDelegationSnapshot(
    val id: String,
    val kind: String = "delegation_unstake", // delegation_unstake | delegation_harvest
    val status: String = "UNBONDING_LOCK", // UNBONDING_LOCK | MATURED
    val poolId: String = "",
    val poolLabel: String = "",
    val delegationId: String = "",
    val amountMl: Double = 0.0,
    val destinationAddress: String = "",
    val txHash: String = "",
    val startHeight: Long? = null,
    val totalBlocks: Long = 7_200L,
    val blocksRemaining: Long = 0L,
    val unlockHeight: Long? = null,
    val etaSeconds: Long = 0L,
    val startedAt: String = "",
    val maturedAt: String = "",
    val pendingMempool: Boolean = false
) {
    val isMatured: Boolean
        get() = status.equals("MATURED", ignoreCase = true) || (!pendingMempool && blocksRemaining <= 0L)

    val progressFraction: Float
        get() {
            if (isMatured) return 1f
            if (pendingMempool) return 0f
            val total = totalBlocks.coerceAtLeast(1L)
            val rem = blocksRemaining.coerceIn(0L, total)
            return ((total - rem).toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    fun withLiveChainHeight(chainTipHeight: Long): PoolOpsUnbondingDelegationSnapshot {
        if (chainTipHeight <= 0L || pendingMempool || status.equals("MATURED", ignoreCase = true)) return this
        val total = totalBlocks.coerceAtLeast(1L)
        val targetUnlock = unlockHeight
            ?: startHeight?.takeIf { it > 0L }?.let { it + total }
            ?: return this
        val liveRem = (targetUnlock - chainTipHeight).coerceAtLeast(0L)
        val nextStatus = if (liveRem == 0L) "MATURED" else status
        val liveEta = if (liveRem == 0L) 0L else (liveRem * com.example.wallet.MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC).toLong()
        if (blocksRemaining == liveRem && unlockHeight == targetUnlock && status == nextStatus && etaSeconds == liveEta) {
            return this
        }
        return copy(
            blocksRemaining = liveRem,
            unlockHeight = targetUnlock,
            status = nextStatus,
            etaSeconds = liveEta
        )
    }
}

data class PoolOpsPoolsPayload(
    val pools: List<PoolOpsPoolSnapshot> = emptyList(),
    val unbondingDelegations: List<PoolOpsUnbondingDelegationSnapshot> = emptyList(),
    val observedAvgBlockTimeSec: Double = 120.0
)

data class PoolOpsSseEvent(
    val schemaVersion: Int = 1,
    val eventId: String,
    val eventType: String,
    val severity: String = "INFO", // CRITICAL | HIGH | MEDIUM | INFO
    val timestampMs: Long = System.currentTimeMillis(),
    val poolId: String = "",
    val walletAddress: String = "",
    val delegationId: String = "",
    val txHash: String = "",
    val direction: String = "",
    val amountMl: Double = 0.0,
    val previousValue: Double? = null,
    val newValue: Double? = null,
    val title: String = "",
    val message: String = ""
) {
    /**
     * Deterministic canonical deduplication key per POOLOPS_INTEROP.md Section 5 so companion
     * SSE alerts and standalone public `/api/v2/pool` watchdog alerts never duplicate.
     */
    fun canonicalDedupeKey(): String {
        val cleanPool = poolId.trim().lowercase(Locale.US)
        val cleanTx = txHash.trim().lowercase(Locale.US)
        return when (eventType.trim().lowercase(Locale.US)) {
            "pool_decommissioned" -> "pool_decomm_$cleanPool"
            "pool_margin_changed" -> {
                val safeVal = (newValue?.takeIf { it.isFinite() } ?: 0.0).coerceIn(-10_000.0, 10_000.0)
                val bps = (safeVal * 100.0).roundToInt()
                "pool_margin_${cleanPool}_$bps"
            }
            "pool_cost_changed" -> {
                val safeVal = (newValue?.takeIf { it.isFinite() } ?: 0.0).coerceIn(-100_000_000.0, 100_000_000.0)
                val tenths = (safeVal * 10.0).roundToInt()
                "pool_cost_${cleanPool}_$tenths"
            }
            "delegation_surge" -> {
                val safeAmt = amountMl.takeIf { it.isFinite() }?.coerceIn(0.0, 1_000_000_000_000.0) ?: 0.0
                val bucket = cleanTx.ifBlank { "${(safeAmt / 1_000.0).roundToInt()}k_${timestampMs / 300_000L}" }
                "pool_dlg_${cleanPool}_$bucket"
            }
            "mempool_tx_seen" -> "mempool_$cleanTx"
            else -> "poolops_${eventId.ifBlank { "${eventType}_$timestampMs" }}"
        }
    }
}

data class PoolOpsWatchlistEntry(
    val identifier: String,
    val kind: String = "WALLET_ADDRESS", // STAKING_POOL | WALLET_ADDRESS | DELEGATION
    val nickname: String = "",
    val category: String = "Staking Pool",
    val notes: String = "",
    val alertsEnabled: Boolean = true,
    val minAlertAmountMl: Double = 5_000.0
)

data class PoolOpsWatchlistBundle(
    val schemaVersion: Int = 1,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val source: String = "mintlayer-aio",
    val network: String = "mainnet",
    val entries: List<PoolOpsWatchlistEntry> = emptyList()
)

/**
 * Enforces strict Zero-Exposure HTTPS Transport policy for ML-PoolOps Companion:
 *  - Cleartext `http://` is UNCONDITIONALLY BLOCKED everywhere (public internet, RFC1918 LAN,
 *    Tailscale CGNAT, and loopback) to prevent LAN MitM and roaming RFC1918 bearer-token leakage.
 *  - `https://` is required for all companion URLs, with no credentials (`userInfo`), query,
 *    fragment, or path traversal (`..`).
 *  - Self-signed LAN / private-IP / Tailscale-IP HTTPS endpoints MUST include a 64-hex SHA-256
 *    leaf certificate fingerprint pin (`fp=sha256:<64-hex>`). CA-trusted Tailscale MagicDNS
 *    (`https://<host>.ts.net`) and public CA-signed HTTPS hostnames verify via system trust roots
 *    (and additionally enforce `fp` whenever provided).
 */
object PoolOpsTransportGuard {

    fun validateBaseUrl(rawUrl: String): PoolOpsTransportValidation {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return PoolOpsTransportValidation(false, errorMessage = "Enter a PoolOps HTTPS server URL.")
        }
        if (trimmed.any { it.isISOControl() || it.isWhitespace() }) {
            return PoolOpsTransportValidation(false, errorMessage = "URL must not contain spaces or control characters.")
        }
        val parsed = runCatching { URI(trimmed) }.getOrNull()
            ?: return PoolOpsTransportValidation(false, errorMessage = "Invalid URL syntax.")
        if (parsed.rawUserInfo != null ||
            parsed.rawAuthority?.contains('@') == true ||
            !parsed.rawQuery.isNullOrEmpty() ||
            !parsed.rawFragment.isNullOrEmpty()
        ) {
            return PoolOpsTransportValidation(
                isValid = false,
                errorMessage = "PoolOps base URL must not include credentials, query parameters, or fragments."
            )
        }
        val rawPath = parsed.rawPath.orEmpty()
        if (rawPath.contains("..")) {
            return PoolOpsTransportValidation(false, errorMessage = "PoolOps base URL must not contain path traversal segments.")
        }
        val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()
        val host = parsed.host?.lowercase(Locale.US).orEmpty()
        if (host.isEmpty()) {
            return PoolOpsTransportValidation(false, errorMessage = "URL must include a hostname or IP address.")
        }
        if (parsed.port != -1 && parsed.port !in 1..65535) {
            return PoolOpsTransportValidation(false, errorMessage = "URL port must be between 1 and 65535.")
        }
        if (scheme == "https") {
            return PoolOpsTransportValidation(
                isValid = true,
                normalizedBaseUrl = trimmed,
                isPrivateHttpOrigin = false,
                requiresPrivateHttpConfirmation = false
            )
        }
        if (scheme == "http") {
            val isPrivate = isPrivateOrTailscaleHost(host)
            return PoolOpsTransportValidation(
                isValid = false,
                normalizedBaseUrl = trimmed,
                isPrivateHttpOrigin = isPrivate,
                requiresPrivateHttpConfirmation = false,
                errorMessage = "Cleartext HTTP is blocked (including LAN/Tailscale). Use HTTPS with a SHA-256 certificate fingerprint (fp) or Tailscale HTTPS (https://*.ts.net)."
            )
        }
        return PoolOpsTransportValidation(
            isValid = false,
            errorMessage = "Unsupported URL scheme '$scheme'. Only https:// is permitted."
        )
    }

    private val TAILSCALE_MAGIC_DNS_REGEX = Regex("^[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.ts\\.net$")

    /**
     * Returns true when [baseUrl] targets a LAN/private/Tailscale/loopback IP literal, `.local`/`.lan`,
     * or custom-port Tailscale host (e.g. `https://<host>.ts.net:3001`) that serves a self-signed TLS
     * certificate and therefore MUST be pinned by SHA-256 leaf fingerprint.
     * Only CA-signed Tailscale Serve endpoints (`https://<host>.ts.net` on default port `443`) bypass
     * mandatory pinning (though an explicit `fp` is still enforced when provided).
     */
    fun requiresCertPin(baseUrl: String): Boolean {
        val parsed = runCatching { URI(baseUrl.trim()) }.getOrNull() ?: return true
        val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()
        val host = parsed.host?.trim()?.removeSurrounding("[", "]")?.lowercase(Locale.US).orEmpty()
        if (host.isEmpty()) return true
        val isTailscaleCaServe = scheme == "https" &&
            TAILSCALE_MAGIC_DNS_REGEX.matches(host) &&
            (parsed.port == -1 || parsed.port == 443)
        if (isTailscaleCaServe) return false
        if (host.endsWith(".ts.net")) return true
        if (isIpv4Literal(host) || host.contains(':')) return true
        return isPrivateOrTailscaleHost(host)
    }

    /**
     * Enforces complete HTTPS + certificate-pinning policy for pairing, storage, and requests:
     *  - Rejects all cleartext `http://` URLs unconditionally.
     *  - Normalizes and validates `fp` when present.
     *  - Fails closed when a self-signed LAN / private-IP / IP-literal endpoint omits `fp`.
     */
    fun validatePairingConfig(
        baseUrl: String,
        certFingerprintSha256: String
    ): Result<Pair<String, String>> {
        val transport = validateBaseUrl(baseUrl)
        if (!transport.isValid) {
            return Result.failure(IllegalArgumentException(transport.errorMessage))
        }
        val normalizedPin = normalizeAndValidateCertFingerprintSha256(certFingerprintSha256)
            .getOrElse { return Result.failure(it) }
        if (requiresCertPin(transport.normalizedBaseUrl) && normalizedPin.isEmpty()) {
            return Result.failure(
                IllegalArgumentException(
                    "LAN / private-IP HTTPS connections require a 64-hex SHA-256 TLS certificate fingerprint (fp). " +
                        "Scan the ML-PoolOps QR code or paste its certificate fingerprint."
                )
            )
        }
        return Result.success(transport.normalizedBaseUrl to normalizedPin)
    }

    private fun isIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.all(Char::isDigit) && p.toIntOrNull()?.let { it in 0..255 } == true }
    }

    private fun isPrivateOrReservedIpv4(a: Int, b: Int): Boolean {
        if (a == 0) return true // 0.0.0.0/8 ("this host")
        if (a == 127) return true // Loopback 127.0.0.0/8
        if (a == 10) return true // RFC1918 10.0.0.0/8
        if (a == 192 && b == 168) return true // RFC1918 192.168.0.0/16
        if (a == 172 && b in 16..31) return true // RFC1918 172.16.0.0/12
        if (a == 100 && b in 64..127) return true // Tailscale CGNAT 100.64.0.0/10
        if (a == 169 && b == 254) return true // Link-local 169.254.0.0/16
        if (a in 224..255) return true // Multicast / reserved
        return false
    }

    fun isPrivateOrTailscaleHost(host: String): Boolean {
        val clean = host.trim().removeSurrounding("[", "]").substringBefore('%').lowercase(Locale.US)
        if (clean == "localhost" ||
            clean == "::1" ||
            clean == "::" ||
            clean == "0:0:0:0:0:0:0:1" ||
            clean == "0:0:0:0:0:0:0:0" ||
            clean.endsWith(".local") ||
            clean.endsWith(".ts.net") ||
            clean.endsWith(".lan")
        ) {
            return true
        }
        if (clean.contains(':')) {
            // Handle IPv4-mapped IPv6 addresses (e.g. ::ffff:192.168.1.1 or ::ffff:c0a8:0101)
            val mappedIdx = clean.indexOf(":ffff:")
            if (mappedIdx >= 0) {
                val tail = clean.substring(mappedIdx + 6)
                val dotted = tail.split('.')
                if (dotted.size == 4 && dotted.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }) {
                    return isPrivateOrReservedIpv4(dotted[0].toInt(), dotted[1].toInt())
                }
                val hexPair = tail.split(':')
                if (hexPair.size == 2 && hexPair.all { it.length in 1..4 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }) {
                    val hi = hexPair[0].toInt(16)
                    val a = (hi ushr 8) and 0xFF
                    val b = hi and 0xFF
                    return isPrivateOrReservedIpv4(a, b)
                }
            }
            // Exact first-hextet parsing so fc1::1 (= 0fc1::1) and fd1::1 (= 0fd1::1) are NOT
            // misclassified as RFC4193 fc00::/7 ULA (first byte 0xFC or 0xFD -> 0xFC00..0xFDFF).
            val firstGroup = clean.substringBefore(':')
            if (firstGroup.length in 1..4 && firstGroup.all { c -> c in '0'..'9' || c in 'a'..'f' }) {
                val g0 = firstGroup.toInt(16)
                val firstByte = (g0 ushr 8) and 0xFF
                if (firstByte == 0xFC || firstByte == 0xFD) return true // RFC4193 IPv6 ULA fc00::/7
                if (g0 in 0xFE80..0xFEBF) return true // IPv6 link-local fe80::/10
                if (g0 in 0xFF00..0xFFFF) return true // IPv6 multicast ff00::/8
            }
            // Also detect expanded or leading-zero loopback/unspecified IPv6 literals (e.g. 0::1, ::0001)
            // without misclassifying non-loopback addresses like `1::` (`0001:0000:...`).
            val rawGroups = clean.split(':')
            val nonEmptyGroups = rawGroups.filter { it.isNotEmpty() }
            if (nonEmptyGroups.isEmpty() ||
                nonEmptyGroups.all { g -> g.length <= 4 && g.all { it == '0' } }
            ) {
                return true
            }
            if (!clean.endsWith(":") &&
                rawGroups.dropLast(1).all { g -> g.isEmpty() || (g.length <= 4 && g.all { it == '0' }) } &&
                rawGroups.last().let { last -> last.length in 1..4 && last.all { c -> c in '0'..'9' || c in 'a'..'f' } && last.toInt(16) == 1 }
            ) {
                return true
            }
            return false
        }
        val ipv4Parts = clean.split('.')
        if (ipv4Parts.size == 4 && ipv4Parts.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }) {
            return isPrivateOrReservedIpv4(ipv4Parts[0].toInt(), ipv4Parts[1].toInt())
        }
        return false
    }

    /**
     * Validates and canonicalizes an optional leaf-certificate SHA-256 fingerprint (`fp`).
     * Empty/blank returns `Result.success("")` (no pin configured). Non-blank values must contain
     * exactly 64 hexadecimal characters (after stripping optional `sha256:` prefix and `:`/`-`/spaces).
     */
    fun normalizeAndValidateCertFingerprintSha256(raw: String?): Result<String> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return Result.success("")
        val withoutPrefix = when {
            trimmed.startsWith("sha256:", ignoreCase = true) -> trimmed.substring(7)
            trimmed.startsWith("sha-256:", ignoreCase = true) -> trimmed.substring(8)
            else -> trimmed
        }
        val cleaned = withoutPrefix.filter { !it.isWhitespace() && it != ':' && it != '-' }
        if (cleaned.length != 64 || !cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return Result.failure(
                IllegalArgumentException(
                    "Invalid TLS certificate SHA-256 fingerprint: expected 64 hex characters."
                )
            )
        }
        return Result.success(cleaned.lowercase(Locale.US))
    }

    fun isSameOrigin(urlA: String, urlB: String): Boolean {
        val a = runCatching { URI(urlA.trim()) }.getOrNull() ?: return false
        val b = runCatching { URI(urlB.trim()) }.getOrNull() ?: return false
        val schemeA = a.scheme?.lowercase(Locale.US) ?: return false
        val schemeB = b.scheme?.lowercase(Locale.US) ?: return false
        val hostA = a.host?.lowercase(Locale.US) ?: return false
        val hostB = b.host?.lowercase(Locale.US) ?: return false
        val portA = if (a.port != -1) a.port else if (schemeA == "https") 443 else 80
        val portB = if (b.port != -1) b.port else if (schemeB == "https") 443 else 80
        return schemeA == schemeB && hostA == hostB && portA == portB
    }

    data class ColdDecommissionCallbackResolution(
        val targetBroadcastUrl: String,
        val usedPairedBaseUrlFallback: Boolean = false,
        val fallbackReason: String = ""
    )

    private const val COLD_DECOMM_BROADCAST_PATH = "/api/poolops/v1/cold-decommission/broadcast"

    private fun isLoopbackHost(host: String?): Boolean {
        val clean = host?.trim()?.trim('[', ']')?.lowercase(Locale.US).orEmpty()
        return clean == "127.0.0.1" || clean == "localhost" || clean == "::1"
    }

    /**
     * Enforces strict cold-decommission callback origin & endpoint pinning: an untrusted deep-link
     * or QR `callback_url` is ONLY accepted when paired AND matching the exact paired PoolOps
     * origin AND normalized path `/api/poolops/v1/cold-decommission/broadcast`.
     */
    fun validateColdDecommissionCallbackUrl(
        callbackUrl: String,
        pairedConfig: PoolOpsPairingConfig?
    ): Result<String> {
        val clean = callbackUrl.trim()
        if (clean.isEmpty()) return Result.success("")
        if (pairedConfig == null || pairedConfig.baseUrl.isBlank()) {
            return Result.failure(
                IllegalArgumentException(
                    "Untrusted callback_url rejected: pair with ML-PoolOps first so callback origin can be verified."
                )
            )
        }
        val parsed = runCatching { URI(clean) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Malformed callback_url syntax."))
        if (!parsed.scheme.equals("https", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Callback URL must use HTTPS."))
        }
        if (parsed.rawUserInfo != null ||
            parsed.rawAuthority?.contains('@') == true ||
            !parsed.rawQuery.isNullOrEmpty() ||
            !parsed.rawFragment.isNullOrEmpty()
        ) {
            return Result.failure(IllegalArgumentException("Callback URL must not include credentials, query, or fragment."))
        }
        if (!isSameOrigin(clean, pairedConfig.baseUrl)) {
            return Result.failure(
                IllegalArgumentException(
                    "Callback URL origin does not match paired ML-PoolOps server (${pairedConfig.baseUrl})."
                )
            )
        }
        val normalizedPath = parsed.normalize().path.orEmpty().trimEnd('/')
        if (normalizedPath != COLD_DECOMM_BROADCAST_PATH) {
            return Result.failure(
                IllegalArgumentException(
                    "Callback URL path '$normalizedPath' is not $COLD_DECOMM_BROADCAST_PATH."
                )
            )
        }
        return Result.success(clean.trimEnd('/'))
    }

    /**
     * Resolves a cold-decommission broadcast target safely against [pairedConfig] with controlled
     * multi-interface LAN/Tailscale fallback:
     * - Blank or loopback `callback_url` resolves to `${pairedConfig.baseUrl}/api/poolops/v1/cold-decommission/broadcast`.
     * - Exact same-origin HTTPS `callback_url` with exact path `/api/poolops/v1/cold-decommission/broadcast` is used directly.
     * - If BOTH `callback_url` and `pairedConfig.baseUrl` target private LAN / Tailscale interfaces
     *   (e.g. paired over `192.168.x.y:3001` while deep-link advertises `*.ts.net`), and `callback_url`
     *   passes strict HTTPS, no-credentials, no-query/fragment, and exact path validation, safely falls
     *   back to the already-paired & TLS-pinned `pairedConfig.baseUrl` without ever sending tokens or
     *   signed payloads to an unpinned host.
     * - External/public host mismatches, non-HTTPS URLs, invalid paths, query/fragment, credentials,
     *   or unpaired state are strictly rejected (fail-closed).
     */
    fun resolveColdDecommissionCallbackUrl(
        callbackUrl: String,
        pairedConfig: PoolOpsPairingConfig?
    ): Result<ColdDecommissionCallbackResolution> {
        if (pairedConfig == null || pairedConfig.baseUrl.isBlank()) {
            return Result.failure(
                IllegalArgumentException(
                    "Untrusted callback_url rejected: pair with ML-PoolOps first so callback origin can be verified."
                )
            )
        }
        val pairedBase = pairedConfig.baseUrl.trim().trimEnd('/')
        val pairedBroadcastUrl = "$pairedBase$COLD_DECOMM_BROADCAST_PATH"
        val clean = callbackUrl.trim()
        if (clean.isEmpty()) {
            return Result.success(ColdDecommissionCallbackResolution(targetBroadcastUrl = pairedBroadcastUrl))
        }
        val parsed = runCatching { URI(clean) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Malformed callback_url syntax."))
        if (isLoopbackHost(parsed.host)) {
            return Result.success(
                ColdDecommissionCallbackResolution(
                    targetBroadcastUrl = pairedBroadcastUrl,
                    usedPairedBaseUrlFallback = true,
                    fallbackReason = "Loopback callback_url routed via paired ML-PoolOps server."
                )
            )
        }
        val strictResult = validateColdDecommissionCallbackUrl(clean, pairedConfig)
        if (strictResult.isSuccess) {
            return Result.success(
                ColdDecommissionCallbackResolution(targetBroadcastUrl = strictResult.getOrThrow())
            )
        }
        // Check if the ONLY mismatch was private-LAN / Tailscale multi-interface drift on the same host machine
        if (!parsed.scheme.equals("https", ignoreCase = true)) {
            return Result.failure(strictResult.exceptionOrNull()!!)
        }
        if (parsed.rawUserInfo != null ||
            parsed.rawAuthority?.contains('@') == true ||
            !parsed.rawQuery.isNullOrEmpty() ||
            !parsed.rawFragment.isNullOrEmpty()
        ) {
            return Result.failure(strictResult.exceptionOrNull()!!)
        }
        val normalizedPath = parsed.normalize().path.orEmpty().trimEnd('/')
        if (normalizedPath != COLD_DECOMM_BROADCAST_PATH) {
            return Result.failure(strictResult.exceptionOrNull()!!)
        }
        val cbHost = parsed.host?.trim().orEmpty()
        val pairedHost = runCatching { URI(pairedBase).host?.trim().orEmpty() }.getOrDefault("")
        if (cbHost.isNotEmpty() &&
            pairedHost.isNotEmpty() &&
            isPrivateOrTailscaleHost(cbHost) &&
            isPrivateOrTailscaleHost(pairedHost)
        ) {
            return Result.success(
                ColdDecommissionCallbackResolution(
                    targetBroadcastUrl = pairedBroadcastUrl,
                    usedPairedBaseUrlFallback = true,
                    fallbackReason = "Multi-interface local/Tailscale callback ($cbHost) routed through paired server ($pairedHost)."
                )
            )
        }
        return Result.failure(strictResult.exceptionOrNull()!!)
    }
}

object PoolOpsPairingUriParser {
    private const val MAX_URI_LENGTH = 8_192

    fun parse(rawUri: String): Result<ParsedPoolOpsPairingUri> {
        val clean = rawUri.trim()
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Pairing URI is empty."))
        }
        if (clean.length > MAX_URI_LENGTH) {
            return Result.failure(IllegalArgumentException("Pairing URI exceeds maximum allowed length."))
        }
        val uri = runCatching { Uri.parse(clean) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Malformed pairing URI."))

        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        if (scheme !in setOf("mlsurveillance", "mintlayeraio") || host != "pair-poolops") {
            return Result.failure(
                IllegalArgumentException("Expected mlsurveillance://pair-poolops?... pairing URI.")
            )
        }

        val version = uri.getQueryParameter("v")?.toIntOrNull() ?: 0
        if (version != 1) {
            return Result.failure(IllegalArgumentException("Unsupported PoolOps pairing version: $version (expected v=1)."))
        }

        val baseUrl = uri.getQueryParameter("base_url")?.trim().orEmpty().trimEnd('/')
        val token = uri.getQueryParameter("token")?.trim().orEmpty()
        val nodeId = uri.getQueryParameter("node_id")?.trim().orEmpty()
        val fp = uri.getQueryParameter("fp")?.trim().orEmpty()
        val label = uri.getQueryParameter("label")?.trim().orEmpty().ifBlank { nodeId }

        if (baseUrl.isEmpty()) {
            return Result.failure(IllegalArgumentException("Missing required base_url parameter."))
        }
        if (token.isEmpty()) {
            return Result.failure(IllegalArgumentException("Missing required token parameter."))
        }
        if (nodeId.isEmpty()) {
            return Result.failure(IllegalArgumentException("Missing required node_id parameter."))
        }

        val (validatedBaseUrl, normalizedFp) = PoolOpsTransportGuard.validatePairingConfig(
            baseUrl = baseUrl,
            certFingerprintSha256 = fp
        ).getOrElse { err ->
            return Result.failure(err)
        }

        return Result.success(
            ParsedPoolOpsPairingUri(
                version = version,
                baseUrl = validatedBaseUrl,
                token = token,
                nodeId = nodeId,
                label = label,
                certFingerprintSha256 = normalizedFp
            )
        )
    }
}

data class ParsedColdDecommissionUri(
    val version: Int = 1,
    val poolId: String,
    val outputAddress: String,
    val unsignedHex: String,
    val callbackUrl: String = "",
    val broadcastNonce: String = ""
) {
    override fun toString(): String {
        return "ParsedColdDecommissionUri(version=$version, poolId=$poolId, outputAddress=$outputAddress, " +
            "unsignedHexLen=${unsignedHex.length}, callbackUrl=$callbackUrl, " +
            "broadcastNonce=${if (broadcastNonce.isNotBlank()) "<REDACTED>" else ""})"
    }
}

object PoolOpsColdDecommissionUriParser {
    private const val MAX_URI_LENGTH = 16_384
    private val HEX_REGEX = Regex("^[0-9a-fA-F]+$")
    private val NONCE_REGEX = Regex("^[0-9a-fA-F]{16,128}$")
    private val POOL_ID_REGEX = Regex("^mpool1[a-z0-9]{4,110}$", RegexOption.IGNORE_CASE)
    private val MTC_ADDR_REGEX = Regex("^mtc1[a-z0-9]{6,110}$", RegexOption.IGNORE_CASE)

    fun parse(rawUri: String): Result<ParsedColdDecommissionUri> {
        val clean = rawUri.trim()
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Cold decommission URI is empty."))
        }
        if (clean.length > MAX_URI_LENGTH) {
            return Result.failure(IllegalArgumentException("Cold decommission URI exceeds maximum allowed length."))
        }
        val uri = runCatching { Uri.parse(clean) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Malformed cold decommission URI."))

        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        val host = uri.host?.lowercase(Locale.US).orEmpty()
        if (scheme !in setOf("mintlayeraio", "mlsurveillance") || host != "sign-cold-decommission") {
            return Result.failure(
                IllegalArgumentException("Expected mintlayeraio://sign-cold-decommission?... URI.")
            )
        }

        val version = uri.getQueryParameter("v")?.toIntOrNull() ?: 1
        if (version != 1) {
            return Result.failure(
                IllegalArgumentException("Unsupported cold decommission URI version: $version (expected v=1).")
            )
        }

        val poolId = uri.getQueryParameter("pool_id")?.trim().orEmpty()
        val outputAddress = uri.getQueryParameter("output_address")?.trim().orEmpty()
        val unsignedHex = uri.getQueryParameter("unsigned_hex")?.trim().orEmpty().removePrefix("0x").removePrefix("0X")
        val callbackUrl = uri.getQueryParameter("callback_url")?.trim().orEmpty()
        val broadcastNonce = uri.getQueryParameter("nonce")?.trim().orEmpty()
            .ifBlank { uri.getQueryParameter("broadcast_nonce")?.trim().orEmpty() }

        if (poolId.isEmpty() || !POOL_ID_REGEX.matches(poolId)) {
            return Result.failure(IllegalArgumentException("Invalid or missing Mainnet mpool1... pool_id parameter."))
        }
        if (outputAddress.isNotEmpty() && !MTC_ADDR_REGEX.matches(outputAddress)) {
            return Result.failure(IllegalArgumentException("Invalid Mainnet mtc1... output_address parameter."))
        }
        if (callbackUrl.isNotEmpty()) {
            val cbUri = runCatching { URI(callbackUrl) }.getOrNull()
            if (cbUri == null ||
                !cbUri.scheme.equals("https", ignoreCase = true) ||
                cbUri.rawUserInfo != null ||
                cbUri.rawAuthority?.contains('@') == true ||
                !cbUri.rawQuery.isNullOrEmpty() ||
                !cbUri.rawFragment.isNullOrEmpty() ||
                callbackUrl.any { it.isISOControl() || it.isWhitespace() }
            ) {
                return Result.failure(IllegalArgumentException("Invalid callback_url parameter: HTTPS without query/fragment/credentials required."))
            }
        }
        if (broadcastNonce.isNotEmpty() && !NONCE_REGEX.matches(broadcastNonce)) {
            return Result.failure(IllegalArgumentException("Invalid broadcast nonce format."))
        }
        if (unsignedHex.length < 20 || unsignedHex.length % 2 != 0 || !HEX_REGEX.matches(unsignedHex)) {
            return Result.failure(IllegalArgumentException("unsigned_hex must be a valid even-length hex transaction string."))
        }

        return Result.success(
            ParsedColdDecommissionUri(
                version = version,
                poolId = poolId,
                outputAddress = outputAddress,
                unsignedHex = unsignedHex,
                callbackUrl = callbackUrl,
                broadcastNonce = broadcastNonce
            )
        )
    }
}
