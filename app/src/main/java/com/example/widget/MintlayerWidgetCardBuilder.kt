package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.example.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal enum class WidgetWidthTier {
    COMPACT,   // < 220dp (2-cell / narrow)
    STANDARD,  // 220dp .. 299dp (standard phone 3-4 cell)
    WIDE       // >= 300dp (wide 4-5 cell / tablet / landscape)
}

internal data class WidgetSizeProfile(
    val widthDp: Int,
    val heightDp: Int,
    val widthTier: WidgetWidthTier,
    val isShortHeight: Boolean
) {
    companion object {
        const val COMPACT_WIDTH_MAX_DP = 219
        const val WIDE_WIDTH_MIN_DP = 300
        const val SHORT_HEIGHT_MAX_DP = 179
        const val DEFAULT_WIDTH_DP = 280
        const val DEFAULT_HEIGHT_DP = 320

        val DEFAULT = fromDimensions(DEFAULT_WIDTH_DP, DEFAULT_HEIGHT_DP)

        fun fromDimensions(widthDp: Int, heightDp: Int): WidgetSizeProfile {
            val effectiveW = if (widthDp > 0) widthDp else DEFAULT_WIDTH_DP
            val effectiveH = if (heightDp > 0) heightDp else DEFAULT_HEIGHT_DP
            val tier = when {
                effectiveW <= COMPACT_WIDTH_MAX_DP -> WidgetWidthTier.COMPACT
                effectiveW >= WIDE_WIDTH_MIN_DP -> WidgetWidthTier.WIDE
                else -> WidgetWidthTier.STANDARD
            }
            return WidgetSizeProfile(
                widthDp = effectiveW,
                heightDp = effectiveH,
                widthTier = tier,
                isShortHeight = effectiveH <= SHORT_HEIGHT_MAX_DP
            )
        }

        fun fromOptions(
            options: Bundle?,
            fallbackWidthDp: Int = DEFAULT_WIDTH_DP,
            fallbackHeightDp: Int = DEFAULT_HEIGHT_DP,
            isLandscape: Boolean = false
        ): WidgetSizeProfile {
            val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
            val maxW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
            val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
            val maxH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
            // Android launchers report portrait dimensions as (MIN_WIDTH, MAX_HEIGHT) and
            // landscape dimensions as (MAX_WIDTH, MIN_HEIGHT). Resolve orientation-accurately
            // while gracefully falling back if only MIN_WIDTH/MIN_HEIGHT are populated.
            val resolvedW = if (isLandscape) {
                when {
                    maxW > 0 -> maxW
                    minW > 0 -> minW
                    fallbackWidthDp > 0 -> fallbackWidthDp
                    else -> DEFAULT_WIDTH_DP
                }
            } else {
                when {
                    minW > 0 -> minW
                    maxW > 0 -> maxW
                    fallbackWidthDp > 0 -> fallbackWidthDp
                    else -> DEFAULT_WIDTH_DP
                }
            }
            val resolvedH = if (isLandscape) {
                when {
                    minH > 0 -> minH
                    maxH > 0 -> maxH
                    fallbackHeightDp > 0 -> fallbackHeightDp
                    else -> DEFAULT_HEIGHT_DP
                }
            } else {
                when {
                    maxH > 0 -> maxH
                    minH > 0 -> minH
                    fallbackHeightDp > 0 -> fallbackHeightDp
                    else -> DEFAULT_HEIGHT_DP
                }
            }
            return fromDimensions(resolvedW, resolvedH)
        }
    }
}

internal enum class WidgetCardKind(val stableId: Long) {
    HERO_MARKET(1L),
    NODE_SYNC_HEALTH(2L),
    WALLET_STAKING(3L),
    NETWORK_PULSE(4L),
    FLEET_YIELD(5L),
    AUTO_FILL_STRATEGY(11L),
    HARVEST_QUEUE(6L),
    RPC_INDEXER(7L),
    PC_SAFETY(8L),
    FLEET_ALERTS(9L),
    FOOTER_STATUS(10L);

    /**
     * Incorporates [WidgetWidthTier] into the stable item ID so telemetry refreshes at the same
     * width tier preserve ListView scroll position, while resizes that cross layout tiers force
     * ListView to bind the new standard/compact card layout cleanly without view-type reuse glitches.
     */
    fun itemIdForTier(tier: WidgetWidthTier): Long = stableId + (tier.ordinal * 100L)
}

internal data class BuiltWidgetCardItem(
    val kind: WidgetCardKind,
    val itemId: Long,
    val layoutResId: Int,
    val remoteViews: RemoteViews
)

/**
 * Single authoritative builder for scrollable widget cards across both API 31+
 * `RemoteViews.RemoteCollectionItems` and API 24-30 `MintlayerWidgetRemoteViewsService`.
 *
 * Guarantees:
 *  - Every enabled section is emitted as a scrollable `ListView` item (never clipped off-screen).
 *  - Multi-column KPI cards switch to compact stacked layouts when resized narrower than 220dp.
 *  - Wave 2 P1-12 App Lock & Hide Balances redaction (`isSensitiveWidgetDataMasked`) is applied
 *    uniformly inside every card and footer item.
 */
internal object MintlayerWidgetCardBuilder {

    // 11 standard/wide card layouts + 7 compact-stacked multi-column card layouts
    const val TOTAL_VIEW_TYPE_COUNT = 18

    fun resolveSizeProfile(
        context: Context,
        appWidgetId: Int,
        options: Bundle?
    ): WidgetSizeProfile {
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val (savedW, savedH) = MintlayerWidgetConfigStore.loadSize(context, appWidgetId)
        val profile = WidgetSizeProfile.fromOptions(
            options = options,
            fallbackWidthDp = savedW,
            fallbackHeightDp = savedH,
            isLandscape = isLandscape
        )
        val hasLiveOptions = options != null && (
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) > 0 ||
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) > 0 ||
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) > 0 ||
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) > 0
            )
        if (hasLiveOptions) {
            MintlayerWidgetConfigStore.saveSize(
                context = context,
                appWidgetId = appWidgetId,
                widthDp = profile.widthDp,
                heightDp = profile.heightDp
            )
        }
        return profile
    }

    fun resolveCardKinds(
        cfg: MintlayerWidgetConfig,
        isPoolOpsLayout: Boolean
    ): List<WidgetCardKind> = buildList {
        if (!isPoolOpsLayout) {
            add(WidgetCardKind.HERO_MARKET)
        }
        if (cfg.showNodeSyncHealth) add(WidgetCardKind.NODE_SYNC_HEALTH)
        if (cfg.showWalletStaking) add(WidgetCardKind.WALLET_STAKING)
        if (cfg.showNetworkPulse) add(WidgetCardKind.NETWORK_PULSE)
        if (cfg.showFleetYield) add(WidgetCardKind.FLEET_YIELD)
        if (cfg.showAutoFillStrategy) add(WidgetCardKind.AUTO_FILL_STRATEGY)
        if (cfg.showHarvestQueue) add(WidgetCardKind.HARVEST_QUEUE)
        if (cfg.showRpcIndexer) add(WidgetCardKind.RPC_INDEXER)
        if (cfg.showPcSafety) add(WidgetCardKind.PC_SAFETY)
        if (cfg.showFleetAlerts) add(WidgetCardKind.FLEET_ALERTS)
        add(WidgetCardKind.FOOTER_STATUS)
    }

    fun buildCardItems(
        context: Context,
        appWidgetId: Int,
        snap: MintlayerWidgetSnapshot,
        isPoolOpsLayout: Boolean,
        sizeProfile: WidgetSizeProfile = WidgetSizeProfile.DEFAULT
    ): List<BuiltWidgetCardItem> {
        val defaultPreset = if (isPoolOpsLayout) WidgetPreset.POOLOPS else WidgetPreset.BASIC
        val cfg = MintlayerWidgetConfigStore.load(context, appWidgetId, defaultPreset)
        val maskSensitive = MintlayerAioWidgetProvider.isSensitiveWidgetDataMasked(context)
        val isPaired = snap.poolOpsStatus.isNotBlank()
        val kinds = resolveCardKinds(cfg, isPoolOpsLayout)
        return kinds.map { kind ->
            buildSingleCard(
                context = context,
                kind = kind,
                snap = snap,
                isPaired = isPaired,
                maskSensitive = maskSensitive,
                sizeProfile = sizeProfile
            )
        }
    }

    private fun buildSingleCard(
        context: Context,
        kind: WidgetCardKind,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        sizeProfile: WidgetSizeProfile
    ): BuiltWidgetCardItem {
        val isCompact = sizeProfile.widthTier == WidgetWidthTier.COMPACT
        val isWide = sizeProfile.widthTier == WidgetWidthTier.WIDE
        val layoutRes = when (kind) {
            WidgetCardKind.HERO_MARKET -> R.layout.widget_card_hero_market
            WidgetCardKind.NODE_SYNC_HEALTH -> R.layout.widget_card_node_sync
            WidgetCardKind.WALLET_STAKING ->
                if (isCompact) R.layout.widget_card_wallet_staking_compact else R.layout.widget_card_wallet_staking
            WidgetCardKind.NETWORK_PULSE ->
                if (isCompact) R.layout.widget_card_network_pulse_compact else R.layout.widget_card_network_pulse
            WidgetCardKind.FLEET_YIELD ->
                if (isCompact) R.layout.widget_card_fleet_yield_compact else R.layout.widget_card_fleet_yield
            WidgetCardKind.AUTO_FILL_STRATEGY ->
                if (isCompact) R.layout.widget_card_auto_fill_compact else R.layout.widget_card_auto_fill
            WidgetCardKind.HARVEST_QUEUE ->
                if (isCompact) R.layout.widget_card_harvest_queue_compact else R.layout.widget_card_harvest_queue
            WidgetCardKind.RPC_INDEXER ->
                if (isCompact) R.layout.widget_card_rpc_indexer_compact else R.layout.widget_card_rpc_indexer
            WidgetCardKind.PC_SAFETY ->
                if (isCompact) R.layout.widget_card_pc_safety_compact else R.layout.widget_card_pc_safety
            WidgetCardKind.FLEET_ALERTS -> R.layout.widget_card_fleet_alerts
            WidgetCardKind.FOOTER_STATUS -> R.layout.widget_card_footer_status
        }

        val rv = RemoteViews(context.packageName, layoutRes)
        when (kind) {
            WidgetCardKind.HERO_MARKET -> bindHeroMarket(rv, snap, isCompact, isWide)
            WidgetCardKind.NODE_SYNC_HEALTH -> bindNodeSyncHealth(rv, snap, isPaired, maskSensitive, isCompact, isWide, sizeProfile.widthDp)
            WidgetCardKind.WALLET_STAKING -> bindWalletStaking(rv, snap, isPaired, maskSensitive, isCompact, isWide)
            WidgetCardKind.NETWORK_PULSE -> bindNetworkPulse(rv, snap, isCompact, isWide)
            WidgetCardKind.FLEET_YIELD -> bindFleetYield(rv, snap, isPaired, maskSensitive, isCompact, isWide)
            WidgetCardKind.AUTO_FILL_STRATEGY -> bindAutoFillStrategy(rv, snap, isPaired, maskSensitive, isCompact, isWide)
            WidgetCardKind.HARVEST_QUEUE -> bindHarvestQueue(rv, snap, isPaired, maskSensitive, isCompact, isWide)
            WidgetCardKind.RPC_INDEXER -> bindRpcIndexer(rv, snap, isPaired, maskSensitive, isCompact, isWide)
            WidgetCardKind.PC_SAFETY -> bindPcSafety(rv, snap, isPaired, maskSensitive, isCompact, isWide)
            WidgetCardKind.FLEET_ALERTS -> bindFleetAlerts(rv, snap, isPaired, maskSensitive, isCompact, isWide)
            WidgetCardKind.FOOTER_STATUS -> bindFooterStatus(rv, snap, isPaired, maskSensitive, isCompact)
        }

        // Fill-in intent for ListView setPendingIntentTemplate (explicit MainActivity template)
        rv.setOnClickFillInIntent(R.id.widget_card_root, buildCardFillInIntent(kind, isPaired))

        return BuiltWidgetCardItem(
            kind = kind,
            itemId = kind.itemIdForTier(sizeProfile.widthTier),
            layoutResId = layoutRes,
            remoteViews = rv
        )
    }

    internal fun buildCardFillInIntent(kind: WidgetCardKind, isPaired: Boolean): Intent {
        return Intent().apply {
            when (kind) {
                WidgetCardKind.HERO_MARKET,
                WidgetCardKind.WALLET_STAKING -> {
                    putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_NAV_INDEX, 0)
                }
                WidgetCardKind.NETWORK_PULSE -> {
                    if (isPaired) {
                        putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_NAV_INDEX, 2)
                        putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_STAKE_SUBTAB, 1)
                    } else {
                        putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_NAV_INDEX, 6)
                    }
                }
                WidgetCardKind.NODE_SYNC_HEALTH,
                WidgetCardKind.FLEET_YIELD,
                WidgetCardKind.AUTO_FILL_STRATEGY,
                WidgetCardKind.HARVEST_QUEUE,
                WidgetCardKind.RPC_INDEXER,
                WidgetCardKind.PC_SAFETY,
                WidgetCardKind.FLEET_ALERTS,
                WidgetCardKind.FOOTER_STATUS -> {
                    if (isPaired) {
                        putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_NAV_INDEX, 2)
                        putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_STAKE_SUBTAB, 1)
                    } else {
                        putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_NAV_INDEX, 0)
                    }
                }
            }
        }
    }

    private fun bindHeroMarket(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        val priceText = if (snap.mlPriceUsd > 0.0) {
            String.format(Locale.US, "$%.4f", snap.mlPriceUsd)
        } else {
            "$--"
        }
        val changePrefix = if (snap.mlChange24hPct >= 0.0) "+" else ""
        val changeText = if (snap.mlPriceUsd > 0.0) {
            String.format(Locale.US, "%s%.2f%%", changePrefix, snap.mlChange24hPct)
        } else {
            "--%"
        }
        val (changeColor, changeBg) = when {
            snap.mlPriceUsd <= 0.0 -> Color.parseColor("#94A3B8") to R.drawable.widget_pill_slate
            snap.mlChange24hPct >= 0.0 -> Color.parseColor("#34D399") to R.drawable.widget_pill_emerald
            else -> Color.parseColor("#FF6B6B") to R.drawable.widget_pill_coral
        }
        val btcText = if (snap.btcPriceUsd > 0.0 && snap.mlPriceUsd > 0.0) {
            val mlPerBtc = snap.btcPriceUsd / snap.mlPriceUsd
            String.format(
                Locale.US,
                "BTC $%,.0f  •  1 ₿ ≈ %s ML",
                snap.btcPriceUsd,
                MintlayerAioWidgetProvider.formatCompactMl(mlPerBtc)
            )
        } else if (snap.btcPriceUsd > 0.0) {
            String.format(Locale.US, "BTC $%,.0f", snap.btcPriceUsd)
        } else {
            "Tap refresh to sync live prices"
        }

        views.setTextViewText(R.id.widget_ml_price, priceText)
        views.setTextViewText(R.id.widget_ml_change, changeText)
        views.setTextColor(R.id.widget_ml_change, changeColor)
        views.setInt(R.id.widget_ml_change, "setBackgroundResource", changeBg)
        views.setTextViewText(R.id.widget_btc_pair, btcText)

        // Responsive typography & secondary label adaptation
        views.setViewVisibility(R.id.widget_hero_pair_label, if (isCompact) View.GONE else View.VISIBLE)
        views.setTextViewTextSize(
            R.id.widget_ml_price,
            TypedValue.COMPLEX_UNIT_SP,
            when {
                isCompact -> 22f
                isWide -> 29f
                else -> 27f
            }
        )
        views.setTextViewTextSize(
            R.id.widget_ml_change,
            TypedValue.COMPLEX_UNIT_SP,
            if (isCompact) 11.5f else 13f
        )
        views.setTextViewTextSize(
            R.id.widget_btc_pair,
            TypedValue.COMPLEX_UNIT_SP,
            if (isCompact) 11.5f else 13f
        )
    }

    private fun bindNodeSyncHealth(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean,
        widthDp: Int
    ) {
        views.setTextViewText(
            R.id.widget_node_section_title,
            if (isCompact) "NODE" else "NODE & SYNC"
        )
        if (isPaired) {
            val (nodeLabel, nodeColor, nodePillBg) = if (snap.nodeDaemonReachable) {
                Triple("● NODE UP", Color.parseColor("#34D399"), R.drawable.widget_pill_emerald)
            } else {
                Triple("● NODE OFF", Color.parseColor("#FF6B6B"), R.drawable.widget_pill_coral)
            }
            val (rpcLabel, rpcColor, rpcPillBg) = when {
                !snap.walletDaemonReachable -> Triple("RPC OFF", Color.parseColor("#FF6B6B"), R.drawable.widget_pill_coral)
                snap.walletLocked -> Triple("LOCKED", Color.parseColor("#FBBF24"), R.drawable.widget_pill_amber)
                else -> Triple("RPC UP", Color.parseColor("#34D399"), R.drawable.widget_pill_emerald)
            }
            val cardBg = when {
                snap.nodeDaemonReachable && snap.walletDaemonReachable && !snap.walletLocked && !snap.isInitialBlockDownload ->
                    R.drawable.widget_card_accent_emerald
                snap.nodeDaemonReachable -> R.drawable.widget_card_accent_amber
                else -> R.drawable.widget_card_accent_coral
            }
            views.setInt(R.id.section_node_sync_health, "setBackgroundResource", cardBg)
            views.setTextViewText(R.id.widget_node_pill_primary, nodeLabel)
            views.setTextColor(R.id.widget_node_pill_primary, nodeColor)
            views.setInt(R.id.widget_node_pill_primary, "setBackgroundResource", nodePillBg)

            val hideSecondaryPill = widthDp < 185
            views.setViewVisibility(
                R.id.widget_node_pill_secondary,
                if (hideSecondaryPill) View.GONE else View.VISIBLE
            )
            views.setTextViewText(R.id.widget_node_pill_secondary, rpcLabel)
            views.setTextColor(R.id.widget_node_pill_secondary, rpcColor)
            views.setInt(R.id.widget_node_pill_secondary, "setBackgroundResource", rpcPillBg)

            val effectiveSyncPct = when {
                snap.syncProgressPct.isFinite() && snap.syncProgressPct > 0.0 -> snap.syncProgressPct.coerceIn(0.0, 100.0)
                snap.nodeDaemonReachable && snap.poolOpsStatus.equals("HEALTHY", ignoreCase = true) -> 100.0
                else -> 0.0
            }
            val syncInt = if (effectiveSyncPct.isFinite()) effectiveSyncPct.roundToInt().coerceIn(0, 100) else 0
            val warnSync = !snap.nodeDaemonReachable || snap.isInitialBlockDownload || syncInt < 99
            if (warnSync) {
                views.setViewVisibility(R.id.widget_sync_progress_bar, View.GONE)
                views.setViewVisibility(R.id.widget_sync_progress_bar_warn, View.VISIBLE)
                views.setProgressBar(R.id.widget_sync_progress_bar_warn, 100, syncInt, false)
            } else {
                views.setViewVisibility(R.id.widget_sync_progress_bar, View.VISIBLE)
                views.setViewVisibility(R.id.widget_sync_progress_bar_warn, View.GONE)
                views.setProgressBar(R.id.widget_sync_progress_bar, 100, syncInt, false)
            }

            val syncText = when {
                !snap.nodeDaemonReachable -> "OFF"
                effectiveSyncPct >= 99.95 -> "100%"
                effectiveSyncPct > 0.0 -> String.format(Locale.US, "%.1f%%", effectiveSyncPct)
                else -> snap.poolOpsStatus.ifBlank { "--%" }
            }
            views.setTextViewText(R.id.widget_sync_pct_text, syncText)
            views.setTextColor(
                R.id.widget_sync_pct_text,
                when {
                    !snap.nodeDaemonReachable -> Color.parseColor("#FF6B6B")
                    warnSync -> Color.parseColor("#FBBF24")
                    else -> Color.parseColor("#34D399")
                }
            )

            val heightTxt = if (snap.chainHeight > 0L) String.format(Locale.US, "#%,d", snap.chainHeight) else "#--"
            val ibdTag = if (snap.isInitialBlockDownload) " • IBD" else ""
            val rpcInlineTag = if (hideSecondaryPill) " • $rpcLabel" else ""
            views.setTextViewText(
                R.id.widget_node_meta,
                "Block $heightTxt • ${snap.peerCount}p • Up ${MintlayerAioWidgetProvider.formatUptime(snap.uptimeSeconds)}$rpcInlineTag$ibdTag"
            )
            val forkHeight = snap.coreConsensusForkHeight
            val liveForkRem = when {
                forkHeight > 0L && snap.chainHeight > 0L -> (forkHeight - snap.chainHeight).coerceAtLeast(0L)
                snap.coreForkBlocksRemaining >= 0L -> snap.coreForkBlocksRemaining
                else -> -1L
            }
            if (snap.coreCompatAlertCritical) {
                views.setViewVisibility(R.id.widget_node_core_pill, View.VISIBLE)
                val critText = if (maskSensitive) {
                    "⚠ Core Compatibility Alert"
                } else if (liveForkRem > 0L && forkHeight > 0L) {
                    "⚠ Core Upgrade Required • ${String.format(Locale.US, "%,d", liveForkRem)} blks to #${String.format(Locale.US, "%,d", forkHeight)}"
                } else {
                    "⚠ ${snap.coreCompatHeadline.ifBlank { "Core Upgrade Required" }}"
                }
                views.setTextViewText(R.id.widget_node_core_pill, critText)
                views.setTextColor(R.id.widget_node_core_pill, Color.parseColor("#FF6B6B"))
            } else if (forkHeight > 0L) {
                val verTag = snap.coreInstalledVersion.trim().let { v ->
                    if (v.isBlank()) "Core v1.5" else if (v.startsWith("v", ignoreCase = true)) "Core $v" else "Core v$v"
                }
                val coreText = when {
                    liveForkRem > 0L -> {
                        val days = (liveForkRem * 120.0) / 86_400.0
                        if (isCompact) {
                            "✓ $verTag • ${String.format(Locale.US, "%,d", liveForkRem)} blks (~${String.format(Locale.US, "%.0f", days)}d)"
                        } else {
                            "✓ $verTag Ready • ${String.format(Locale.US, "%,d", liveForkRem)} blks (~${String.format(Locale.US, "%.1f", days)}d) to #${String.format(Locale.US, "%,d", forkHeight)}"
                        }
                    }
                    else -> "✓ $verTag • #${String.format(Locale.US, "%,d", forkHeight)} Active"
                }
                views.setViewVisibility(R.id.widget_node_core_pill, View.VISIBLE)
                views.setTextViewText(R.id.widget_node_core_pill, coreText)
                views.setTextColor(R.id.widget_node_core_pill, Color.parseColor("#6EE7B7"))
            } else {
                views.setViewVisibility(R.id.widget_node_core_pill, View.GONE)
            }
        } else {
            val heightTxt = if (snap.chainHeight > 0L) String.format(Locale.US, "#%,d", snap.chainHeight) else "#--"
            views.setInt(R.id.section_node_sync_health, "setBackgroundResource", R.drawable.widget_card_accent_cyan)
            views.setTextViewText(R.id.widget_node_pill_primary, if (isCompact) "● LIVE" else "● MAINNET LIVE")
            views.setTextColor(R.id.widget_node_pill_primary, Color.parseColor("#38BDF8"))
            views.setInt(R.id.widget_node_pill_primary, "setBackgroundResource", R.drawable.widget_pill_cyan)
            views.setViewVisibility(R.id.widget_node_pill_secondary, View.GONE)

            views.setViewVisibility(R.id.widget_sync_progress_bar, View.VISIBLE)
            views.setViewVisibility(R.id.widget_sync_progress_bar_warn, View.GONE)
            views.setProgressBar(R.id.widget_sync_progress_bar, 100, if (snap.chainHeight > 0L) 100 else 65, false)
            views.setTextViewText(R.id.widget_sync_pct_text, "LIVE")
            views.setTextColor(R.id.widget_sync_pct_text, Color.parseColor("#38BDF8"))
            views.setTextViewText(
                R.id.widget_node_meta,
                "Tip $heightTxt • Mainnet API v2 Connected"
            )
            views.setViewVisibility(R.id.widget_node_core_pill, View.GONE)
        }

        views.setTextViewTextSize(R.id.widget_node_pill_primary, TypedValue.COMPLEX_UNIT_SP, if (isCompact) 10f else 11.5f)
        views.setTextViewTextSize(R.id.widget_node_pill_secondary, TypedValue.COMPLEX_UNIT_SP, if (isCompact) 10f else 11.5f)
        views.setTextViewTextSize(R.id.widget_sync_pct_text, TypedValue.COMPLEX_UNIT_SP, if (isCompact) 12.5f else if (isWide) 14.5f else 14f)
        views.setTextViewTextSize(R.id.widget_node_meta, TypedValue.COMPLEX_UNIT_SP, if (isCompact) 11.5f else 12.5f)
    }

    internal fun formatWalletUnbondingRowText(
        unbondingMl: Double,
        nextEtaLabel: String,
        nextBlocksRemaining: Long,
        activeCount: Int,
        isCompact: Boolean
    ): String {
        val unbStr = "${MintlayerAioWidgetProvider.formatCompactMl(unbondingMl)} ML"
        val cleanEta = nextEtaLabel.trim()
        if (cleanEta.isEmpty()) return "Unbonding: $unbStr"
        if (cleanEta.equals("Matured", ignoreCase = true)) return "Unbonding: $unbStr • Matured"
        val extraSuffix = if (activeCount > 1) " (+${activeCount - 1})" else ""
        return if (isCompact) {
            "Unbonding: $unbStr • $cleanEta$extraSuffix"
        } else if (activeCount <= 1 && nextBlocksRemaining > 0L && !cleanEta.startsWith("Mempool", ignoreCase = true)) {
            val blkUnit = if (nextBlocksRemaining == 1L) "blk" else "blks"
            "Unbonding: $unbStr • $cleanEta (${String.format(Locale.US, "%,d", nextBlocksRemaining)} $blkUnit)"
        } else {
            "Unbonding: $unbStr • $cleanEta$extraSuffix"
        }
    }

    private fun bindWalletStaking(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        val liqStr = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snap.walletLiquidMl)} ML"
        val stkStr = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snap.walletStakedMl)} ML"
        val rewStr = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snap.walletPendingRewardsMl)} ML"
        views.setTextViewText(R.id.widget_wallet_liquid_val, liqStr)
        views.setTextViewText(R.id.widget_wallet_staked_val, stkStr)
        views.setTextViewText(R.id.widget_wallet_rewards_val, rewStr)

        val (stakeBadge, stakeColor, stakePillBg) = when {
            maskSensitive -> Triple("PRIVATE", Color.parseColor("#CBD5E1"), R.drawable.widget_pill_slate)
            isPaired && snap.stakingActive -> Triple(
                if (isCompact) "● STAKING" else "● STAKING ACTIVE",
                Color.parseColor("#45F0A1"),
                R.drawable.widget_pill_emerald
            )
            snap.walletStakedMl > 0.0 -> Triple("● DELEGATED", Color.parseColor("#5CE1FF"), R.drawable.widget_pill_cyan)
            else -> Triple("STANDBY", Color.parseColor("#E2E8F0"), R.drawable.widget_pill_slate)
        }
        views.setTextViewText(R.id.widget_wallet_status_pill, stakeBadge)
        views.setTextColor(R.id.widget_wallet_status_pill, stakeColor)
        views.setInt(R.id.widget_wallet_status_pill, "setBackgroundResource", stakePillBg)

        if (!maskSensitive && snap.walletUnbondingMl > 0.01) {
            views.setViewVisibility(R.id.widget_wallet_unbonding_row, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_wallet_unbonding_row,
                formatWalletUnbondingRowText(
                    unbondingMl = snap.walletUnbondingMl,
                    nextEtaLabel = snap.walletUnbondingNextEtaLabel,
                    nextBlocksRemaining = snap.walletUnbondingNextBlocksRemaining,
                    activeCount = snap.walletUnbondingActiveCount,
                    isCompact = isCompact
                )
            )
        } else {
            views.setViewVisibility(R.id.widget_wallet_unbonding_row, View.GONE)
        }

        if (!isCompact) {
            val valSp = if (isWide) 16.5f else 15f
            views.setTextViewTextSize(R.id.widget_wallet_liquid_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_wallet_staked_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_wallet_rewards_val, TypedValue.COMPLEX_UNIT_SP, valSp)
        }
    }

    private fun bindNetworkPulse(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        val heightTxt = if (snap.chainHeight > 0L) String.format(Locale.US, "#%,d", snap.chainHeight) else "#--"
        views.setTextViewText(R.id.widget_pulse_height_val, heightTxt)
        if (snap.observedAvgBlockTimeSec > 0.0) {
            views.setTextViewText(
                R.id.widget_pulse_blocktime_val,
                String.format(Locale.US, "~%.0fs AVG", snap.observedAvgBlockTimeSec)
            )
            views.setTextViewText(R.id.widget_pulse_blocktime_lbl, "AVG BLOCK")
        } else {
            views.setTextViewText(R.id.widget_pulse_blocktime_val, "~${snap.targetBlockTimeSec}s")
            views.setTextViewText(R.id.widget_pulse_blocktime_lbl, "TARGET PACE")
        }
        if (snap.lastBlockTimestampMs > 0L) {
            views.setTextViewText(
                R.id.widget_pulse_age_pill,
                "● ${MintlayerAioWidgetProvider.formatRelativeAge(snap.lastBlockTimestampMs)}"
            )
            views.setTextColor(R.id.widget_pulse_age_pill, Color.parseColor("#34D399"))
            views.setInt(R.id.widget_pulse_age_pill, "setBackgroundResource", R.drawable.widget_pill_emerald)
        } else {
            views.setTextViewText(R.id.widget_pulse_age_pill, "AWAITING TIP")
            views.setTextColor(R.id.widget_pulse_age_pill, Color.parseColor("#94A3B8"))
            views.setInt(R.id.widget_pulse_age_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
        }
        if (!isCompact) {
            val valSp = if (isWide) 17.5f else 16f
            views.setTextViewTextSize(R.id.widget_pulse_height_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_pulse_blocktime_val, TypedValue.COMPLEX_UNIT_SP, valSp)
        }
    }

    private fun bindFleetYield(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        if (isPaired) {
            val poolsStr = if (maskSensitive) "••" else "${snap.activePoolsOperated}"
            val stakeStr = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snap.fleetTotalStakeMl)} ML"
            val dayStr = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snap.estDailyYieldMl)} ML"
            val moStr = if (maskSensitive) "•••• / MO" else "~${MintlayerAioWidgetProvider.formatCompactMl(snap.estMonthlyYieldMl)} / MO"
            views.setTextViewText(R.id.widget_fleet_pools_val, poolsStr)
            views.setTextViewText(R.id.widget_fleet_stake_val, stakeStr)
            views.setTextViewText(R.id.widget_fleet_daily_val, dayStr)
            views.setTextViewText(R.id.widget_fleet_monthly_pill, moStr)
            views.setTextColor(R.id.widget_fleet_monthly_pill, Color.parseColor("#34D399"))
            views.setInt(R.id.widget_fleet_monthly_pill, "setBackgroundResource", R.drawable.widget_pill_emerald)
            views.setTextViewText(R.id.widget_fleet_blocks_24h, if (maskSensitive) "24H ••" else "24H ${snap.blocks24h}")
            views.setTextViewText(R.id.widget_fleet_blocks_7d, if (maskSensitive) "7D ••" else "7D ${snap.blocks7d}")
            views.setTextViewText(R.id.widget_fleet_blocks_30d, if (maskSensitive) "30D ••" else "30D ${snap.blocks30d}")

            if (!maskSensitive) {
                val hasLuck = snap.expectedBlocks7d.isFinite() && snap.expectedBlocks7d >= 0.05
                val luckPct = if (hasLuck) ((snap.blocks7d.coerceAtLeast(0).toDouble() / snap.expectedBlocks7d) * 100.0).roundToInt() else -1
                val luckParts = buildList {
                    if (hasLuck) {
                        if (isCompact) add("Luck ${luckPct}%")
                        else add("Luck ${luckPct}% (${snap.blocks7d}/${String.format(Locale.US, "%.1f", snap.expectedBlocks7d)})")
                    }
                    when {
                        snap.lastBlockProducedHeight > 0L && snap.lastBlockProducedAtMs > 0L ->
                            if (isCompact) add("Last ${MintlayerAioWidgetProvider.formatRelativeAge(snap.lastBlockProducedAtMs)}")
                            else add("Last #${String.format(Locale.US, "%,d", snap.lastBlockProducedHeight)} (${MintlayerAioWidgetProvider.formatRelativeAge(snap.lastBlockProducedAtMs)})")
                        snap.lastBlockProducedHeight > 0L ->
                            add("Last #${String.format(Locale.US, "%,d", snap.lastBlockProducedHeight)}")
                        snap.lastBlockProducedAtMs > 0L ->
                            add("Last ${MintlayerAioWidgetProvider.formatRelativeAge(snap.lastBlockProducedAtMs)}")
                    }
                }
                if (luckParts.isNotEmpty()) {
                    views.setViewVisibility(R.id.widget_fleet_luck_meta, View.VISIBLE)
                    views.setTextViewText(R.id.widget_fleet_luck_meta, luckParts.joinToString(" • "))
                    val luckColor = when {
                        !hasLuck -> Color.parseColor("#94A3B8")
                        luckPct >= 90 -> Color.parseColor("#6EE7B7")
                        luckPct >= 60 -> Color.parseColor("#FBBF24")
                        else -> Color.parseColor("#FF6B6B")
                    }
                    views.setTextColor(R.id.widget_fleet_luck_meta, luckColor)
                } else {
                    views.setViewVisibility(R.id.widget_fleet_luck_meta, View.GONE)
                }

                val poEta = snap.poolOpsUnbondingNextEtaLabel.trim()
                if (poEta.isNotEmpty() && (snap.poolOpsUnbondingActiveCount > 0 || poEta.equals("Matured", ignoreCase = true))) {
                    val labelPrefix = snap.poolOpsUnbondingNextLabel.trim().takeIf { !isCompact && it.isNotBlank() }?.let { "$it • " }.orEmpty()
                    val extraSuffix = if (snap.poolOpsUnbondingActiveCount > 1) " (+${snap.poolOpsUnbondingActiveCount - 1})" else ""
                    val blkSuffix = if (!isCompact && snap.poolOpsUnbondingActiveCount <= 1 && snap.poolOpsUnbondingNextBlocksRemaining > 0L && !poEta.startsWith("Mempool", ignoreCase = true)) {
                        " (${String.format(Locale.US, "%,d", snap.poolOpsUnbondingNextBlocksRemaining)} blks)"
                    } else ""
                    val rowText = "Unbonding: $labelPrefix$poEta$blkSuffix$extraSuffix"
                    views.setViewVisibility(R.id.widget_fleet_unbonding_row, View.VISIBLE)
                    views.setTextViewText(R.id.widget_fleet_unbonding_row, rowText)
                    views.setTextColor(
                        R.id.widget_fleet_unbonding_row,
                        if (poEta.equals("Matured", ignoreCase = true)) Color.parseColor("#34D399") else Color.parseColor("#FBBF24")
                    )
                } else {
                    views.setViewVisibility(R.id.widget_fleet_unbonding_row, View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.widget_fleet_luck_meta, View.GONE)
                views.setViewVisibility(R.id.widget_fleet_unbonding_row, View.GONE)
            }
        } else {
            views.setTextViewText(R.id.widget_fleet_pools_val, "--")
            views.setTextViewText(R.id.widget_fleet_stake_val, "-- ML")
            views.setTextViewText(R.id.widget_fleet_daily_val, "-- ML")
            views.setTextViewText(R.id.widget_fleet_monthly_pill, "UNPAIRED")
            views.setTextColor(R.id.widget_fleet_monthly_pill, Color.parseColor("#CBD5E1"))
            views.setInt(R.id.widget_fleet_monthly_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            views.setTextViewText(R.id.widget_fleet_blocks_24h, "24H --")
            views.setTextViewText(R.id.widget_fleet_blocks_7d, "7D --")
            views.setTextViewText(R.id.widget_fleet_blocks_30d, "30D --")
            views.setViewVisibility(R.id.widget_fleet_luck_meta, View.GONE)
            views.setViewVisibility(R.id.widget_fleet_unbonding_row, View.GONE)
        }
        if (!isCompact) {
            val valSp = if (isWide) 17f else 15.5f
            views.setTextViewTextSize(R.id.widget_fleet_pools_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_fleet_stake_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_fleet_daily_val, TypedValue.COMPLEX_UNIT_SP, valSp)
        }
    }

    private fun bindAutoFillStrategy(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        if (!isPaired) {
            views.setTextViewText(R.id.widget_autofill_target_pill, "UNPAIRED")
            views.setTextColor(R.id.widget_autofill_target_pill, Color.parseColor("#CBD5E1"))
            views.setInt(R.id.widget_autofill_target_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            views.setProgressBar(R.id.widget_autofill_progress_bar, 100, 0, false)
            views.setTextViewText(R.id.widget_autofill_out_val, "-- ML")
            views.setTextViewText(R.id.widget_autofill_lock_val, "-- ML")
            views.setTextViewText(R.id.widget_autofill_in_val, "-- ML")
            views.setViewVisibility(R.id.widget_autofill_meta, View.GONE)
            return
        }

        if (maskSensitive) {
            views.setTextViewText(R.id.widget_autofill_target_pill, "PRIVATE")
            views.setTextColor(R.id.widget_autofill_target_pill, Color.parseColor("#94A3B8"))
            views.setInt(R.id.widget_autofill_target_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            views.setProgressBar(R.id.widget_autofill_progress_bar, 100, 0, false)
            views.setTextViewText(R.id.widget_autofill_out_val, "••••")
            views.setTextViewText(R.id.widget_autofill_lock_val, "••••")
            views.setTextViewText(R.id.widget_autofill_in_val, "••••")
            views.setViewVisibility(R.id.widget_autofill_meta, View.GONE)
            return
        }

        val mode = snap.rewardStrategyMode.trim().lowercase(Locale.US)
        val phase = snap.autoFillPhase.trim().lowercase(Locale.US)
        val targetCapPct = snap.autoFillTargetSaturationPct.takeIf { it.isFinite() && it > 0.0 } ?: 100.0
        val curSatPct = snap.autoFillActivePoolSaturationPct.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0

        val progressPct = when {
            mode == "auto_fill_pools" && phase == "filling_pool" ->
                ((curSatPct / targetCapPct) * 100.0).roundToInt().coerceIn(0, 100)
            mode == "auto_fill_pools" && phase == "saturated_at_cap" -> 100
            mode == "auto_fill_pools" || mode == "hold_and_accumulate" ->
                snap.autoFillNextPoolProgressPct.takeIf { it.isFinite() }?.roundToInt()?.coerceIn(0, 100) ?: 0
            else -> 0
        }
        views.setProgressBar(R.id.widget_autofill_progress_bar, 100, progressPct, false)

        val (pillText, pillColor, pillBg) = when {
            mode == "auto_fill_pools" && phase == "filling_pool" -> {
                val lbl = snap.autoFillActivePoolLabel.trim()
                val satStr = com.example.ui.components.formatPoolOpsSaturationPct(curSatPct)
                val text = when {
                    lbl.isNotEmpty() && !isCompact -> "${lbl.uppercase(Locale.US)} • $satStr"
                    lbl.isNotEmpty() -> "$satStr / ${targetCapPct.roundToInt()}%"
                    else -> "FILLING $satStr"
                }
                Triple(text, Color.parseColor("#E9D5FF"), R.drawable.widget_pill_violet)
            }
            mode == "auto_fill_pools" && phase == "saturated_at_cap" ->
                Triple("CAP ${targetCapPct.roundToInt()}% FULL", Color.parseColor("#34D399"), R.drawable.widget_pill_emerald)
            mode == "auto_fill_pools" || mode == "hold_and_accumulate" ->
                Triple(
                    if (isCompact) "NEXT #${snap.autoFillNextPoolNumber}" else "NEXT #${snap.autoFillNextPoolNumber} • ${progressPct}%",
                    Color.parseColor("#34D399"),
                    R.drawable.widget_pill_emerald
                )
            mode == "sweep_to_wallet" ->
                Triple("SWEEP MODE", Color.parseColor("#7DD3FC"), R.drawable.widget_pill_cyan)
            else ->
                Triple("STANDBY", Color.parseColor("#CBD5E1"), R.drawable.widget_pill_slate)
        }
        views.setTextViewText(R.id.widget_autofill_target_pill, pillText)
        views.setTextColor(R.id.widget_autofill_target_pill, pillColor)
        views.setInt(R.id.widget_autofill_target_pill, "setBackgroundResource", pillBg)

        views.setTextViewText(
            R.id.widget_autofill_out_val,
            "${MintlayerAioWidgetProvider.formatCompactMl(snap.autoFillHarvestedOutMl)} ML"
        )
        views.setTextViewText(
            R.id.widget_autofill_lock_val,
            "${MintlayerAioWidgetProvider.formatCompactMl(snap.autoFillMaturingHarvestMl)} ML"
        )
        views.setTextViewText(
            R.id.widget_autofill_in_val,
            "${MintlayerAioWidgetProvider.formatCompactMl(snap.autoFillTotalStakedMl)} ML"
        )

        val metaParts = buildList {
            if (mode == "auto_fill_pools" && phase == "filling_pool" && snap.autoFillRemainingToTargetMl > 0.5) {
                add("Rem ~${MintlayerAioWidgetProvider.formatCompactMl(snap.autoFillRemainingToTargetMl)} ML")
            }
            if (!isCompact && snap.autoFillStagingSpendableMl > 0.0) {
                add("Stg ${MintlayerAioWidgetProvider.formatCompactMl(snap.autoFillStagingSpendableMl)} ML")
            }
            if (snap.autoFillLastStakedAtMs > 0L) {
                add("In ${MintlayerAioWidgetProvider.formatRelativeAge(snap.autoFillLastStakedAtMs)}")
            } else if (snap.autoFillLastHarvestOutAtMs > 0L) {
                add("Out ${MintlayerAioWidgetProvider.formatRelativeAge(snap.autoFillLastHarvestOutAtMs)}")
            }
        }
        if (metaParts.isNotEmpty()) {
            views.setViewVisibility(R.id.widget_autofill_meta, View.VISIBLE)
            views.setTextViewText(R.id.widget_autofill_meta, metaParts.joinToString(" • "))
            views.setTextColor(R.id.widget_autofill_meta, Color.parseColor("#DDD6FE"))
        } else {
            views.setViewVisibility(R.id.widget_autofill_meta, View.GONE)
        }

        if (!isCompact) {
            val valSp = if (isWide) 16.5f else 15f
            views.setTextViewTextSize(R.id.widget_autofill_out_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_autofill_lock_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_autofill_in_val, TypedValue.COMPLEX_UNIT_SP, valSp)
        }
    }

    private fun bindHarvestQueue(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        if (isPaired) {
            val harvTot = if (maskSensitive) "••••" else "${MintlayerAioWidgetProvider.formatCompactMl(snap.totalAutoHarvestedMl)} ML"
            val queueTxt = when {
                maskSensitive -> "••"
                snap.harvestCooldownCount > 0 -> "${snap.harvestEligibleCount} (${snap.harvestCooldownCount}cd)"
                else -> "${snap.harvestEligibleCount}"
            }
            views.setTextViewText(R.id.widget_harvest_queue_val, queueTxt)
            views.setTextViewText(
                R.id.widget_harvest_batch_val,
                if (maskSensitive) "•• / ••" else "${snap.harvestNextBatchCount} / ${snap.harvestMaxPerTick}"
            )
            views.setTextViewText(R.id.widget_harvest_total_val, harvTot)
            if (maskSensitive) {
                views.setTextViewText(R.id.widget_harvest_last_pill, "PRIVATE")
                views.setTextColor(R.id.widget_harvest_last_pill, Color.parseColor("#94A3B8"))
                views.setInt(R.id.widget_harvest_last_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            } else if (snap.lastHarvestAtMs > 0L) {
                views.setTextViewText(
                    R.id.widget_harvest_last_pill,
                    "LAST ${MintlayerAioWidgetProvider.formatRelativeAge(snap.lastHarvestAtMs).uppercase(Locale.US)}"
                )
                views.setTextColor(R.id.widget_harvest_last_pill, Color.parseColor("#FBBF24"))
                views.setInt(R.id.widget_harvest_last_pill, "setBackgroundResource", R.drawable.widget_pill_amber)
            } else {
                views.setTextViewText(R.id.widget_harvest_last_pill, "ARMED")
                views.setTextColor(R.id.widget_harvest_last_pill, Color.parseColor("#34D399"))
                views.setInt(R.id.widget_harvest_last_pill, "setBackgroundResource", R.drawable.widget_pill_emerald)
            }
            if (!maskSensitive && (snap.nextAutopilotSyncAtMs > 0L || snap.harvestRemainingAfterNextBatch > 0)) {
                val nowMs = System.currentTimeMillis()
                val parts = buildList {
                    if (snap.nextAutopilotSyncAtMs > 0L) {
                        val remSec = ((snap.nextAutopilotSyncAtMs - nowMs) / 1000L).coerceAtLeast(0L)
                        val syncText = when {
                            remSec == 0L -> "Next check due"
                            remSec < 60L -> "Next check ~${remSec}s"
                            else -> "Next check ~${remSec / 60L}m"
                        }
                        add(syncText)
                    }
                    if (snap.harvestRemainingAfterNextBatch > 0) {
                        add("+${snap.harvestRemainingAfterNextBatch} after batch")
                    }
                }
                views.setViewVisibility(R.id.widget_harvest_autopilot_meta, View.VISIBLE)
                views.setTextViewText(R.id.widget_harvest_autopilot_meta, parts.joinToString(" • "))
                views.setTextColor(R.id.widget_harvest_autopilot_meta, Color.parseColor("#6EE7B7"))
            } else {
                views.setViewVisibility(R.id.widget_harvest_autopilot_meta, View.GONE)
            }
        } else {
            views.setTextViewText(R.id.widget_harvest_queue_val, "--")
            views.setTextViewText(R.id.widget_harvest_batch_val, "0 / ${snap.harvestMaxPerTick}")
            views.setTextViewText(R.id.widget_harvest_total_val, "-- ML")
            views.setTextViewText(R.id.widget_harvest_last_pill, "STANDBY")
            views.setTextColor(R.id.widget_harvest_last_pill, Color.parseColor("#CBD5E1"))
            views.setInt(R.id.widget_harvest_last_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            views.setViewVisibility(R.id.widget_harvest_autopilot_meta, View.GONE)
        }
        if (!isCompact) {
            val valSp = if (isWide) 17f else 15.5f
            views.setTextViewTextSize(R.id.widget_harvest_queue_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_harvest_batch_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_harvest_total_val, TypedValue.COMPLEX_UNIT_SP, valSp)
        }
    }

    private fun bindRpcIndexer(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        if (isPaired) {
            val latStr = if (snap.walletRpcLastLatencyMs >= 0L) "${snap.walletRpcLastLatencyMs}ms" else "--ms"
            views.setTextViewText(R.id.widget_rpc_ms_val, latStr)
            if (snap.walletRpcAvgLatencyMs >= 0L) {
                views.setTextViewText(R.id.widget_rpc_avg_pill, "AVG ${snap.walletRpcAvgLatencyMs}ms")
                views.setTextColor(R.id.widget_rpc_avg_pill, Color.parseColor("#7DD3FC"))
                views.setInt(R.id.widget_rpc_avg_pill, "setBackgroundResource", R.drawable.widget_pill_cyan)
            } else {
                views.setTextViewText(R.id.widget_rpc_avg_pill, "120s CACHE")
                views.setTextColor(R.id.widget_rpc_avg_pill, Color.parseColor("#94A3B8"))
                views.setInt(R.id.widget_rpc_avg_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            }
            val totalPools = maxOf(snap.indexerTotalPools, snap.indexerFreshPools + snap.indexerStalePools)
            views.setTextViewText(
                R.id.widget_rpc_cache_val,
                if (maskSensitive) "••/••" else "${snap.indexerFreshPools}/$totalPools"
            )
            views.setTextColor(
                R.id.widget_rpc_cache_val,
                if (snap.indexerStalePools > 0) Color.parseColor("#FBBF24") else Color.parseColor("#34D399")
            )
            val totalErr = snap.walletRpcErrorCount + snap.indexerErrorCount
            views.setTextViewText(R.id.widget_rpc_err_val, "${snap.indexer429Count} / $totalErr")
            views.setTextColor(
                R.id.widget_rpc_err_val,
                when {
                    totalErr > 0 -> Color.parseColor("#FF6B6B")
                    snap.indexer429Count > 0 -> Color.parseColor("#FBBF24")
                    else -> Color.parseColor("#F8FAFC")
                }
            )
        } else {
            views.setTextViewText(R.id.widget_rpc_ms_val, "--ms")
            views.setTextViewText(R.id.widget_rpc_cache_val, "--")
            views.setTextColor(R.id.widget_rpc_cache_val, Color.parseColor("#CBD5E1"))
            views.setTextViewText(R.id.widget_rpc_err_val, "0 / 0")
            views.setTextColor(R.id.widget_rpc_err_val, Color.parseColor("#CBD5E1"))
            views.setTextViewText(R.id.widget_rpc_avg_pill, "UNPAIRED")
            views.setTextColor(R.id.widget_rpc_avg_pill, Color.parseColor("#CBD5E1"))
            views.setInt(R.id.widget_rpc_avg_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
        }
        if (!isCompact) {
            val valSp = if (isWide) 17f else 15.5f
            views.setTextViewTextSize(R.id.widget_rpc_ms_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_rpc_cache_val, TypedValue.COMPLEX_UNIT_SP, valSp)
            views.setTextViewTextSize(R.id.widget_rpc_err_val, TypedValue.COMPLEX_UNIT_SP, valSp)
        }
    }

    private fun bindPcSafety(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        if (isPaired && snap.pcSafetyTier.isNotBlank()) {
            val tierLabel = MintlayerAioWidgetProvider.formatTierBadge(snap.pcSafetyTier)
            val capStr = if (snap.pcSafetyMaxSafePools > 0) {
                "${snap.pcSafetyActivePools} / ${snap.pcSafetyMaxSafePools}"
            } else {
                "${snap.pcSafetyActivePools} POOLS"
            }
            val isCritical = snap.pcSafetyRamBlocked || snap.pcSafetyDiskBrakeActive
            val isWarn = !isCritical && snap.pcSafetyRamUsedPct >= snap.pcSafetyRamGatePct - 8.0
            val cardBg = when {
                isCritical -> R.drawable.widget_card_accent_coral
                isWarn -> R.drawable.widget_card_accent_amber
                else -> R.drawable.widget_card_accent_blue
            }
            views.setInt(R.id.section_pc_safety, "setBackgroundResource", cardBg)

            val (tierColor, tierBg) = when {
                isCritical -> Color.parseColor("#FF6B6B") to R.drawable.widget_pill_coral
                isWarn -> Color.parseColor("#FBBF24") to R.drawable.widget_pill_amber
                else -> Color.parseColor("#38BDF8") to R.drawable.widget_pill_cyan
            }
            views.setTextViewText(R.id.widget_safety_tier_pill, tierLabel)
            views.setTextColor(R.id.widget_safety_tier_pill, tierColor)
            views.setInt(R.id.widget_safety_tier_pill, "setBackgroundResource", tierBg)

            val nearCap = snap.pcSafetyMaxSafePools > 0 &&
                snap.pcSafetyActivePools.toDouble() / snap.pcSafetyMaxSafePools.toDouble() >= 0.85
            val capBadge = when {
                maskSensitive -> "•• / •• POOLS"
                snap.pcSafetyMaxSafePools > 0 -> "$capStr POOLS"
                else -> capStr
            }
            views.setTextViewText(R.id.widget_safety_cap_pill, capBadge)
            views.setTextColor(
                R.id.widget_safety_cap_pill,
                if (nearCap) Color.parseColor("#FBBF24") else Color.parseColor("#34D399")
            )
            views.setInt(
                R.id.widget_safety_cap_pill,
                "setBackgroundResource",
                if (nearCap) R.drawable.widget_pill_amber else R.drawable.widget_pill_emerald
            )

            val ramPctInt = if (snap.pcSafetyRamUsedPct.isFinite()) snap.pcSafetyRamUsedPct.roundToInt().coerceIn(0, 100) else 0
            when {
                isCritical -> {
                    views.setViewVisibility(R.id.widget_ram_progress, View.GONE)
                    views.setViewVisibility(R.id.widget_ram_progress_warn, View.GONE)
                    views.setViewVisibility(R.id.widget_ram_progress_crit, View.VISIBLE)
                    views.setProgressBar(R.id.widget_ram_progress_crit, 100, ramPctInt, false)
                }
                isWarn -> {
                    views.setViewVisibility(R.id.widget_ram_progress, View.GONE)
                    views.setViewVisibility(R.id.widget_ram_progress_warn, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_ram_progress_crit, View.GONE)
                    views.setProgressBar(R.id.widget_ram_progress_warn, 100, ramPctInt, false)
                }
                else -> {
                    views.setViewVisibility(R.id.widget_ram_progress, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_ram_progress_warn, View.GONE)
                    views.setViewVisibility(R.id.widget_ram_progress_crit, View.GONE)
                    views.setProgressBar(R.id.widget_ram_progress, 100, ramPctInt, false)
                }
            }

            val ramText = if (snap.pcSafetyRamBlocked) {
                String.format(Locale.US, "RAM %.0f%% BRAKE!", snap.pcSafetyRamUsedPct)
            } else {
                String.format(Locale.US, "RAM %.0f%% / %.0f%%", snap.pcSafetyRamUsedPct, snap.pcSafetyRamGatePct)
            }
            views.setTextViewText(R.id.widget_safety_ram_badge, ramText)
            views.setTextColor(
                R.id.widget_safety_ram_badge,
                when {
                    snap.pcSafetyRamBlocked -> Color.parseColor("#FF6B6B")
                    isWarn -> Color.parseColor("#FBBF24")
                    else -> Color.parseColor("#E2E8F0")
                }
            )

            val ssdText = if (snap.pcSafetyDiskBrakeActive) {
                String.format(Locale.US, "SSD %.0f GB BRAKE!", snap.pcSafetySsdFreeGb)
            } else {
                String.format(Locale.US, "SSD %.0f GB", snap.pcSafetySsdFreeGb)
            }
            views.setTextViewText(R.id.widget_safety_ssd_badge, ssdText)
            views.setTextColor(
                R.id.widget_safety_ssd_badge,
                if (snap.pcSafetyDiskBrakeActive) Color.parseColor("#FF6B6B") else Color.parseColor("#6EE7B7")
            )
        } else {
            views.setInt(R.id.section_pc_safety, "setBackgroundResource", R.drawable.widget_card_accent_blue)
            views.setTextViewText(R.id.widget_safety_tier_pill, "STANDBY")
            views.setTextColor(R.id.widget_safety_tier_pill, Color.parseColor("#94A3B8"))
            views.setInt(R.id.widget_safety_tier_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            views.setTextViewText(R.id.widget_safety_cap_pill, "-- / --")
            views.setTextColor(R.id.widget_safety_cap_pill, Color.parseColor("#94A3B8"))
            views.setInt(R.id.widget_safety_cap_pill, "setBackgroundResource", R.drawable.widget_pill_slate)
            views.setViewVisibility(R.id.widget_ram_progress, View.VISIBLE)
            views.setViewVisibility(R.id.widget_ram_progress_warn, View.GONE)
            views.setViewVisibility(R.id.widget_ram_progress_crit, View.GONE)
            views.setProgressBar(R.id.widget_ram_progress, 100, 0, false)
            views.setTextViewText(R.id.widget_safety_ram_badge, "RAM --% / 90%")
            views.setTextColor(R.id.widget_safety_ram_badge, Color.parseColor("#CBD5E1"))
            views.setTextViewText(R.id.widget_safety_ssd_badge, "SSD -- GB")
            views.setTextColor(R.id.widget_safety_ssd_badge, Color.parseColor("#CBD5E1"))
        }
        if (!isCompact) {
            val badgeSp = if (isWide) 12.5f else 11.5f
            views.setTextViewTextSize(R.id.widget_safety_ram_badge, TypedValue.COMPLEX_UNIT_SP, badgeSp)
            views.setTextViewTextSize(R.id.widget_safety_ssd_badge, TypedValue.COMPLEX_UNIT_SP, badgeSp)
        }
    }

    private fun bindFleetAlerts(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean,
        isWide: Boolean
    ) {
        if (!isPaired) {
            views.setInt(R.id.section_fleet_alerts, "setBackgroundResource", R.drawable.widget_banner_neutral_bg)
            views.setTextViewText(R.id.widget_alerts_line1, "○ PoolOps Companion Unpaired")
            views.setTextColor(R.id.widget_alerts_line1, Color.parseColor("#CBD5E1"))
            views.setTextViewText(R.id.widget_alerts_line2, "Tap widget to pair ML-PoolOps Desktop")
        } else if (snap.anomalyCount <= 0 && snap.coreCompatAlertCritical) {
            views.setInt(R.id.section_fleet_alerts, "setBackgroundResource", R.drawable.widget_banner_critical_bg)
            views.setTextViewText(R.id.widget_alerts_line1, "⚠ Core Compatibility Alert")
            views.setTextColor(R.id.widget_alerts_line1, Color.parseColor("#FF6B6B"))
            views.setTextViewText(
                R.id.widget_alerts_line2,
                if (maskSensitive) {
                    "Unlock Mintlayer AIO to inspect"
                } else {
                    snap.coreCompatHeadline
                        .ifBlank { snap.coreCompatStatus.replace('_', ' ') }
                        .ifBlank { "Open Mintlayer AIO to inspect" }
                }
            )
        } else if (snap.anomalyCount <= 0) {
            views.setInt(R.id.section_fleet_alerts, "setBackgroundResource", R.drawable.widget_banner_nominal_bg)
            views.setTextViewText(R.id.widget_alerts_line1, "● All Systems Nominal")
            views.setTextColor(R.id.widget_alerts_line1, Color.parseColor("#34D399"))
            views.setTextViewText(
                R.id.widget_alerts_line2,
                if (maskSensitive) "Protected while Privacy / App Lock is active" else "No stalled rewards, sync drift, or RPC errors"
            )
        } else if (maskSensitive) {
            val isCrit = snap.anomalyCriticalCount > 0
            views.setInt(
                R.id.section_fleet_alerts,
                "setBackgroundResource",
                if (isCrit) R.drawable.widget_banner_critical_bg else R.drawable.widget_banner_warn_bg
            )
            views.setTextViewText(R.id.widget_alerts_line1, "⚠ Fleet Alert Active")
            views.setTextColor(
                R.id.widget_alerts_line1,
                if (isCrit) Color.parseColor("#FF6B6B") else Color.parseColor("#FBBF24")
            )
            views.setTextViewText(R.id.widget_alerts_line2, "Unlock Mintlayer AIO to inspect")
        } else if (snap.anomalyCriticalCount > 0) {
            views.setInt(R.id.section_fleet_alerts, "setBackgroundResource", R.drawable.widget_banner_critical_bg)
            val critTag = " (${snap.anomalyCriticalCount} crit)"
            views.setTextViewText(
                R.id.widget_alerts_line1,
                "⚠ ${snap.anomalyCount} Fleet Alert${if (snap.anomalyCount == 1) "" else "s"}$critTag"
            )
            views.setTextColor(R.id.widget_alerts_line1, Color.parseColor("#FF6B6B"))
            views.setTextViewText(
                R.id.widget_alerts_line2,
                snap.topAnomalyTitle.ifBlank { snap.topAnomalyDetail }.ifBlank { "Open Mintlayer AIO to inspect" }
            )
        } else {
            views.setInt(R.id.section_fleet_alerts, "setBackgroundResource", R.drawable.widget_banner_warn_bg)
            views.setTextViewText(
                R.id.widget_alerts_line1,
                "⚠ ${snap.anomalyCount} Fleet Alert${if (snap.anomalyCount == 1) "" else "s"}"
            )
            views.setTextColor(R.id.widget_alerts_line1, Color.parseColor("#FBBF24"))
            views.setTextViewText(
                R.id.widget_alerts_line2,
                snap.topAnomalyTitle.ifBlank { snap.topAnomalyDetail }.ifBlank { "Open Mintlayer AIO to inspect" }
            )
        }

        views.setTextViewTextSize(
            R.id.widget_alerts_line1,
            TypedValue.COMPLEX_UNIT_SP,
            if (isCompact) 13f else if (isWide) 14.5f else 14f
        )
        views.setTextViewTextSize(
            R.id.widget_alerts_line2,
            TypedValue.COMPLEX_UNIT_SP,
            if (isCompact) 11.5f else 12.5f
        )
    }

    private fun bindFooterStatus(
        views: RemoteViews,
        snap: MintlayerWidgetSnapshot,
        isPaired: Boolean,
        maskSensitive: Boolean,
        isCompact: Boolean
    ) {
        val timeLabel = if (snap.updatedAtMs > 0L) {
            SimpleDateFormat("HH:mm", Locale.US).format(Date(snap.updatedAtMs))
        } else {
            ""
        }
        val footerText = if (isPaired) {
            val label = if (maskSensitive) "PoolOps" else snap.poolOpsLabel.ifBlank { "PoolOps" }
            "$label: ${snap.poolOpsStatus}" + if (timeLabel.isNotBlank()) "  •  $timeLabel" else ""
        } else if (timeLabel.isNotBlank()) {
            "Mintlayer Mainnet  •  Updated $timeLabel"
        } else {
            "Mintlayer Mainnet  •  Tap to open"
        }
        val footerColor = when {
            snap.poolOpsStatus.equals("HEALTHY", ignoreCase = true) -> Color.parseColor("#45F0A1")
            snap.poolOpsStatus.contains("PAUSED", ignoreCase = true) ||
                snap.poolOpsStatus.equals("OFFLINE", ignoreCase = true) -> Color.parseColor("#FF7A7A")
            isPaired -> Color.parseColor("#FCD34D")
            else -> Color.parseColor("#CBD5E1")
        }
        views.setTextViewText(R.id.widget_poolops_status, footerText)
        views.setTextColor(R.id.widget_poolops_status, footerColor)
        views.setTextViewTextSize(
            R.id.widget_poolops_status,
            TypedValue.COMPLEX_UNIT_SP,
            if (isCompact) 11f else 12f
        )
    }
}
