package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppPrivacyAndLockStore
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsCoreUpgradeReadiness
import com.example.poolops.PoolOpsHealthSnapshot
import com.example.poolops.PoolOpsNodeStatus
import com.example.poolops.PoolOpsPoolSnapshot
import com.example.poolops.PoolOpsUnbondingDelegationSnapshot
import com.example.poolops.PoolOpsVaultStore
import com.example.ui.components.formatUnbondingEtaDuration
import com.example.util.SharedNetworkPool
import com.example.util.readBoundedUtf8
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.WalletVaultManager
import com.example.wallet.resolveProtocolCountdownBlockTimeSec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.roundToInt

data class MintlayerWidgetSnapshot(
    val mlPriceUsd: Double = 0.0,
    val mlChange24hPct: Double = 0.0,
    val btcPriceUsd: Double = 0.0,
    val poolOpsLabel: String = "",
    val poolOpsStatus: String = "",
    val updatedAtMs: Long = 0L,
    // Basic 1: Node & Sync Health
    val nodeDaemonReachable: Boolean = false,
    val walletDaemonReachable: Boolean = false,
    val syncProgressPct: Double = 0.0,
    val isInitialBlockDownload: Boolean = false,
    val peerCount: Int = 0,
    val uptimeSeconds: Long = 0L,
    val walletLocked: Boolean = false,
    // Basic 2: Wallet & Staking Overview
    val walletLiquidMl: Double = 0.0,
    val walletStakedMl: Double = 0.0,
    val walletUnbondingMl: Double = 0.0,
    val walletUnbondingNextEtaLabel: String = "",
    val walletUnbondingNextBlocksRemaining: Long = -1L,
    val walletUnbondingActiveCount: Int = 0,
    val walletPendingRewardsMl: Double = 0.0,
    val stakingActive: Boolean = false,
    val activePoolsOperated: Int = 0,
    // Basic 3: Network Pulse
    val chainHeight: Long = 0L,
    val targetBlockTimeSec: Int = 120,
    val observedAvgBlockTimeSec: Double = 0.0,
    val lastBlockTimestampMs: Long = 0L,
    // PoolOps 1: Fleet Yield & Block Production
    val fleetTotalPledgeMl: Double = 0.0,
    val fleetTotalDelegatedMl: Double = 0.0,
    val fleetTotalStakeMl: Double = 0.0,
    val blocks24h: Int = 0,
    val blocks7d: Int = 0,
    val blocks30d: Int = 0,
    val expectedBlocks7d: Double = 0.0,
    val lastBlockProducedHeight: Long = 0L,
    val lastBlockProducedAtMs: Long = 0L,
    val estDailyYieldMl: Double = 0.0,
    val estMonthlyYieldMl: Double = 0.0,
    val poolOpsUnbondingNextEtaLabel: String = "",
    val poolOpsUnbondingNextBlocksRemaining: Long = -1L,
    val poolOpsUnbondingActiveCount: Int = 0,
    val poolOpsUnbondingNextLabel: String = "",
    // PoolOps 2: Autopilot & Harvest Queue
    val harvestEligibleCount: Int = 0,
    val harvestNextBatchCount: Int = 0,
    val harvestMaxPerTick: Int = 5,
    val harvestRemainingAfterNextBatch: Int = 0,
    val harvestCooldownCount: Int = 0,
    val lastHarvestAtMs: Long = 0L,
    val nextAutopilotSyncAtMs: Long = 0L,
    val totalAutoHarvestedMl: Double = 0.0,
    // PoolOps 2b: Auto-Fill & Reward Redistribution Flow
    val rewardStrategyMode: String = "",
    val autoFillPhase: String = "",
    val autoFillPoolSelection: String = "",
    val autoFillTargetSaturationPct: Double = 100.0,
    val autoFillActivePoolLabel: String = "",
    val autoFillActivePoolSaturationPct: Double = 0.0,
    val autoFillRemainingToTargetMl: Double = 0.0,
    val autoFillTotalStakedMl: Double = 0.0,
    val autoFillLastStakedAtMs: Long = 0L,
    val autoFillHarvestedOutMl: Double = 0.0,
    val autoFillLastHarvestOutAtMs: Long = 0L,
    val autoFillMaturingHarvestMl: Double = 0.0,
    val autoFillNextMaturingBlocks: Long = -1L,
    val autoFillStagingSpendableMl: Double = 0.0,
    val autoFillNextPoolNumber: Int = 1,
    val autoFillNextPoolProgressPct: Double = 0.0,
    // PoolOps 3: RPC & Indexer Telemetry
    val walletRpcLastLatencyMs: Long = -1L,
    val walletRpcAvgLatencyMs: Long = -1L,
    val walletRpcErrorCount: Int = 0,
    val indexerFreshPools: Int = 0,
    val indexerStalePools: Int = 0,
    val indexerTotalPools: Int = 0,
    val indexer429Count: Int = 0,
    val indexerErrorCount: Int = 0,
    // PoolOps 4: PC Safety & Scaling Headroom
    val pcSafetyTier: String = "",
    val pcSafetyActivePools: Int = 0,
    val pcSafetyMaxSafePools: Int = 0,
    val pcSafetyRamUsedPct: Double = 0.0,
    val pcSafetyRamGatePct: Double = 90.0,
    val pcSafetyRamBlocked: Boolean = false,
    val pcSafetySsdFreeGb: Double = 0.0,
    val pcSafetyDiskBrakeActive: Boolean = false,
    val pcSafetyDiskThresholdGb: Double = 5.0,
    // PoolOps 5: Fleet Alerts & Anomalies
    val anomalyCount: Int = 0,
    val anomalyCriticalCount: Int = 0,
    val topAnomalyTitle: String = "",
    val topAnomalyDetail: String = "",
    // Core 1.5 Compatibility Status
    val coreCompatStatus: String = "",
    val coreCompatHeadline: String = "",
    val coreCompatAlertCritical: Boolean = false,
    val coreConsensusForkHeight: Long = 0L,
    val coreForkBlocksRemaining: Long = -1L,
    val coreInstalledVersion: String = ""
)

object MintlayerAioWidgetStore {
    private const val PREFS_NAME = "mintlayer_aio_widget_v1"
    private const val KEY_ML_PRICE = "ml_price_usd"
    private const val KEY_ML_CHANGE = "ml_change_24h"
    private const val KEY_BTC_PRICE = "btc_price_usd"
    private const val KEY_POOLOPS_LABEL = "poolops_label"
    private const val KEY_POOLOPS_STATUS = "poolops_status"
    private const val KEY_UPDATED_AT = "updated_at_ms"
    private const val KEY_EXT_JSON = "extended_telemetry_v2_json"

    private fun Double.safeFinite(default: Double = 0.0): Double =
        if (isFinite()) this else default

    @Synchronized
    fun update(
        context: Context,
        transform: (MintlayerWidgetSnapshot) -> MintlayerWidgetSnapshot
    ): MintlayerWidgetSnapshot {
        val updated = transform(load(context))
        save(context, updated)
        return updated
    }

    @Synchronized
    fun load(context: Context): MintlayerWidgetSnapshot {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ext = runCatching {
            sp.getString(KEY_EXT_JSON, null)?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
        }.getOrNull()

        return MintlayerWidgetSnapshot(
            mlPriceUsd = Double.fromBits(sp.getLong(KEY_ML_PRICE, 0.0.toRawBits())).safeFinite(),
            mlChange24hPct = Double.fromBits(sp.getLong(KEY_ML_CHANGE, 0.0.toRawBits())).safeFinite(),
            btcPriceUsd = Double.fromBits(sp.getLong(KEY_BTC_PRICE, 0.0.toRawBits())).safeFinite(),
            poolOpsLabel = sp.getString(KEY_POOLOPS_LABEL, "").orEmpty(),
            poolOpsStatus = sp.getString(KEY_POOLOPS_STATUS, "").orEmpty(),
            updatedAtMs = sp.getLong(KEY_UPDATED_AT, 0L),
            nodeDaemonReachable = ext?.optBoolean("node_up", false) ?: false,
            walletDaemonReachable = ext?.optBoolean("wallet_up", false) ?: false,
            syncProgressPct = ext?.optDouble("sync_pct", 0.0)?.safeFinite() ?: 0.0,
            isInitialBlockDownload = ext?.optBoolean("ibd", false) ?: false,
            peerCount = ext?.optInt("peers", 0) ?: 0,
            uptimeSeconds = ext?.optLong("uptime_s", 0L) ?: 0L,
            walletLocked = ext?.optBoolean("w_locked", false) ?: false,
            walletLiquidMl = ext?.optDouble("w_liq", 0.0)?.safeFinite() ?: 0.0,
            walletStakedMl = ext?.optDouble("w_stk", 0.0)?.safeFinite() ?: 0.0,
            walletUnbondingMl = ext?.optDouble("w_unb", 0.0)?.safeFinite() ?: 0.0,
            walletUnbondingNextEtaLabel = ext?.optString("w_unb_eta", "").orEmpty(),
            walletUnbondingNextBlocksRemaining = ext?.optLong("w_unb_blks", -1L) ?: -1L,
            walletUnbondingActiveCount = ext?.optInt("w_unb_cnt", 0) ?: 0,
            walletPendingRewardsMl = ext?.optDouble("w_rew", 0.0)?.safeFinite() ?: 0.0,
            stakingActive = ext?.optBoolean("stk_act", false) ?: false,
            activePoolsOperated = ext?.optInt("act_pools", 0) ?: 0,
            chainHeight = ext?.optLong("height", 0L) ?: 0L,
            targetBlockTimeSec = ext?.optInt("blk_tgt", 120) ?: 120,
            observedAvgBlockTimeSec = ext?.optDouble("blk_avg", 0.0)?.safeFinite() ?: 0.0,
            lastBlockTimestampMs = ext?.optLong("blk_ts", 0L) ?: 0L,
            fleetTotalPledgeMl = ext?.optDouble("fl_pl", 0.0)?.safeFinite() ?: 0.0,
            fleetTotalDelegatedMl = ext?.optDouble("fl_dlg", 0.0)?.safeFinite() ?: 0.0,
            fleetTotalStakeMl = ext?.optDouble("fl_tot", 0.0)?.safeFinite() ?: 0.0,
            blocks24h = ext?.optInt("b24", 0) ?: 0,
            blocks7d = ext?.optInt("b7", 0) ?: 0,
            blocks30d = ext?.optInt("b30", 0) ?: 0,
            expectedBlocks7d = ext?.optDouble("b7_exp", 0.0)?.safeFinite() ?: 0.0,
            lastBlockProducedHeight = ext?.optLong("lb_h", 0L) ?: 0L,
            lastBlockProducedAtMs = ext?.optLong("lb_ts", 0L) ?: 0L,
            estDailyYieldMl = ext?.optDouble("y_day", 0.0)?.safeFinite() ?: 0.0,
            estMonthlyYieldMl = ext?.optDouble("y_mo", 0.0)?.safeFinite() ?: 0.0,
            poolOpsUnbondingNextEtaLabel = ext?.optString("po_unb_eta", "").orEmpty(),
            poolOpsUnbondingNextBlocksRemaining = ext?.optLong("po_unb_blks", -1L) ?: -1L,
            poolOpsUnbondingActiveCount = ext?.optInt("po_unb_cnt", 0) ?: 0,
            poolOpsUnbondingNextLabel = ext?.optString("po_unb_lbl", "").orEmpty(),
            harvestEligibleCount = ext?.optInt("h_elig", 0) ?: 0,
            harvestNextBatchCount = ext?.optInt("h_next", 0) ?: 0,
            harvestMaxPerTick = ext?.optInt("h_max", 5) ?: 5,
            harvestRemainingAfterNextBatch = ext?.optInt("h_rem", 0) ?: 0,
            harvestCooldownCount = ext?.optInt("h_cd", 0) ?: 0,
            lastHarvestAtMs = ext?.optLong("h_ts", 0L) ?: 0L,
            nextAutopilotSyncAtMs = ext?.optLong("h_sync_at", 0L) ?: 0L,
            totalAutoHarvestedMl = ext?.optDouble("h_tot", 0.0)?.safeFinite() ?: 0.0,
            rewardStrategyMode = ext?.optString("rs_mode", "").orEmpty(),
            autoFillPhase = ext?.optString("af_phase", "").orEmpty(),
            autoFillPoolSelection = ext?.optString("af_sel", "").orEmpty(),
            autoFillTargetSaturationPct = ext?.optDouble("af_tgt_pct", 100.0)?.safeFinite(100.0) ?: 100.0,
            autoFillActivePoolLabel = ext?.optString("af_pool", "").orEmpty(),
            autoFillActivePoolSaturationPct = ext?.optDouble("af_sat", 0.0)?.safeFinite() ?: 0.0,
            autoFillRemainingToTargetMl = ext?.optDouble("af_rem", 0.0)?.safeFinite() ?: 0.0,
            autoFillTotalStakedMl = ext?.optDouble("af_in", 0.0)?.safeFinite() ?: 0.0,
            autoFillLastStakedAtMs = ext?.optLong("af_in_ts", 0L) ?: 0L,
            autoFillHarvestedOutMl = ext?.optDouble("af_out", 0.0)?.safeFinite() ?: 0.0,
            autoFillLastHarvestOutAtMs = ext?.optLong("af_out_ts", 0L) ?: 0L,
            autoFillMaturingHarvestMl = ext?.optDouble("af_lock", 0.0)?.safeFinite() ?: 0.0,
            autoFillNextMaturingBlocks = ext?.optLong("af_lock_blk", -1L) ?: -1L,
            autoFillStagingSpendableMl = ext?.optDouble("af_stg", 0.0)?.safeFinite() ?: 0.0,
            autoFillNextPoolNumber = ext?.optInt("af_next_p", 1) ?: 1,
            autoFillNextPoolProgressPct = ext?.optDouble("af_next_pct", 0.0)?.safeFinite() ?: 0.0,
            walletRpcLastLatencyMs = ext?.optLong("rpc_last", -1L) ?: -1L,
            walletRpcAvgLatencyMs = ext?.optLong("rpc_avg", -1L) ?: -1L,
            walletRpcErrorCount = ext?.optInt("rpc_err", 0) ?: 0,
            indexerFreshPools = ext?.optInt("idx_fr", 0) ?: 0,
            indexerStalePools = ext?.optInt("idx_st", 0) ?: 0,
            indexerTotalPools = ext?.optInt("idx_tot", 0) ?: 0,
            indexer429Count = ext?.optInt("idx_429", 0) ?: 0,
            indexerErrorCount = ext?.optInt("idx_err", 0) ?: 0,
            pcSafetyTier = ext?.optString("sf_tier", "").orEmpty(),
            pcSafetyActivePools = ext?.optInt("sf_act", 0) ?: 0,
            pcSafetyMaxSafePools = ext?.optInt("sf_cap", 0) ?: 0,
            pcSafetyRamUsedPct = ext?.optDouble("sf_ram", 0.0)?.safeFinite() ?: 0.0,
            pcSafetyRamGatePct = ext?.optDouble("sf_gate", 90.0)?.safeFinite(90.0) ?: 90.0,
            pcSafetyRamBlocked = ext?.optBoolean("sf_rblk", false) ?: false,
            pcSafetySsdFreeGb = ext?.optDouble("sf_ssd", 0.0)?.safeFinite() ?: 0.0,
            pcSafetyDiskBrakeActive = ext?.optBoolean("sf_dblk", false) ?: false,
            pcSafetyDiskThresholdGb = ext?.optDouble("sf_dthr", 5.0)?.safeFinite(5.0) ?: 5.0,
            anomalyCount = ext?.optInt("an_cnt", 0) ?: 0,
            anomalyCriticalCount = ext?.optInt("an_crit", 0) ?: 0,
            topAnomalyTitle = ext?.optString("an_title", "").orEmpty(),
            topAnomalyDetail = ext?.optString("an_det", "").orEmpty(),
            coreCompatStatus = ext?.optString("core_compat_st", "").orEmpty(),
            coreCompatHeadline = ext?.optString("core_compat_hl", "").orEmpty(),
            coreCompatAlertCritical = ext?.optBoolean("core_compat_crit", false) ?: false,
            coreConsensusForkHeight = ext?.optLong("core_fork_h", 0L) ?: 0L,
            coreForkBlocksRemaining = ext?.optLong("core_fork_rem", -1L) ?: -1L,
            coreInstalledVersion = ext?.optString("core_ver", "").orEmpty()
        )
    }

    @Synchronized
    fun save(context: Context, snapshot: MintlayerWidgetSnapshot) {
        val ext = JSONObject().apply {
            put("node_up", snapshot.nodeDaemonReachable)
            put("wallet_up", snapshot.walletDaemonReachable)
            put("sync_pct", snapshot.syncProgressPct.safeFinite())
            put("ibd", snapshot.isInitialBlockDownload)
            put("peers", snapshot.peerCount)
            put("uptime_s", snapshot.uptimeSeconds)
            put("w_locked", snapshot.walletLocked)
            put("w_liq", snapshot.walletLiquidMl.safeFinite())
            put("w_stk", snapshot.walletStakedMl.safeFinite())
            put("w_unb", snapshot.walletUnbondingMl.safeFinite())
            put("w_unb_eta", snapshot.walletUnbondingNextEtaLabel)
            put("w_unb_blks", snapshot.walletUnbondingNextBlocksRemaining)
            put("w_unb_cnt", snapshot.walletUnbondingActiveCount)
            put("w_rew", snapshot.walletPendingRewardsMl.safeFinite())
            put("stk_act", snapshot.stakingActive)
            put("act_pools", snapshot.activePoolsOperated)
            put("height", snapshot.chainHeight)
            put("blk_tgt", snapshot.targetBlockTimeSec)
            put("blk_avg", snapshot.observedAvgBlockTimeSec.safeFinite())
            put("blk_ts", snapshot.lastBlockTimestampMs)
            put("fl_pl", snapshot.fleetTotalPledgeMl.safeFinite())
            put("fl_dlg", snapshot.fleetTotalDelegatedMl.safeFinite())
            put("fl_tot", snapshot.fleetTotalStakeMl.safeFinite())
            put("b24", snapshot.blocks24h)
            put("b7", snapshot.blocks7d)
            put("b30", snapshot.blocks30d)
            put("b7_exp", snapshot.expectedBlocks7d.safeFinite())
            put("lb_h", snapshot.lastBlockProducedHeight)
            put("lb_ts", snapshot.lastBlockProducedAtMs)
            put("y_day", snapshot.estDailyYieldMl.safeFinite())
            put("y_mo", snapshot.estMonthlyYieldMl.safeFinite())
            put("po_unb_eta", snapshot.poolOpsUnbondingNextEtaLabel)
            put("po_unb_blks", snapshot.poolOpsUnbondingNextBlocksRemaining)
            put("po_unb_cnt", snapshot.poolOpsUnbondingActiveCount)
            put("po_unb_lbl", snapshot.poolOpsUnbondingNextLabel)
            put("h_elig", snapshot.harvestEligibleCount)
            put("h_next", snapshot.harvestNextBatchCount)
            put("h_max", snapshot.harvestMaxPerTick)
            put("h_rem", snapshot.harvestRemainingAfterNextBatch)
            put("h_cd", snapshot.harvestCooldownCount)
            put("h_ts", snapshot.lastHarvestAtMs)
            put("h_sync_at", snapshot.nextAutopilotSyncAtMs)
            put("h_tot", snapshot.totalAutoHarvestedMl.safeFinite())
            put("rs_mode", snapshot.rewardStrategyMode)
            put("af_phase", snapshot.autoFillPhase)
            put("af_sel", snapshot.autoFillPoolSelection)
            put("af_tgt_pct", snapshot.autoFillTargetSaturationPct.safeFinite(100.0))
            put("af_pool", snapshot.autoFillActivePoolLabel)
            put("af_sat", snapshot.autoFillActivePoolSaturationPct.safeFinite())
            put("af_rem", snapshot.autoFillRemainingToTargetMl.safeFinite())
            put("af_in", snapshot.autoFillTotalStakedMl.safeFinite())
            put("af_in_ts", snapshot.autoFillLastStakedAtMs)
            put("af_out", snapshot.autoFillHarvestedOutMl.safeFinite())
            put("af_out_ts", snapshot.autoFillLastHarvestOutAtMs)
            put("af_lock", snapshot.autoFillMaturingHarvestMl.safeFinite())
            put("af_lock_blk", snapshot.autoFillNextMaturingBlocks)
            put("af_stg", snapshot.autoFillStagingSpendableMl.safeFinite())
            put("af_next_p", snapshot.autoFillNextPoolNumber)
            put("af_next_pct", snapshot.autoFillNextPoolProgressPct.safeFinite())
            put("rpc_last", snapshot.walletRpcLastLatencyMs)
            put("rpc_avg", snapshot.walletRpcAvgLatencyMs)
            put("rpc_err", snapshot.walletRpcErrorCount)
            put("idx_fr", snapshot.indexerFreshPools)
            put("idx_st", snapshot.indexerStalePools)
            put("idx_tot", snapshot.indexerTotalPools)
            put("idx_429", snapshot.indexer429Count)
            put("idx_err", snapshot.indexerErrorCount)
            put("sf_tier", snapshot.pcSafetyTier)
            put("sf_act", snapshot.pcSafetyActivePools)
            put("sf_cap", snapshot.pcSafetyMaxSafePools)
            put("sf_ram", snapshot.pcSafetyRamUsedPct.safeFinite())
            put("sf_gate", snapshot.pcSafetyRamGatePct.safeFinite(90.0))
            put("sf_rblk", snapshot.pcSafetyRamBlocked)
            put("sf_ssd", snapshot.pcSafetySsdFreeGb.safeFinite())
            put("sf_dblk", snapshot.pcSafetyDiskBrakeActive)
            put("sf_dthr", snapshot.pcSafetyDiskThresholdGb.safeFinite(5.0))
            put("an_cnt", snapshot.anomalyCount)
            put("an_crit", snapshot.anomalyCriticalCount)
            put("an_title", snapshot.topAnomalyTitle)
            put("an_det", snapshot.topAnomalyDetail)
            put("core_compat_st", snapshot.coreCompatStatus)
            put("core_compat_hl", snapshot.coreCompatHeadline)
            put("core_compat_crit", snapshot.coreCompatAlertCritical)
            put("core_fork_h", snapshot.coreConsensusForkHeight)
            put("core_fork_rem", snapshot.coreForkBlocksRemaining)
            put("core_ver", snapshot.coreInstalledVersion)
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_ML_PRICE, snapshot.mlPriceUsd.safeFinite().toRawBits())
            .putLong(KEY_ML_CHANGE, snapshot.mlChange24hPct.safeFinite().toRawBits())
            .putLong(KEY_BTC_PRICE, snapshot.btcPriceUsd.safeFinite().toRawBits())
            .putString(KEY_POOLOPS_LABEL, snapshot.poolOpsLabel)
            .putString(KEY_POOLOPS_STATUS, snapshot.poolOpsStatus)
            .putLong(KEY_UPDATED_AT, snapshot.updatedAtMs)
            .putString(KEY_EXT_JSON, ext.toString())
            .apply()
    }
}

/**
 * Modular Android Home-Screen Widget (Basic Pulse & Staking default preset; reconfigurable to
 * Basic, PoolOps, or Custom section layout with zero extra polling loops).
 */
class MintlayerAioWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val snap = MintlayerAioWidgetStore.load(context)
        appWidgetIds.forEach { id ->
            renderWidget(context, appWidgetManager, id, snap)
        }
        triggerAsyncLiveFetch(context, goAsyncSafe = { runCatching { goAsync() }.getOrNull() })
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val snap = MintlayerAioWidgetStore.load(context)
        renderModularWidget(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            snap = snap,
            isPoolOpsLayout = false,
            optionsOverride = newOptions
        )
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { id -> MintlayerWidgetConfigStore.delete(context, id) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        // P2-10: Exported AppWidgetProvider strictly ignores custom refresh broadcasts from external apps;
        // manual widget taps route exclusively through the internal exported="false" MintlayerWidgetRefreshReceiver.
        if (intent.action == ACTION_REFRESH_WIDGET) return
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.example.widget.ACTION_REFRESH_MINTLAYER_AIO"
        const val EXTRA_WIDGET_TARGET_NAV_INDEX = "widget_target_nav_index"
        const val EXTRA_WIDGET_TARGET_STAKE_SUBTAB = "widget_target_stake_subtab"
        private const val ATOMS_PER_ML = 100_000_000_000.0
        internal const val REFRESH_BROADCAST_COOLDOWN_MS = 20_000L
        private const val MAX_WIDGET_HTTP_BODY_BYTES = 256 * 1024
        private val lastManualRefreshMs = AtomicLong(0L)
        private val fetchInFlight = AtomicBoolean(false)
        private val BLOCK_ID_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

        /**
         * Canonical widget privacy gate (P1-12): sensitive financial figures and operational counts
         * are redacted whenever EITHER Hide Balances (Privacy Mode) OR Biometric/PIN App Lock is ON.
         */
        internal fun isSensitiveWidgetDataMasked(context: Context): Boolean {
            return AppPrivacyAndLockStore.isHideBalancesEnabled(context) ||
                AppPrivacyAndLockStore.isAppLockEnabled(context)
        }

        internal fun shouldAcceptRefreshBroadcast(nowMs: Long = System.currentTimeMillis()): Boolean {
            val prev = lastManualRefreshMs.get()
            if (prev > 0L && nowMs - prev < REFRESH_BROADCAST_COOLDOWN_MS) return false
            return lastManualRefreshMs.compareAndSet(prev, nowMs)
        }

        internal fun resetRefreshThrottleForTests() {
            lastManualRefreshMs.set(0L)
        }

        internal data class WidgetUnbondingSummary(
            val etaLabel: String = "",
            val blocksRemaining: Long = -1L,
            val activeCount: Int = 0
        )

        internal data class WidgetPoolOpsUnbondingSummary(
            val etaLabel: String = "",
            val blocksRemaining: Long = -1L,
            val activeCount: Int = 0,
            val nextLabel: String = ""
        )

        internal fun summarizePoolOpsUnbondingForWidget(
            pools: List<PoolOpsPoolSnapshot>,
            delegations: List<PoolOpsUnbondingDelegationSnapshot>,
            currentChainHeight: Long = 0L,
            targetBlockTimeSec: Int = 120
        ): WidgetPoolOpsUnbondingSummary {
            val safeBlockSec = resolveProtocolCountdownBlockTimeSec(targetBlockTimeSec)
            data class Candidate(
                val label: String,
                val remBlocks: Long,
                val totalBlocks: Long,
                val pendingMempool: Boolean,
                val isMatured: Boolean
            )
            val candidates = buildList {
                pools.filter { it.isUnbonding }.forEach { raw ->
                    val eff = if (currentChainHeight > 0L) raw.withLiveChainHeight(currentChainHeight) else raw
                    val rem = eff.unbondingBlocksRemaining.coerceAtLeast(0L)
                    add(
                        Candidate(
                            label = eff.poolName.ifBlank { eff.poolId.take(14) },
                            remBlocks = rem,
                            totalBlocks = eff.unbondingTotalBlocks.coerceAtLeast(1L),
                            pendingMempool = false,
                            isMatured = rem == 0L
                        )
                    )
                }
                delegations.forEach { raw ->
                    val eff = if (currentChainHeight > 0L) raw.withLiveChainHeight(currentChainHeight) else raw
                    val rem = eff.blocksRemaining.coerceAtLeast(0L)
                    add(
                        Candidate(
                            label = eff.poolLabel.ifBlank { eff.poolId.take(14) },
                            remBlocks = rem,
                            totalBlocks = eff.totalBlocks.coerceAtLeast(1L),
                            pendingMempool = eff.pendingMempool,
                            isMatured = eff.isMatured
                        )
                    )
                }
            }
            if (candidates.isEmpty()) return WidgetPoolOpsUnbondingSummary()
            val active = candidates
                .filter { !it.isMatured }
                .sortedWith(
                    compareBy<Candidate> { it.pendingMempool }
                        .thenBy { if (it.pendingMempool) it.totalBlocks else it.remBlocks }
                )
            val next = active.firstOrNull()
            if (next != null) {
                val effBlocks = if (next.pendingMempool && next.remBlocks <= 0L) next.totalBlocks else next.remBlocks
                val etaSec = (effBlocks * safeBlockSec).toLong().coerceAtLeast(1L)
                val etaShort = formatUnbondingEtaDuration(etaSec)
                val etaLabel = if (next.pendingMempool) "Mempool ($etaShort)" else "$etaShort left"
                return WidgetPoolOpsUnbondingSummary(
                    etaLabel = etaLabel,
                    blocksRemaining = if (next.pendingMempool) -1L else next.remBlocks,
                    activeCount = active.size,
                    nextLabel = next.label
                )
            }
            return WidgetPoolOpsUnbondingSummary(
                etaLabel = "Matured",
                blocksRemaining = 0L,
                activeCount = 0,
                nextLabel = candidates.first().label
            )
        }

        internal fun resolveWidgetUnbondingBlockTimeSec(snapshot: MintlayerWidgetSnapshot): Double =
            resolveProtocolCountdownBlockTimeSec(snapshot.targetBlockTimeSec)

        internal fun summarizeUnbondingForWidget(
            locks: List<com.example.wallet.WalletUnbondingLockPosition>,
            currentChainHeight: Long = 0L,
            observedBlockTimeSec: Double = 120.0,
            nowMs: Long = System.currentTimeMillis()
        ): WidgetUnbondingSummary {
            val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
                observedBlockTimeSec
            } else {
                120.0
            }
            val eligible = locks
                .filter { it.lockType != com.example.data.remote.MintlayerLockType.POOL_STAKER_LOCK }
                .map { lk ->
                    if (currentChainHeight > 0L) lk.withLiveChainHeight(currentChainHeight) else lk
                }
            if (eligible.isEmpty()) return WidgetUnbondingSummary()
            val active = eligible
                .filter { !it.isMatured(nowMs) }
                .sortedWith(
                    compareBy<com.example.wallet.WalletUnbondingLockPosition> { it.isPendingMempool }
                        .thenBy {
                            it.remainingSecondsEstimate(nowMs = nowMs, blockTimeSec = safeBlockSec)
                                ?: Long.MAX_VALUE
                        }
                        .thenByDescending { it.amountAtoms }
                )
            val next = active.firstOrNull()
            if (next != null) {
                val remSec = next.remainingSecondsEstimate(nowMs = nowMs, blockTimeSec = safeBlockSec)
                val etaShort = next.formattedEtaShort(nowMs = nowMs, blockTimeSec = safeBlockSec)
                val etaLabel = when {
                    next.isPendingMempool -> "Mempool ($etaShort)"
                    remSec != null && remSec > 0L -> "$etaShort left"
                    else -> etaShort
                }
                return WidgetUnbondingSummary(
                    etaLabel = etaLabel,
                    blocksRemaining = next.remainingBlocksEstimate ?: -1L,
                    activeCount = active.size
                )
            }
            return WidgetUnbondingSummary(
                etaLabel = "Matured",
                blocksRemaining = 0L,
                activeCount = 0
            )
        }

        private suspend fun executeCancellableJsonBody(
            client: OkHttpClient,
            req: Request
        ): String? = suspendCancellableCoroutine { cont ->
            val call = client.newCall(req)
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val body = if (resp.isSuccessful) {
                            runCatching { resp.body.readBoundedUtf8(MAX_WIDGET_HTTP_BODY_BYTES) }.getOrNull()
                        } else null
                        if (cont.isActive) cont.resume(body)
                    }
                }
            })
        }

        internal fun triggerAsyncLiveFetch(
            context: Context,
            goAsyncSafe: () -> PendingResult?
        ) {
            if (!fetchInFlight.compareAndSet(false, true)) return
            val pendingResult = goAsyncSafe()
            val appCtx = context.applicationContext
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                var working = MintlayerAioWidgetStore.load(appCtx)
                var hasAnyChange = false
                try {
                    // P2-11: Strict 7.5s budget with cancellable async OkHttp calls so goAsync()
                    // never hits Android's 10s BroadcastReceiver ANR limit, and persist partial
                    // progress in finally even if a late endpoint times out.
                    kotlinx.coroutines.withTimeoutOrNull(7_500L) {
                        // 0. Pull cached watch-only local wallet balances (zero network, zero Keystore unlock)
                        var cachedWalletUnbondingLocks: List<com.example.wallet.WalletUnbondingLockPosition> = emptyList()
                        runCatching {
                            val vault = WalletVaultManager(appCtx)
                            val activeId = vault.getActiveAccountId()
                            if (activeId == null) {
                                // Vault wiped or no active wallet -> clear stale balances & stakingActive
                                working = working.copy(
                                    walletLiquidMl = 0.0,
                                    walletStakedMl = 0.0,
                                    walletUnbondingMl = 0.0,
                                    walletUnbondingNextEtaLabel = "",
                                    walletUnbondingNextBlocksRemaining = -1L,
                                    walletUnbondingActiveCount = 0,
                                    walletPendingRewardsMl = 0.0,
                                    stakingActive = false
                                )
                                hasAnyChange = true
                            } else {
                                val cachedMl = NonCustodialSnapshotCacheStore.loadMlSnapshot(appCtx, activeId)
                                if (cachedMl != null) {
                                    cachedWalletUnbondingLocks = cachedMl.unbondingLocks
                                    val liq = (cachedMl.spendableMlAtoms.toDouble() / ATOMS_PER_ML).takeIf { it.isFinite() } ?: 0.0
                                    val stk = (cachedMl.stakedMlAtoms.toDouble() / ATOMS_PER_ML).takeIf { it.isFinite() } ?: 0.0
                                    val unb = (cachedMl.unbondingLockedMlAtoms.toDouble() / ATOMS_PER_ML).takeIf { it.isFinite() } ?: 0.0
                                    val bestHeight = maxOf(working.chainHeight, cachedMl.chainTipHeight)
                                    val unbSummary = summarizeUnbondingForWidget(
                                        locks = cachedMl.unbondingLocks,
                                        currentChainHeight = bestHeight,
                                        observedBlockTimeSec = resolveWidgetUnbondingBlockTimeSec(working)
                                    )
                                    working = working.copy(
                                        walletLiquidMl = liq,
                                        walletStakedMl = stk,
                                        walletUnbondingMl = unb,
                                        walletUnbondingNextEtaLabel = unbSummary.etaLabel,
                                        walletUnbondingNextBlocksRemaining = unbSummary.blocksRemaining,
                                        walletUnbondingActiveCount = unbSummary.activeCount,
                                        chainHeight = bestHeight,
                                        stakingActive = stk > 0.0 || working.activePoolsOperated > 0
                                    )
                                    hasAnyChange = true
                                }
                            }
                        }

                        // 1. Live CoinGecko ML + BTC USD price (single bounded cancellable HTTP call)
                        var mlPx = working.mlPriceUsd
                        var mlChg = working.mlChange24hPct
                        var btcPx = working.btcPriceUsd
                        val fastHttp = SharedNetworkPool.baseHttpClient.newBuilder()
                            .connectTimeout(3, TimeUnit.SECONDS)
                            .readTimeout(3, TimeUnit.SECONDS)
                            .callTimeout(4, TimeUnit.SECONDS)
                            .build()
                        runCatching {
                            val req = Request.Builder()
                                .url("https://api.coingecko.com/api/v3/simple/price?ids=mintlayer,bitcoin&vs_currencies=usd&include_24hr_change=true")
                                .header("Accept", "application/json")
                                .build()
                            val rawBody = executeCancellableJsonBody(fastHttp, req)
                            if (!rawBody.isNullOrBlank()) {
                                val root = JSONObject(rawBody)
                                root.optJSONObject("mintlayer")?.let { mlObj ->
                                    val px = mlObj.optDouble("usd", 0.0)
                                    if (px.isFinite() && px > 0.0) mlPx = px
                                    val chg = mlObj.optDouble("usd_24h_change", mlChg)
                                    if (chg.isFinite()) mlChg = chg
                                }
                                root.optJSONObject("bitcoin")?.let { btcObj ->
                                    val px = btcObj.optDouble("usd", 0.0)
                                    if (px.isFinite() && px > 0.0) btcPx = px
                                }
                            }
                        }
                        if (mlPx <= 0.0) {
                            runCatching {
                                val dexPx = com.example.data.local.AppDatabase.getDatabase(appCtx)
                                    .discoveredVenueDao()
                                    .getAllSnapshot()
                                    .firstOrNull { it.lastPriceUsd.isFinite() && it.lastPriceUsd > 0.0 }
                                    ?.lastPriceUsd
                                if (dexPx != null && dexPx.isFinite() && dexPx > 0.0) mlPx = dexPx
                            }
                        }
                        working = working.copy(
                            mlPriceUsd = mlPx,
                            mlChange24hPct = mlChg,
                            btcPriceUsd = btcPx
                        )
                        hasAnyChange = true

                        // 2. Single paired ML-PoolOps /api/poolops/v1/health call (carries ALL PoolOps telemetry)
                        var gotPairedPulse = false
                        runCatching {
                            val vault = PoolOpsVaultStore(appCtx)
                            val cfg = vault.loadConfig()
                            val token = vault.loadDecryptedToken()
                            if (cfg != null && !token.isNullOrBlank()) {
                                val label = cfg.label.ifBlank { cfg.nodeId }
                                val client = PoolOpsCompanionClient()
                                val healthRes = client.fetchHealth(cfg, token)
                                healthRes.onSuccess { health ->
                                    working = mergePoolOpsHealth(working, label, health)
                                    gotPairedPulse = health.sync.bestBlockHeight > 0L
                                    hasAnyChange = true
                                    runCatching {
                                        client.fetchPoolsPayload(cfg, token).onSuccess { payload ->
                                            val poUnb = summarizePoolOpsUnbondingForWidget(
                                                pools = payload.pools,
                                                delegations = payload.unbondingDelegations,
                                                currentChainHeight = working.chainHeight,
                                                targetBlockTimeSec = working.targetBlockTimeSec
                                            )
                                            working = working.copy(
                                                poolOpsUnbondingNextEtaLabel = poUnb.etaLabel,
                                                poolOpsUnbondingNextBlocksRemaining = poUnb.blocksRemaining,
                                                poolOpsUnbondingActiveCount = poUnb.activeCount,
                                                poolOpsUnbondingNextLabel = poUnb.nextLabel
                                            )
                                        }
                                    }
                                }.onFailure {
                                    working = working.copy(
                                        poolOpsLabel = label,
                                        poolOpsStatus = PoolOpsNodeStatus.OFFLINE.badgeLabel,
                                        nodeDaemonReachable = false,
                                        walletDaemonReachable = false
                                    )
                                    hasAnyChange = true
                                }
                            } else if (cfg == null) {
                                working = clearPoolOpsFields(working)
                                hasAnyChange = true
                            }
                        }

                        // 3. Standalone Basic Network Pulse fallback: single Mainnet API v2 /chain/tip call
                        if (!gotPairedPulse) {
                            runCatching {
                                val tipReq = Request.Builder()
                                    .url("https://api-server.mintlayer.org/api/v2/chain/tip")
                                    .header("Accept", "application/json")
                                    .build()
                                val tipBody = executeCancellableJsonBody(fastHttp, tipReq)
                                if (!tipBody.isNullOrBlank()) {
                                    val tip = JSONObject(tipBody)
                                    val tipHeight = tip.optLong("block_height", 0L)
                                    val blockId = tip.optString("block_id", "").trim()
                                    var blockTsMs = working.lastBlockTimestampMs
                                    if (BLOCK_ID_HEX_REGEX.matches(blockId) && tipHeight > working.chainHeight) {
                                        runCatching {
                                            val blkUrl = "https://api-server.mintlayer.org/api/v2/block"
                                                .toHttpUrl()
                                                .newBuilder()
                                                .addPathSegment(blockId)
                                                .build()
                                            val blkReq = Request.Builder()
                                                .url(blkUrl)
                                                .header("Accept", "application/json")
                                                .build()
                                            val blkBody = executeCancellableJsonBody(fastHttp, blkReq)
                                            if (!blkBody.isNullOrBlank()) {
                                                val bObj = JSONObject(blkBody)
                                                val hdr = bObj.optJSONObject("header")
                                                val tsObj = hdr?.optJSONObject("timestamp")
                                                val tsSec = tsObj?.optLong("timestamp", 0L)
                                                    ?: hdr?.optLong("timestamp", 0L)
                                                    ?: 0L
                                                if (tsSec > 0L) blockTsMs = tsSec * 1000L
                                            }
                                        }
                                    }
                                    if (tipHeight > 0L) {
                                        working = working.copy(
                                            chainHeight = tipHeight,
                                            lastBlockTimestampMs = blockTsMs
                                        )
                                        hasAnyChange = true
                                    }
                                }
                            }
                        }

                        // Refresh unbonding countdown summary against freshest live chainHeight / observed block time
                        if (cachedWalletUnbondingLocks.isNotEmpty()) {
                            val refreshedUnb = summarizeUnbondingForWidget(
                                locks = cachedWalletUnbondingLocks,
                                currentChainHeight = working.chainHeight,
                                observedBlockTimeSec = resolveWidgetUnbondingBlockTimeSec(working)
                            )
                            working = working.copy(
                                walletUnbondingNextEtaLabel = refreshedUnb.etaLabel,
                                walletUnbondingNextBlocksRemaining = refreshedUnb.blocksRemaining,
                                walletUnbondingActiveCount = refreshedUnb.activeCount
                            )
                            hasAnyChange = true
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    if (hasAnyChange) {
                        runCatching {
                            val finalSnap = MintlayerAioWidgetStore.update(appCtx) { latest ->
                                working.copy(
                                    updatedAtMs = System.currentTimeMillis(),
                                    chainHeight = maxOf(working.chainHeight, latest.chainHeight)
                                )
                            }
                            pushToAllWidgets(appCtx, finalSnap)
                        }
                    }
                    fetchInFlight.set(false)
                    runCatching { pendingResult?.finish() }
                }
            }
        }

        fun updateSnapshotAndBroadcast(
            context: Context,
            mlPriceUsd: Double? = null,
            mlChange24hPct: Double? = null,
            btcPriceUsd: Double? = null,
            poolOpsLabel: String? = null,
            poolOpsStatus: String? = null,
            walletLiquidMl: Double? = null,
            walletStakedMl: Double? = null,
            walletUnbondingMl: Double? = null,
            walletUnbondingNextEtaLabel: String? = null,
            walletUnbondingNextBlocksRemaining: Long? = null,
            walletUnbondingActiveCount: Int? = null,
            poolOpsUnbondingNextEtaLabel: String? = null,
            poolOpsUnbondingNextBlocksRemaining: Long? = null,
            poolOpsUnbondingActiveCount: Int? = null,
            poolOpsUnbondingNextLabel: String? = null,
            walletPendingRewardsMl: Double? = null,
            stakingActive: Boolean? = null,
            chainHeight: Long? = null,
            lastBlockTimestampMs: Long? = null,
            poolOpsHealth: PoolOpsHealthSnapshot? = null,
            clearPoolOps: Boolean = false
        ) {
            val appCtx = context.applicationContext
            val next = MintlayerAioWidgetStore.update(appCtx) { current ->
                var updated = current.copy(
                    mlPriceUsd = mlPriceUsd?.takeIf { it.isFinite() && it > 0.0 } ?: current.mlPriceUsd,
                    mlChange24hPct = mlChange24hPct?.takeIf { it.isFinite() } ?: current.mlChange24hPct,
                    btcPriceUsd = btcPriceUsd?.takeIf { it.isFinite() && it > 0.0 } ?: current.btcPriceUsd,
                    walletLiquidMl = walletLiquidMl?.takeIf { it.isFinite() } ?: current.walletLiquidMl,
                    walletStakedMl = walletStakedMl?.takeIf { it.isFinite() } ?: current.walletStakedMl,
                    walletUnbondingMl = walletUnbondingMl?.takeIf { it.isFinite() } ?: current.walletUnbondingMl,
                    walletUnbondingNextEtaLabel = walletUnbondingNextEtaLabel ?: current.walletUnbondingNextEtaLabel,
                    walletUnbondingNextBlocksRemaining = walletUnbondingNextBlocksRemaining ?: current.walletUnbondingNextBlocksRemaining,
                    walletUnbondingActiveCount = walletUnbondingActiveCount ?: current.walletUnbondingActiveCount,
                    poolOpsUnbondingNextEtaLabel = poolOpsUnbondingNextEtaLabel ?: current.poolOpsUnbondingNextEtaLabel,
                    poolOpsUnbondingNextBlocksRemaining = poolOpsUnbondingNextBlocksRemaining ?: current.poolOpsUnbondingNextBlocksRemaining,
                    poolOpsUnbondingActiveCount = poolOpsUnbondingActiveCount ?: current.poolOpsUnbondingActiveCount,
                    poolOpsUnbondingNextLabel = poolOpsUnbondingNextLabel ?: current.poolOpsUnbondingNextLabel,
                    walletPendingRewardsMl = walletPendingRewardsMl?.takeIf { it.isFinite() } ?: current.walletPendingRewardsMl,
                    stakingActive = stakingActive ?: current.stakingActive,
                    chainHeight = chainHeight?.takeIf { it > 0L } ?: current.chainHeight,
                    lastBlockTimestampMs = lastBlockTimestampMs?.takeIf { it > 0L } ?: current.lastBlockTimestampMs
                )
                if (clearPoolOps) {
                    updated = clearPoolOpsFields(updated)
                } else if (poolOpsHealth != null) {
                    val effectiveLabel = poolOpsLabel?.ifBlank { poolOpsHealth.nodeId }
                        ?: updated.poolOpsLabel.ifBlank { poolOpsHealth.nodeId }
                    updated = mergePoolOpsHealth(updated, effectiveLabel, poolOpsHealth)
                } else {
                    updated = updated.copy(
                        poolOpsLabel = poolOpsLabel ?: updated.poolOpsLabel,
                        poolOpsStatus = poolOpsStatus ?: updated.poolOpsStatus
                    )
                }
                updated.copy(updatedAtMs = System.currentTimeMillis())
            }
            pushToAllWidgets(appCtx, next)
        }

        internal fun clearPoolOpsFields(base: MintlayerWidgetSnapshot): MintlayerWidgetSnapshot {
            return base.copy(
                poolOpsLabel = "",
                poolOpsStatus = "",
                nodeDaemonReachable = false,
                walletDaemonReachable = false,
                syncProgressPct = 0.0,
                isInitialBlockDownload = false,
                peerCount = 0,
                uptimeSeconds = 0L,
                walletLocked = false,
                targetBlockTimeSec = 120,
                observedAvgBlockTimeSec = 0.0,
                activePoolsOperated = 0,
                fleetTotalPledgeMl = 0.0,
                fleetTotalDelegatedMl = 0.0,
                fleetTotalStakeMl = 0.0,
                blocks24h = 0,
                blocks7d = 0,
                blocks30d = 0,
                expectedBlocks7d = 0.0,
                lastBlockProducedHeight = 0L,
                lastBlockProducedAtMs = 0L,
                estDailyYieldMl = 0.0,
                estMonthlyYieldMl = 0.0,
                poolOpsUnbondingNextEtaLabel = "",
                poolOpsUnbondingNextBlocksRemaining = -1L,
                poolOpsUnbondingActiveCount = 0,
                poolOpsUnbondingNextLabel = "",
                harvestEligibleCount = 0,
                harvestNextBatchCount = 0,
                harvestRemainingAfterNextBatch = 0,
                harvestCooldownCount = 0,
                lastHarvestAtMs = 0L,
                nextAutopilotSyncAtMs = 0L,
                totalAutoHarvestedMl = 0.0,
                rewardStrategyMode = "",
                autoFillPhase = "",
                autoFillPoolSelection = "",
                autoFillTargetSaturationPct = 100.0,
                autoFillActivePoolLabel = "",
                autoFillActivePoolSaturationPct = 0.0,
                autoFillRemainingToTargetMl = 0.0,
                autoFillTotalStakedMl = 0.0,
                autoFillLastStakedAtMs = 0L,
                autoFillHarvestedOutMl = 0.0,
                autoFillLastHarvestOutAtMs = 0L,
                autoFillMaturingHarvestMl = 0.0,
                autoFillNextMaturingBlocks = -1L,
                autoFillStagingSpendableMl = 0.0,
                autoFillNextPoolNumber = 1,
                autoFillNextPoolProgressPct = 0.0,
                walletRpcLastLatencyMs = -1L,
                walletRpcAvgLatencyMs = -1L,
                walletRpcErrorCount = 0,
                indexerFreshPools = 0,
                indexerStalePools = 0,
                indexerTotalPools = 0,
                indexer429Count = 0,
                indexerErrorCount = 0,
                pcSafetyTier = "",
                pcSafetyActivePools = 0,
                pcSafetyMaxSafePools = 0,
                pcSafetyRamUsedPct = 0.0,
                pcSafetyRamBlocked = false,
                pcSafetySsdFreeGb = 0.0,
                pcSafetyDiskBrakeActive = false,
                anomalyCount = 0,
                anomalyCriticalCount = 0,
                topAnomalyTitle = "",
                topAnomalyDetail = "",
                coreCompatStatus = "",
                coreCompatHeadline = "",
                coreCompatAlertCritical = false,
                coreConsensusForkHeight = 0L,
                coreForkBlocksRemaining = -1L,
                coreInstalledVersion = ""
            )
        }

        internal fun mergePoolOpsHealth(
            base: MintlayerWidgetSnapshot,
            label: String,
            health: PoolOpsHealthSnapshot
        ): MintlayerWidgetSnapshot {
            val tel = health.telemetry
            val parsedLastBlockMs = parseIsoOrSecMs(
                iso = tel?.networkPulse?.lastBlockTimestamp.orEmpty(),
                secFallback = health.sync.bestBlockTimestampSec
            )
            val parsedLastHarvestMs = parseIsoOrSecMs(
                iso = tel?.harvestQueue?.lastHarvestAt.orEmpty(),
                secFallback = 0L
            )
            val strat = tel?.rewardStrategy
            val parsedAutoFillInMs = parseIsoOrSecMs(
                iso = strat?.autoFillLastStakedAt.orEmpty(),
                secFallback = 0L
            )
            val parsedAutoFillOutMs = parseIsoOrSecMs(
                iso = strat?.flowLastHarvestOutAt.orEmpty(),
                secFallback = 0L
            )
            val bestHeight = maxOf(
                tel?.networkPulse?.currentHeight ?: 0L,
                health.sync.bestBlockHeight
            ).takeIf { it > 0L } ?: base.chainHeight

            val anomalies = tel?.anomalies.orEmpty()
            val topAnom = anomalies.firstOrNull { it.severity.equals("critical", ignoreCase = true) }
                ?: anomalies.firstOrNull()
            val readiness = health.upgradeReadiness
            val isCoreCompatCritical = readiness != null && (
                readiness.upgradeRequired ||
                    readiness.requiresPoolOpsUpdate ||
                    readiness.daemonVersionSkewCritical ||
                    readiness.compatibilityStatus in setOf(
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UPGRADE_REQUIRED,
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER,
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED
                    )
                )
            val resolvedCompatHeadline = readiness?.let { r ->
                r.headline.ifBlank { r.statusLabel }.ifBlank { r.warningMessage }
            }.orEmpty()

            return base.copy(
                poolOpsLabel = label,
                poolOpsStatus = health.status.badgeLabel,
                nodeDaemonReachable = tel?.nodeDaemonReachable ?: (health.status != PoolOpsNodeStatus.OFFLINE),
                walletDaemonReachable = tel?.walletDaemonReachable ?: (health.status != PoolOpsNodeStatus.OFFLINE),
                syncProgressPct = if (health.sync.syncProgressPct > 0.0) {
                    health.sync.syncProgressPct
                } else if (health.sync.isSynced) {
                    100.0
                } else {
                    0.0
                },
                isInitialBlockDownload = health.sync.isInitialBlockDownload,
                peerCount = health.sync.peerCount,
                uptimeSeconds = health.staking.uptimeSeconds,
                walletLocked = health.staking.walletLocked,
                walletPendingRewardsMl = tel?.walletPendingRewardsMl ?: base.walletPendingRewardsMl,
                stakingActive = health.staking.stakingEnabled || base.walletStakedMl > 0.0,
                activePoolsOperated = tel?.fleetYield?.activePoolCount ?: health.staking.activePoolsOperated,
                chainHeight = bestHeight,
                targetBlockTimeSec = tel?.networkPulse?.targetBlockTimeSec ?: 120,
                observedAvgBlockTimeSec = tel?.networkPulse?.observedAvgBlockTimeSec ?: 0.0,
                lastBlockTimestampMs = parsedLastBlockMs.takeIf { it > 0L } ?: base.lastBlockTimestampMs,
                fleetTotalPledgeMl = tel?.fleetYield?.totalPledgeMl ?: base.fleetTotalPledgeMl,
                fleetTotalDelegatedMl = tel?.fleetYield?.totalDelegatedMl ?: base.fleetTotalDelegatedMl,
                fleetTotalStakeMl = tel?.fleetYield?.totalFleetStakeMl ?: base.fleetTotalStakeMl,
                blocks24h = maxOf(tel?.fleetYield?.blocks24h ?: 0, health.staking.blocksProduced24h),
                blocks7d = maxOf(tel?.fleetYield?.blocks7d ?: 0, health.staking.blocksProduced7d),
                blocks30d = maxOf(tel?.fleetYield?.blocks30d ?: 0, health.staking.blocksProduced30d),
                expectedBlocks7d = health.staking.expectedBlocks7d.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                lastBlockProducedHeight = health.staking.lastBlockProducedHeight.coerceAtLeast(0L),
                lastBlockProducedAtMs = health.staking.lastBlockProducedAtMs.coerceAtLeast(0L),
                estDailyYieldMl = tel?.fleetYield?.estDailyYieldMl ?: base.estDailyYieldMl,
                estMonthlyYieldMl = tel?.fleetYield?.estMonthlyYieldMl ?: base.estMonthlyYieldMl,
                harvestEligibleCount = tel?.harvestQueue?.eligiblePoolCount ?: 0,
                harvestNextBatchCount = tel?.harvestQueue?.nextBatchCount ?: 0,
                harvestMaxPerTick = tel?.harvestQueue?.maxPerTick ?: 5,
                harvestRemainingAfterNextBatch = tel?.harvestQueue?.remainingAfterNextBatch ?: 0,
                harvestCooldownCount = tel?.harvestQueue?.inMempoolCooldownCount ?: 0,
                lastHarvestAtMs = parsedLastHarvestMs,
                nextAutopilotSyncAtMs = tel?.harvestQueue?.nextAutopilotSyncInSec
                    ?.takeIf { it >= 0 }
                    ?.let { sec ->
                        val anchor = if (health.timestampMs > 0L) health.timestampMs else System.currentTimeMillis()
                        anchor + sec * 1000L
                    } ?: 0L,
                totalAutoHarvestedMl = tel?.harvestQueue?.totalAutoHarvestedMl ?: 0.0,
                rewardStrategyMode = strat?.mode.orEmpty(),
                autoFillPhase = strat?.autoFillPhase.orEmpty(),
                autoFillPoolSelection = strat?.autoFillPoolSelection.orEmpty(),
                autoFillTargetSaturationPct = strat?.autoFillTargetSaturationPct ?: 100.0,
                autoFillActivePoolLabel = strat?.autoFillActivePoolLabel.orEmpty(),
                autoFillActivePoolSaturationPct = strat?.autoFillActivePoolSaturationPct ?: 0.0,
                autoFillRemainingToTargetMl = strat?.autoFillRemainingToTargetMl ?: 0.0,
                autoFillTotalStakedMl = strat?.flowAutoFilledInMl ?: strat?.autoFillTotalStakedMl ?: 0.0,
                autoFillLastStakedAtMs = parsedAutoFillInMs,
                autoFillHarvestedOutMl = strat?.flowHarvestedOutMl ?: 0.0,
                autoFillLastHarvestOutAtMs = parsedAutoFillOutMs,
                autoFillMaturingHarvestMl = strat?.flowMaturingHarvestMl ?: 0.0,
                autoFillNextMaturingBlocks = strat?.flowNextMaturingBlocks ?: -1L,
                autoFillStagingSpendableMl = strat?.stagingSpendableMl ?: (tel?.walletLiquidMl ?: 0.0),
                autoFillNextPoolNumber = strat?.nextPoolNumber ?: 1,
                autoFillNextPoolProgressPct = strat?.nextPoolProgressPct ?: 0.0,
                walletRpcLastLatencyMs = tel?.rpcIndexer?.walletRpcLastLatencyMs ?: health.latencyMs,
                walletRpcAvgLatencyMs = tel?.rpcIndexer?.walletRpcAvgLatencyMs ?: health.latencyMs,
                walletRpcErrorCount = tel?.rpcIndexer?.walletRpcErrorCount ?: 0,
                indexerFreshPools = tel?.rpcIndexer?.indexerFreshPools ?: 0,
                indexerStalePools = tel?.rpcIndexer?.indexerStalePools ?: 0,
                indexerTotalPools = tel?.rpcIndexer?.indexerTotalPools ?: 0,
                indexer429Count = tel?.rpcIndexer?.indexer429Count ?: 0,
                indexerErrorCount = tel?.rpcIndexer?.indexerErrorCount ?: 0,
                pcSafetyTier = tel?.pcSafety?.activeTier.orEmpty(),
                pcSafetyActivePools = tel?.pcSafety?.activePools ?: health.staking.activePoolsOperated,
                pcSafetyMaxSafePools = tel?.pcSafety?.maxSafePools ?: 0,
                pcSafetyRamUsedPct = tel?.pcSafety?.ramUsedPct ?: 0.0,
                pcSafetyRamGatePct = tel?.pcSafety?.ramPressureGatePct ?: 90.0,
                pcSafetyRamBlocked = tel?.pcSafety?.ramPressureBlocked ?: false,
                pcSafetySsdFreeGb = tel?.pcSafety?.ssdFreeGb ?: 0.0,
                pcSafetyDiskBrakeActive = tel?.pcSafety?.lowDiskBrakeActive ?: false,
                pcSafetyDiskThresholdGb = tel?.pcSafety?.lowDiskThresholdGb ?: 5.0,
                anomalyCount = anomalies.size,
                anomalyCriticalCount = anomalies.count { it.severity.equals("critical", ignoreCase = true) },
                topAnomalyTitle = topAnom?.title.orEmpty(),
                topAnomalyDetail = topAnom?.detail.orEmpty(),
                coreCompatStatus = readiness?.compatibilityStatus.orEmpty(),
                coreCompatHeadline = resolvedCompatHeadline,
                coreCompatAlertCritical = isCoreCompatCritical,
                coreConsensusForkHeight = readiness?.consensusForkHeight?.takeIf { it > 0L } ?: 0L,
                coreForkBlocksRemaining = readiness?.blocksRemaining ?: -1L,
                coreInstalledVersion = readiness?.installedVersion?.ifBlank { readiness.recommendedVersion }.orEmpty()
            )
        }

        fun pushToAllWidgets(context: Context, snap: MintlayerWidgetSnapshot) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(context)
                val basicIds = mgr.getAppWidgetIds(ComponentName(context, MintlayerAioWidgetProvider::class.java))
                basicIds.forEach { id -> renderWidget(context, mgr, id, snap) }
                val poolOpsIds = mgr.getAppWidgetIds(ComponentName(context, MintlayerPoolOpsWidgetProvider::class.java))
                poolOpsIds.forEach { id ->
                    renderModularWidget(
                        context = context,
                        appWidgetManager = mgr,
                        appWidgetId = id,
                        snap = snap,
                        isPoolOpsLayout = true
                    )
                }
            }
        }

        fun renderWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            snap: MintlayerWidgetSnapshot
        ) {
            renderModularWidget(
                context = context,
                appWidgetManager = appWidgetManager,
                appWidgetId = appWidgetId,
                snap = snap,
                isPoolOpsLayout = false
            )
        }

        internal fun renderModularWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            snap: MintlayerWidgetSnapshot,
            isPoolOpsLayout: Boolean,
            optionsOverride: Bundle? = null
        ) {
            val effectiveOptions = optionsOverride ?: runCatching {
                appWidgetManager.getAppWidgetOptions(appWidgetId)
            }.getOrNull()
            val sizeProfile = MintlayerWidgetCardBuilder.resolveSizeProfile(
                context = context,
                appWidgetId = appWidgetId,
                options = effectiveOptions
            )
            val views = buildRemoteViews(
                context = context,
                appWidgetId = appWidgetId,
                snap = snap,
                isPoolOpsLayout = isPoolOpsLayout,
                sizeProfile = sizeProfile
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_cards_list)
            }
        }

        internal const val HEADER_EMBLEM_MIN_WIDTH_DP = 190

        internal data class WidgetHeaderActionSizing(
            val buttonSizeDp: Float,
            val gapDp: Float
        )

        internal fun resolveHeaderActionSizing(widthTier: WidgetWidthTier): WidgetHeaderActionSizing {
            return when (widthTier) {
                WidgetWidthTier.COMPACT -> WidgetHeaderActionSizing(buttonSizeDp = 32f, gapDp = 12f)
                WidgetWidthTier.STANDARD -> WidgetHeaderActionSizing(buttonSizeDp = 34f, gapDp = 14f)
                WidgetWidthTier.WIDE -> WidgetHeaderActionSizing(buttonSizeDp = 36f, gapDp = 16f)
            }
        }

        internal fun buildRemoteViews(
            context: Context,
            appWidgetId: Int,
            snap: MintlayerWidgetSnapshot,
            isPoolOpsLayout: Boolean,
            sizeProfile: WidgetSizeProfile = WidgetSizeProfile.DEFAULT,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): RemoteViews {
            val defaultPreset = if (isPoolOpsLayout) WidgetPreset.POOLOPS else WidgetPreset.BASIC
            val cfg = MintlayerWidgetConfigStore.load(context, appWidgetId, defaultPreset)
            val layoutId = if (isPoolOpsLayout) R.layout.widget_poolops_fleet else R.layout.widget_mintlayer_aio
            val views = RemoteViews(context.packageName, layoutId)

            val isCompact = sizeProfile.widthTier == WidgetWidthTier.COMPACT
            val isWide = sizeProfile.widthTier == WidgetWidthTier.WIDE
            val density = context.resources.displayMetrics.density
            val hPadPx = (when {
                isCompact -> 7f
                isWide -> 12f
                else -> 10f
            } * density).roundToInt()
            val vPadPx = ((if (sizeProfile.isShortHeight) 5f else 8f) * density).roundToInt()
            views.setViewPadding(R.id.widget_root, hPadPx, vPadPx, hPadPx, vPadPx)

            // Hide top decorative glow bar on very short heights to maximize ListView card space
            views.setViewVisibility(
                R.id.widget_top_glow,
                if (sizeProfile.isShortHeight) View.GONE else View.VISIBLE
            )

            // Responsive pinned header typography & badge visibility
            views.setTextViewTextSize(
                R.id.widget_title,
                TypedValue.COMPLEX_UNIT_SP,
                when {
                    isCompact -> 13f
                    isWide -> 16f
                    else -> 15f
                }
            )
            views.setTextViewText(R.id.widget_preset_badge, cfg.preset.badgeLabel)
            when (cfg.preset) {
                WidgetPreset.BASIC -> {
                    views.setTextColor(R.id.widget_preset_badge, Color.parseColor("#5CE1FF"))
                    views.setInt(R.id.widget_preset_badge, "setBackgroundResource", R.drawable.widget_pill_cyan)
                }
                WidgetPreset.POOLOPS -> {
                    views.setTextColor(R.id.widget_preset_badge, Color.parseColor("#45F0A1"))
                    views.setInt(R.id.widget_preset_badge, "setBackgroundResource", R.drawable.widget_pill_emerald)
                }
                WidgetPreset.CUSTOM -> {
                    views.setTextColor(R.id.widget_preset_badge, Color.parseColor("#E9D5FF"))
                    views.setInt(R.id.widget_preset_badge, "setBackgroundResource", R.drawable.widget_pill_violet)
                }
            }
            // Hide decorative emblem on ultra-narrow widgets (< 190dp) so the title retains
            // comfortable readable width alongside the enlarged, separated action buttons (API 30 & 31+)
            views.setViewVisibility(
                R.id.widget_emblem_frame,
                if (sizeProfile.widthDp < HEADER_EMBLEM_MIN_WIDTH_DP) View.GONE else View.VISIBLE
            )

            // Hide preset pill when narrow (< 220dp) so header title + gear + refresh stay clean and compact
            views.setViewVisibility(
                R.id.widget_preset_badge,
                if (isCompact) View.GONE else View.VISIBLE
            )
            views.setTextViewTextSize(
                R.id.widget_preset_badge,
                TypedValue.COMPLEX_UNIT_SP,
                if (isWide) 11.5f else 11f
            )

            // Responsive enlarged & separated Settings / Refresh action buttons (API 31+; API 30 uses 34dp / 14dp XML defaults)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sdkInt >= Build.VERSION_CODES.S) {
                val actionSizing = resolveHeaderActionSizing(sizeProfile.widthTier)
                views.setViewLayoutWidth(
                    R.id.widget_config_btn,
                    actionSizing.buttonSizeDp,
                    TypedValue.COMPLEX_UNIT_DIP
                )
                views.setViewLayoutHeight(
                    R.id.widget_config_btn,
                    actionSizing.buttonSizeDp,
                    TypedValue.COMPLEX_UNIT_DIP
                )
                views.setViewLayoutMargin(
                    R.id.widget_config_btn,
                    RemoteViews.MARGIN_END,
                    actionSizing.gapDp,
                    TypedValue.COMPLEX_UNIT_DIP
                )
                views.setViewLayoutWidth(
                    R.id.widget_refresh_btn,
                    actionSizing.buttonSizeDp,
                    TypedValue.COMPLEX_UNIT_DIP
                )
                views.setViewLayoutHeight(
                    R.id.widget_refresh_btn,
                    actionSizing.buttonSizeDp,
                    TypedValue.COMPLEX_UNIT_DIP
                )
            }

            // Attach vertically scrollable ListView cards (API 31+ atomic RemoteCollectionItems;
            // API 24-30 fallback via BIND_REMOTEVIEWS MintlayerWidgetRemoteViewsService)
            views.setEmptyView(R.id.widget_cards_list, R.id.widget_cards_empty)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sdkInt >= Build.VERSION_CODES.S) {
                val cardItems = MintlayerWidgetCardBuilder.buildCardItems(
                    context = context,
                    appWidgetId = appWidgetId,
                    snap = snap,
                    isPoolOpsLayout = isPoolOpsLayout,
                    sizeProfile = sizeProfile
                )
                val collectionBuilder = RemoteViews.RemoteCollectionItems.Builder()
                    .setHasStableIds(true)
                    .setViewTypeCount(MintlayerWidgetCardBuilder.TOTAL_VIEW_TYPE_COUNT)
                cardItems.forEach { item ->
                    collectionBuilder.addItem(item.itemId, item.remoteViews)
                }
                views.setRemoteAdapter(R.id.widget_cards_list, collectionBuilder.build())
            } else {
                val serviceIntent = Intent(context, MintlayerWidgetRemoteViewsService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    putExtra(MintlayerWidgetRemoteViewsService.EXTRA_IS_POOLOPS_LAYOUT, isPoolOpsLayout)
                    putExtra(MintlayerWidgetRemoteViewsService.EXTRA_WIDTH_DP, sizeProfile.widthDp)
                    putExtra(MintlayerWidgetRemoteViewsService.EXTRA_HEIGHT_DP, sizeProfile.heightDp)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                @Suppress("DEPRECATION")
                views.setRemoteAdapter(R.id.widget_cards_list, serviceIntent)
            }

            // Tap Brand Area / Empty state -> Open Mintlayer AIO (PoolOps widget routes directly to Pool Operator Hub).
            // Scoped to widget_header_brand rather than widget_header_bar so the separation gap between Settings
            // and Refresh remains a neutral dead-zone that cannot accidentally launch MainActivity.
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (isPoolOpsLayout) {
                    putExtra(EXTRA_WIDGET_TARGET_NAV_INDEX, 2)
                    putExtra(EXTRA_WIDGET_TARGET_STAKE_SUBTAB, 1)
                }
            }
            val openPi = PendingIntent.getActivity(
                context,
                appWidgetId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_header_brand, openPi)
            views.setOnClickPendingIntent(R.id.widget_cards_empty, openPi)

            // Tap any scrollable ListView card -> Open Mintlayer AIO via explicit-component PendingIntent template
            // (Android 14+ safe: FLAG_MUTABLE is strictly paired with an explicit MainActivity component Intent)
            val templateFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val openTemplatePi = PendingIntent.getActivity(
                context,
                30_000 + appWidgetId,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                templateFlags
            )
            views.setPendingIntentTemplate(R.id.widget_cards_list, openTemplatePi)

            // Tap Gear -> Open Widget Customization Screen (provider ownership & type derived strictly from AppWidgetManager)
            val cfgIntent = Intent(context, MintlayerWidgetConfigActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val cfgPi = PendingIntent.getActivity(
                context,
                10_000 + appWidgetId,
                cfgIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_config_btn, cfgPi)

            // Tap Refresh -> Route exclusively through internal exported="false" receiver with rate-limit cooldown (P2-10)
            val refreshIntent = Intent(context, MintlayerWidgetRefreshReceiver::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                20_000 + appWidgetId,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)

            return views
        }

        internal fun formatCompactMl(value: Double): String {
            val a = abs(value)
            return when {
                a >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
                a >= 10_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
                a >= 1_000.0 -> String.format(Locale.US, "%,.0f", value)
                a >= 10.0 -> String.format(Locale.US, "%.1f", value)
                else -> String.format(Locale.US, "%.2f", value)
            }
        }

        internal fun formatUptime(uptimeSec: Long): String {
            if (uptimeSec <= 0L) return "--"
            val days = uptimeSec / 86_400L
            val hours = (uptimeSec % 86_400L) / 3_600L
            val mins = (uptimeSec % 3_600L) / 60L
            return when {
                days > 0L -> "${days}d ${hours}h"
                hours > 0L -> "${hours}h ${mins}m"
                else -> "${mins}m"
            }
        }

        internal fun formatRelativeAge(timestampMs: Long): String {
            if (timestampMs <= 0L) return "--"
            val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
            return when {
                diffSec < 60L -> "${diffSec}s ago"
                diffSec < 3_600L -> "${diffSec / 60L}m ago"
                diffSec < 86_400L -> "${diffSec / 3_600L}h ago"
                else -> "${diffSec / 86_400L}d ago"
            }
        }

        internal fun formatTierBadge(rawTier: String): String {
            return when (rawTier.trim().lowercase(Locale.US)) {
                "conservative" -> "CONSERVATIVE"
                "balanced" -> "BALANCED"
                "high_capacity" -> "HIGH CAP"
                "unrestricted" -> "UNRESTRICTED"
                else -> rawTier.uppercase(Locale.US)
            }
        }

        internal fun parseIsoOrSecMs(iso: String, secFallback: Long): Long {
            val clean = iso.trim()
            if (clean.isNotEmpty() && clean != "null") {
                val patterns = listOf(
                    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                    "yyyy-MM-dd'T'HH:mm:ss'Z'"
                )
                for (p in patterns) {
                    val parsed = runCatching {
                        SimpleDateFormat(p, Locale.US).apply {
                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                        }.parse(clean)?.time
                    }.getOrNull()
                    if (parsed != null && parsed > 0L) return parsed
                }
            }
            return if (secFallback > 0L) secFallback * 1000L else 0L
        }
    }
}

/**
 * Internal non-exported BroadcastReceiver (`android:exported="false"`) handling manual Home-Screen
 * widget refresh button taps with a 20-second cooldown so 3rd-party apps cannot forge or spam
 * widget refresh broadcasts (P2-10).
 */
class MintlayerWidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != MintlayerAioWidgetProvider.ACTION_REFRESH_WIDGET) return
        if (!MintlayerAioWidgetProvider.shouldAcceptRefreshBroadcast()) return
        MintlayerAioWidgetProvider.triggerAsyncLiveFetch(
            context = context,
            goAsyncSafe = { runCatching { goAsync() }.getOrNull() }
        )
    }
}
