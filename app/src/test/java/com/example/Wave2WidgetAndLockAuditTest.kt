package com.example

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppPrivacyAndLockStore
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.HdChainType
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PendingSpentChain
import com.example.wallet.SpendableUtxoInputSpec
import com.example.widget.MintlayerAioWidgetProvider
import com.example.widget.MintlayerAioWidgetStore
import com.example.widget.MintlayerPoolOpsWidgetProvider
import com.example.widget.MintlayerWidgetCardBuilder
import com.example.widget.MintlayerWidgetConfig
import com.example.widget.MintlayerWidgetConfigActivity
import com.example.widget.MintlayerWidgetConfigStore
import com.example.widget.MintlayerWidgetRemoteViewsFactory
import com.example.widget.MintlayerWidgetSnapshot
import com.example.widget.WidgetCardKind
import com.example.widget.WidgetPreset
import com.example.widget.WidgetSizeProfile
import com.example.widget.WidgetWidthTier
import com.example.widget.validateOwnedWidgetProvider
import java.math.BigInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Wave 2 Mainnet-Readiness Security Regression Suite covering:
 *  - AIO P1-12: Home-screen widget & MintlayerWidgetConfigActivity App Lock redaction,
 *               BiometricPrompt lock gate, screenshot allowance, and AppWidgetManager ownership verification
 *  - AIO P1-5:  ViewModel App Lock prompt-background bypass defense
 *  - AIO P1-4:  ViewModel local PendingSpentUtxoTracker immediate snapshot eviction (BTC RBF & ML mempool)
 *  - AIO P1-1:  ViewModel watch-only sync (no silent seed decrypt) & CryptoObject delegation
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Wave2WidgetAndLockAuditTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
        MintlayerWidgetConfigActivity.providerLookupOverrideForTest = null
        InAppAuthPromptGuard.resetForTests()
    }

    @After
    fun tearDown() {
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
        MintlayerWidgetConfigActivity.providerLookupOverrideForTest = null
        InAppAuthPromptGuard.resetForTests()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun sampleSensitiveSnapshot(): MintlayerWidgetSnapshot = MintlayerWidgetSnapshot(
        mlPriceUsd = 0.0521,
        mlChange24hPct = 3.12,
        btcPriceUsd = 97_200.0,
        poolOpsLabel = "Secret Basement Staker",
        poolOpsStatus = "HEALTHY",
        updatedAtMs = 1_796_400_000_000L,
        nodeDaemonReachable = true,
        walletDaemonReachable = true,
        syncProgressPct = 100.0,
        peerCount = 16,
        uptimeSeconds = 86_400L,
        walletLiquidMl = 14_250.0,
        walletStakedMl = 160_000.0,
        walletUnbondingMl = 40_000.0,
        walletPendingRewardsMl = 88.5,
        stakingActive = true,
        activePoolsOperated = 14,
        chainHeight = 745_100L,
        observedAvgBlockTimeSec = 119.0,
        fleetTotalPledgeMl = 560_000.0,
        fleetTotalDelegatedMl = 3_100_000.0,
        fleetTotalStakeMl = 3_660_000.0,
        blocks24h = 6,
        blocks7d = 41,
        blocks30d = 168,
        estDailyYieldMl = 105.0,
        estMonthlyYieldMl = 3_150.0,
        harvestEligibleCount = 4,
        harvestNextBatchCount = 4,
        harvestMaxPerTick = 5,
        harvestCooldownCount = 1,
        lastHarvestAtMs = System.currentTimeMillis() - 300_000L,
        totalAutoHarvestedMl = 2_450.0,
        rewardStrategyMode = "auto_fill_pools",
        autoFillPhase = "filling_pool",
        autoFillPoolSelection = "lowest_saturation",
        autoFillTargetSaturationPct = 100.0,
        autoFillActivePoolLabel = "Secret Pool #05",
        autoFillActivePoolSaturationPct = 82.4,
        autoFillRemainingToTargetMl = 105_600.0,
        autoFillTotalStakedMl = 14_500.0,
        autoFillLastStakedAtMs = System.currentTimeMillis() - 600_000L,
        autoFillHarvestedOutMl = 18_200.0,
        autoFillLastHarvestOutAtMs = System.currentTimeMillis() - 240_000L,
        autoFillMaturingHarvestMl = 2_500.0,
        autoFillNextMaturingBlocks = 4_100L,
        autoFillStagingSpendableMl = 1_200.0,
        walletRpcLastLatencyMs = 17L,
        walletRpcAvgLatencyMs = 21L,
        indexerFreshPools = 14,
        indexerStalePools = 0,
        indexerTotalPools = 14,
        indexer429Count = 0,
        pcSafetyTier = "balanced",
        pcSafetyActivePools = 14,
        pcSafetyMaxSafePools = 48,
        pcSafetyRamUsedPct = 52.0,
        pcSafetyRamGatePct = 90.0,
        pcSafetySsdFreeGb = 190.0,
        anomalyCount = 3,
        anomalyCriticalCount = 1,
        topAnomalyTitle = "Pool mpool1secret99 stalled harvest",
        topAnomalyDetail = "40,000 ML pledge unbonding on host 192.168.1.50"
    )

    // -------------------------------------------------------------------------
    // P1-12: Home-Screen Widget Redaction Under App Lock Alone
    // -------------------------------------------------------------------------

    @Test
    fun p1_12_widgets_redactAllFinancialOperationalAndAnomalyDetailsWhenAppLockEnabled() {
        val parent = FrameLayout(ctx)
        val widgetId = 901
        MintlayerWidgetConfigStore.save(ctx, widgetId, MintlayerWidgetConfig.forPreset(WidgetPreset.CUSTOM))

        // Hide Balances OFF, App Lock ON -> MUST still redact every scrollable card across ALL width tiers!
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, true)
        assertTrue(MintlayerAioWidgetProvider.isSensitiveWidgetDataMasked(ctx))

        val snap = sampleSensitiveSnapshot()
        val tiers = listOf(
            WidgetSizeProfile.fromDimensions(160, 140), // COMPACT
            WidgetSizeProfile.fromDimensions(260, 300), // STANDARD
            WidgetSizeProfile.fromDimensions(380, 540)  // WIDE
        )
        for (isPoolOpsLayout in listOf(false, true)) {
            for (profile in tiers) {
                val rv = MintlayerAioWidgetProvider.buildRemoteViews(
                    context = ctx,
                    appWidgetId = widgetId,
                    snap = snap,
                    isPoolOpsLayout = isPoolOpsLayout,
                    sizeProfile = profile
                )
                val shell = rv.apply(ctx, parent)
                assertNotNull("Widget shell must host scrollable ListView", shell.findViewById<ListView>(R.id.widget_cards_list))

                val cardsByKind = MintlayerWidgetCardBuilder.buildCardItems(
                    context = ctx,
                    appWidgetId = widgetId,
                    snap = snap,
                    isPoolOpsLayout = isPoolOpsLayout,
                    sizeProfile = profile
                ).associate { it.kind to it.remoteViews.apply(ctx, parent) }

                val expectedCount = if (isPoolOpsLayout) 10 else 11
                assertEquals("All enabled sections must be emitted in scrollable ListView", expectedCount, cardsByKind.size)

                // Wallet balances, staking badge, and unbonding state must be redacted
                val wallet = cardsByKind.getValue(WidgetCardKind.WALLET_STAKING)
                assertEquals("••••", wallet.findViewById<TextView>(R.id.widget_wallet_liquid_val).text.toString())
                assertEquals("••••", wallet.findViewById<TextView>(R.id.widget_wallet_staked_val).text.toString())
                assertEquals("••••", wallet.findViewById<TextView>(R.id.widget_wallet_rewards_val).text.toString())
                assertEquals("PRIVATE", wallet.findViewById<TextView>(R.id.widget_wallet_status_pill).text.toString())
                assertEquals(View.GONE, wallet.findViewById<View>(R.id.widget_wallet_unbonding_row).visibility)

                // Fleet pool count, stake, yield, and 24h/7d/30d block counts must be redacted
                val fleet = cardsByKind.getValue(WidgetCardKind.FLEET_YIELD)
                assertEquals("••", fleet.findViewById<TextView>(R.id.widget_fleet_pools_val).text.toString())
                assertEquals("••••", fleet.findViewById<TextView>(R.id.widget_fleet_stake_val).text.toString())
                assertEquals("••••", fleet.findViewById<TextView>(R.id.widget_fleet_daily_val).text.toString())
                assertEquals("•••• / MO", fleet.findViewById<TextView>(R.id.widget_fleet_monthly_pill).text.toString())
                assertEquals("24H ••", fleet.findViewById<TextView>(R.id.widget_fleet_blocks_24h).text.toString())
                assertEquals("7D ••", fleet.findViewById<TextView>(R.id.widget_fleet_blocks_7d).text.toString())
                assertEquals("30D ••", fleet.findViewById<TextView>(R.id.widget_fleet_blocks_30d).text.toString())

                // Auto-Fill & Redistribution target pool label, balances, and timing must be redacted
                val autoFill = cardsByKind.getValue(WidgetCardKind.AUTO_FILL_STRATEGY)
                val afPill = autoFill.findViewById<TextView>(R.id.widget_autofill_target_pill).text.toString()
                assertEquals("PRIVATE", afPill)
                assertFalse("Must not leak Auto-Fill target pool label", afPill.contains("Secret Pool"))
                assertEquals("••••", autoFill.findViewById<TextView>(R.id.widget_autofill_out_val).text.toString())
                assertEquals("••••", autoFill.findViewById<TextView>(R.id.widget_autofill_lock_val).text.toString())
                assertEquals("••••", autoFill.findViewById<TextView>(R.id.widget_autofill_in_val).text.toString())
                assertEquals(View.GONE, autoFill.findViewById<View>(R.id.widget_autofill_meta).visibility)

                // Harvest queue counts, harvested total, and last harvest pill must be redacted
                val harvest = cardsByKind.getValue(WidgetCardKind.HARVEST_QUEUE)
                assertEquals("••", harvest.findViewById<TextView>(R.id.widget_harvest_queue_val).text.toString())
                assertEquals("•• / ••", harvest.findViewById<TextView>(R.id.widget_harvest_batch_val).text.toString())
                assertEquals("••••", harvest.findViewById<TextView>(R.id.widget_harvest_total_val).text.toString())
                assertEquals("PRIVATE", harvest.findViewById<TextView>(R.id.widget_harvest_last_pill).text.toString())

                // Operated pool count leaks in RPC cache & PC Safety cap must be redacted
                val rpc = cardsByKind.getValue(WidgetCardKind.RPC_INDEXER)
                assertEquals("••/••", rpc.findViewById<TextView>(R.id.widget_rpc_cache_val).text.toString())
                val safety = cardsByKind.getValue(WidgetCardKind.PC_SAFETY)
                assertEquals("•• / •• POOLS", safety.findViewById<TextView>(R.id.widget_safety_cap_pill).text.toString())

                // Anomaly count, title, detail, and custom host nickname must be redacted
                val alerts = cardsByKind.getValue(WidgetCardKind.FLEET_ALERTS)
                val alertLine1 = alerts.findViewById<TextView>(R.id.widget_alerts_line1).text.toString()
                val alertLine2 = alerts.findViewById<TextView>(R.id.widget_alerts_line2).text.toString()
                val footer = cardsByKind.getValue(WidgetCardKind.FOOTER_STATUS)
                    .findViewById<TextView>(R.id.widget_poolops_status).text.toString()
                assertEquals("⚠ Fleet Alert Active", alertLine1)
                assertEquals("Unlock Mintlayer AIO to inspect", alertLine2)
                assertFalse("Must not leak anomaly title", alertLine2.contains("mpool1secret99"))
                assertFalse("Must not leak anomaly IP detail", alertLine2.contains("192.168.1.50"))
                assertFalse("Must not leak custom PoolOps nickname", footer.contains("Secret Basement Staker"))
            }
        }
        MintlayerWidgetConfigStore.delete(ctx, widgetId)
    }

    @Test
    fun widgets_responsiveResizeAndScrollableListView_adaptDensityWithoutCuttingOffSections() {
        val parent = FrameLayout(ctx)
        val mgr = AppWidgetManager.getInstance(ctx)
        val shadowMgr = Shadows.shadowOf(mgr)
        val basicId = shadowMgr.createWidget(MintlayerAioWidgetProvider::class.java, R.layout.widget_mintlayer_aio)
        val poolOpsId = shadowMgr.createWidget(MintlayerPoolOpsWidgetProvider::class.java, R.layout.widget_poolops_fleet)
        val snap = sampleSensitiveSnapshot()
        MintlayerAioWidgetStore.save(ctx, snap)
        MintlayerWidgetConfigStore.save(ctx, basicId, MintlayerWidgetConfig.forPreset(WidgetPreset.CUSTOM))
        MintlayerWidgetConfigStore.save(ctx, poolOpsId, MintlayerWidgetConfig.forPreset(WidgetPreset.POOLOPS))

        try {
            // 1. Compact / narrow & short resize via onAppWidgetOptionsChanged (2x2 widget)
            val compactOpts = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 200)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 120)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 140)
            }
            MintlayerAioWidgetProvider().onAppWidgetOptionsChanged(ctx, mgr, basicId, compactOpts)
            MintlayerPoolOpsWidgetProvider().onAppWidgetOptionsChanged(ctx, mgr, poolOpsId, compactOpts)

            val savedBasicSize = MintlayerWidgetConfigStore.loadSize(ctx, basicId)
            assertEquals(160 to 140, savedBasicSize)

            val compactProfile = MintlayerWidgetCardBuilder.resolveSizeProfile(ctx, basicId, compactOpts)
            assertEquals(WidgetWidthTier.COMPACT, compactProfile.widthTier)
            assertTrue(compactProfile.isShortHeight)

            val hostView = AppWidgetHostView(ctx)
            val compactShell = MintlayerAioWidgetProvider.buildRemoteViews(
                context = ctx,
                appWidgetId = basicId,
                snap = snap,
                isPoolOpsLayout = false,
                sizeProfile = compactProfile
            ).apply(ctx, hostView)
            // Compact width hides preset badge; short height hides decorative glow bar to maximize ListView height
            assertEquals(View.GONE, compactShell.findViewById<View>(R.id.widget_preset_badge).visibility)
            assertEquals(View.GONE, compactShell.findViewById<View>(R.id.widget_top_glow).visibility)
            val compactList = compactShell.findViewById<ListView>(R.id.widget_cards_list)
            assertNotNull(compactList)
            // Real AOSP AppWidgetHostView attaches RemoteCollectionItemsAdapter directly to ListView with all 11 scrollable cards
            assertNotNull("AppWidgetHostView must attach RemoteCollectionItemsAdapter to ListView", compactList.adapter)
            assertEquals(11, compactList.adapter.count)
            val renderedHeroFromAdapter = compactList.adapter.getView(0, null, compactList)
            assertEquals("$0.0521", renderedHeroFromAdapter.findViewById<TextView>(R.id.widget_ml_price).text.toString())
            assertEquals(View.GONE, renderedHeroFromAdapter.findViewById<View>(R.id.widget_hero_pair_label).visibility)

            val compactItems = MintlayerWidgetCardBuilder.buildCardItems(ctx, basicId, snap, false, compactProfile)
            assertEquals(11, compactItems.size)
            assertEquals(
                R.layout.widget_card_wallet_staking_compact,
                compactItems.first { it.kind == WidgetCardKind.WALLET_STAKING }.layoutResId
            )
            assertEquals(
                R.layout.widget_card_auto_fill_compact,
                compactItems.first { it.kind == WidgetCardKind.AUTO_FILL_STRATEGY }.layoutResId
            )
            assertEquals(
                R.layout.widget_card_pc_safety_compact,
                compactItems.first { it.kind == WidgetCardKind.PC_SAFETY }.layoutResId
            )
            val compactHero = compactItems.first { it.kind == WidgetCardKind.HERO_MARKET }.remoteViews.apply(ctx, parent)
            assertEquals(View.GONE, compactHero.findViewById<View>(R.id.widget_hero_pair_label).visibility)

            // 2. Wide / full-size resize via onAppWidgetOptionsChanged (4x5 / 5x6 widget)
            val wideOpts = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 340)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 420)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 240)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 480)
            }
            MintlayerAioWidgetProvider().onAppWidgetOptionsChanged(ctx, mgr, basicId, wideOpts)
            val wideProfile = MintlayerWidgetCardBuilder.resolveSizeProfile(ctx, basicId, wideOpts)
            assertEquals(WidgetWidthTier.WIDE, wideProfile.widthTier)
            assertFalse(wideProfile.isShortHeight)

            val wideShell = MintlayerAioWidgetProvider.buildRemoteViews(
                context = ctx,
                appWidgetId = basicId,
                snap = snap,
                isPoolOpsLayout = false,
                sizeProfile = wideProfile
            ).apply(ctx, parent)
            assertEquals(View.VISIBLE, wideShell.findViewById<View>(R.id.widget_preset_badge).visibility)
            assertEquals(View.VISIBLE, wideShell.findViewById<View>(R.id.widget_top_glow).visibility)
            val wideItems = MintlayerWidgetCardBuilder.buildCardItems(ctx, basicId, snap, false, wideProfile)
            assertEquals(
                R.layout.widget_card_wallet_staking,
                wideItems.first { it.kind == WidgetCardKind.WALLET_STAKING }.layoutResId
            )
            // Item IDs differ across width tiers so ListView cleanly rebinds compact <-> standard layouts
            assertTrue(
                compactItems.first { it.kind == WidgetCardKind.WALLET_STAKING }.itemId !=
                    wideItems.first { it.kind == WidgetCardKind.WALLET_STAKING }.itemId
            )

            // 3. RemoteViewsService factory (API 24-30 fallback) emits all items, redacts under App Lock, and rejects foreign IDs
            MintlayerWidgetConfigActivity.providerLookupOverrideForTest = { id ->
                when (id) {
                    poolOpsId -> ComponentName(ctx.packageName, MintlayerPoolOpsWidgetProvider::class.java.name)
                    9999 -> ComponentName("com.evil.other", "com.evil.Widget")
                    else -> null
                }
            }
            AppPrivacyAndLockStore.setAppLockEnabled(ctx, true)
            val poolOpsFactory = MintlayerWidgetRemoteViewsFactory(ctx, poolOpsId, fallbackIsPoolOpsLayout = false)
            poolOpsFactory.onCreate()
            assertEquals(8, poolOpsFactory.count)
            assertEquals(MintlayerWidgetCardBuilder.TOTAL_VIEW_TYPE_COUNT, poolOpsFactory.viewTypeCount)
            assertTrue(poolOpsFactory.hasStableIds())
            val factoryFleetCard = poolOpsFactory.getViewAt(1).apply(ctx, parent)
            assertEquals("••", factoryFleetCard.findViewById<TextView>(R.id.widget_fleet_pools_val).text.toString())
            poolOpsFactory.onDestroy()

            val foreignFactory = MintlayerWidgetRemoteViewsFactory(ctx, 9999, fallbackIsPoolOpsLayout = true)
            foreignFactory.onCreate()
            assertEquals("Foreign-owned appWidgetId must fail closed with 0 items", 0, foreignFactory.count)
            foreignFactory.onDestroy()
        } finally {
            MintlayerWidgetConfigStore.delete(ctx, basicId)
            MintlayerWidgetConfigStore.delete(ctx, poolOpsId)
        }
    }

    @Test
    fun widgets_headerSettingsAndRefreshIcons_areEnlargedSeparatedAndFitAllWidthTiers() {
        val density = ctx.resources.displayMetrics.density
        val minBadgePx = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            11f,
            ctx.resources.displayMetrics
        )
        val snap = sampleSensitiveSnapshot()
        val testWidgetId = 905
        MintlayerWidgetConfigStore.save(ctx, testWidgetId, MintlayerWidgetConfig.forPreset(WidgetPreset.BASIC))

        try {
            val inflater = android.view.LayoutInflater.from(ctx)

            // 1. Verify concentric 3D button specular highlight (no half-height corner overhang outside circular face)
            val actionBg = ctx.getDrawable(R.drawable.widget_action_btn_bg) as android.graphics.drawable.LayerDrawable
            assertEquals("Action button drawable must have 3 layers (ledge, face, specular)", 3, actionBg.numberOfLayers)
            assertEquals(kotlin.math.round(1f * density).toInt(), actionBg.getLayerInsetLeft(2))
            assertEquals(kotlin.math.round(1f * density).toInt(), actionBg.getLayerInsetTop(2))
            assertEquals(kotlin.math.round(1f * density).toInt(), actionBg.getLayerInsetRight(2))
            assertEquals(kotlin.math.round(3f * density).toInt(), actionBg.getLayerInsetBottom(2))

            // 2. Verify raw initialLayout XML defaults, vector icon intrinsic size, >=11sp badge, and zero overflow at 140dp minResizeWidth
            for (layoutRes in listOf(R.layout.widget_mintlayer_aio, R.layout.widget_poolops_fleet)) {
                val rawRoot = inflater.inflate(layoutRes, FrameLayout(ctx), false)
                val rawCfg = rawRoot.findViewById<android.widget.ImageView>(R.id.widget_config_btn)
                val rawRef = rawRoot.findViewById<android.widget.ImageView>(R.id.widget_refresh_btn)
                val rawBadge = rawRoot.findViewById<TextView>(R.id.widget_preset_badge)
                val cfgLp = rawCfg.layoutParams as android.view.ViewGroup.MarginLayoutParams
                val refLp = rawRef.layoutParams as android.view.ViewGroup.MarginLayoutParams
                val expected34Px = kotlin.math.round(34f * density).toInt()
                val expected14Px = kotlin.math.round(14f * density).toInt()
                assertEquals(expected34Px, cfgLp.width)
                assertEquals(expected34Px, cfgLp.height)
                assertEquals(expected14Px, cfgLp.marginEnd)
                assertEquals(expected34Px, refLp.width)
                assertEquals(expected34Px, refLp.height)
                // Inner icon area is 22dp x 22dp (up from legacy 18dp) and optically centered above 2dp 3D bottom ledge
                assertEquals(kotlin.math.round(22f * density).toInt(), cfgLp.width - rawCfg.paddingStart - rawCfg.paddingEnd)
                assertEquals(kotlin.math.round(22f * density).toInt(), cfgLp.height - rawCfg.paddingTop - rawCfg.paddingBottom)
                assertEquals(kotlin.math.round(24f * density).toInt(), rawCfg.drawable.intrinsicWidth)
                assertEquals(kotlin.math.round(24f * density).toInt(), rawRef.drawable.intrinsicWidth)
                assertTrue("Badge XML textSize must be >= 11sp (no SmallSp)", rawBadge.textSize >= minBadgePx - 0.01f)

                // Measure raw initialLayout at minResizeWidth (140dp) — refresh button must NEVER clip off right edge
                val minW = kotlin.math.round(140f * density).toInt()
                val minH = kotlin.math.round(140f * density).toInt()
                rawRoot.measure(
                    View.MeasureSpec.makeMeasureSpec(minW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(minH, View.MeasureSpec.EXACTLY)
                )
                rawRoot.layout(0, 0, minW, minH)
                val rawHeader = rawRoot.findViewById<View>(R.id.widget_header_bar)
                val rawTitleBlock = rawRoot.findViewById<View>(R.id.widget_title_block)
                assertTrue("initialLayout refreshBtn must stay inside header at 140dp", rawRef.right <= rawHeader.width)
                assertTrue("initialLayout titleBlock must retain positive width at 140dp", rawTitleBlock.width > 0)
            }

            // 3. Verify live RemoteViews measure & layout across BOTH API 31+ (SDK 34) and API 30 fallback,
            //    for BOTH widgets across COMPACT (140/160/189/190dp), STANDARD (220/280dp), and WIDE (340dp)
            val cases = listOf(
                Triple(140, 140, WidgetWidthTier.COMPACT),
                Triple(160, 140, WidgetWidthTier.COMPACT),
                Triple(189, 160, WidgetWidthTier.COMPACT),
                Triple(190, 160, WidgetWidthTier.COMPACT),
                Triple(220, 260, WidgetWidthTier.STANDARD),
                Triple(280, 320, WidgetWidthTier.STANDARD),
                Triple(340, 440, WidgetWidthTier.WIDE)
            )
            for (simulatedSdk in listOf(android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE, android.os.Build.VERSION_CODES.R)) {
                val isApi31Plus = simulatedSdk >= android.os.Build.VERSION_CODES.S
                for (isPoolOpsLayout in listOf(false, true)) {
                    for ((widthDp, heightDp, expectedTier) in cases) {
                        val profile = WidgetSizeProfile.fromDimensions(widthDp, heightDp)
                        assertEquals(expectedTier, profile.widthTier)
                        val expectedBtnDp = if (isApi31Plus) {
                            MintlayerAioWidgetProvider.resolveHeaderActionSizing(expectedTier).buttonSizeDp
                        } else {
                            34f
                        }
                        val expectedGapDp = if (isApi31Plus) {
                            MintlayerAioWidgetProvider.resolveHeaderActionSizing(expectedTier).gapDp
                        } else {
                            14f
                        }

                        val shell = MintlayerAioWidgetProvider.buildRemoteViews(
                            context = ctx,
                            appWidgetId = testWidgetId,
                            snap = snap,
                            isPoolOpsLayout = isPoolOpsLayout,
                            sizeProfile = profile,
                            sdkInt = simulatedSdk
                        ).apply(ctx, FrameLayout(ctx))

                        val widthPx = kotlin.math.round(widthDp * density).toInt()
                        val heightPx = kotlin.math.round(heightDp * density).toInt()
                        shell.measure(
                            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
                        )
                        shell.layout(0, 0, widthPx, heightPx)

                        val header = shell.findViewById<View>(R.id.widget_header_bar)
                        val headerBrand = shell.findViewById<View>(R.id.widget_header_brand)
                        val emblem = shell.findViewById<View>(R.id.widget_emblem_frame)
                        val titleBlock = shell.findViewById<View>(R.id.widget_title_block)
                        val badge = shell.findViewById<TextView>(R.id.widget_preset_badge)
                        val configBtn = shell.findViewById<android.widget.ImageView>(R.id.widget_config_btn)
                        val refreshBtn = shell.findViewById<android.widget.ImageView>(R.id.widget_refresh_btn)

                        assertNotNull(header)
                        assertNotNull(headerBrand)
                        assertNotNull(emblem)
                        assertNotNull(titleBlock)
                        assertNotNull(configBtn)
                        assertNotNull(refreshBtn)
                        assertEquals(View.VISIBLE, configBtn.visibility)
                        assertEquals(View.VISIBLE, refreshBtn.visibility)

                        // Separation gap must be a neutral dead-zone (header container not clickable; brand area + buttons clickable)
                        assertFalse("Header container must not capture dead-zone gap taps", header.hasOnClickListeners())
                        assertTrue("Brand area must open app on tap", headerBrand.hasOnClickListeners())
                        assertTrue("Settings button must be clickable", configBtn.hasOnClickListeners())
                        assertTrue("Refresh button must be clickable", refreshBtn.hasOnClickListeners())

                        // Emblem hides cleanly below 190dp so ultra-narrow widgets keep readable title width
                        val expectEmblemVis = if (widthDp < MintlayerAioWidgetProvider.HEADER_EMBLEM_MIN_WIDTH_DP) {
                            View.GONE
                        } else {
                            View.VISIBLE
                        }
                        assertEquals("Emblem visibility at ${widthDp}dp (sdk=$simulatedSdk)", expectEmblemVis, emblem.visibility)

                        val expectedBtnPx = kotlin.math.round(expectedBtnDp * density).toInt()
                        val expectedGapPx = kotlin.math.round(expectedGapDp * density).toInt()
                        assertEquals("Settings width at ${widthDp}dp (sdk=$simulatedSdk, poolOps=$isPoolOpsLayout)", expectedBtnPx, configBtn.width)
                        assertEquals("Settings height at ${widthDp}dp (sdk=$simulatedSdk, poolOps=$isPoolOpsLayout)", expectedBtnPx, configBtn.height)
                        assertEquals("Refresh width at ${widthDp}dp (sdk=$simulatedSdk, poolOps=$isPoolOpsLayout)", expectedBtnPx, refreshBtn.width)
                        assertEquals("Refresh height at ${widthDp}dp (sdk=$simulatedSdk, poolOps=$isPoolOpsLayout)", expectedBtnPx, refreshBtn.height)

                        assertTrue("Action buttons must be larger than legacy 28dp", expectedBtnDp >= 32f)
                        val actualGapPx = refreshBtn.left - configBtn.right
                        assertEquals("Gap between Settings and Refresh at ${widthDp}dp (sdk=$simulatedSdk)", expectedGapPx, actualGapPx)
                        assertTrue("Gap must be at least 12dp (up from legacy 5dp)", actualGapPx >= kotlin.math.round(12f * density).toInt())

                        assertTrue("Refresh button must stay within header bounds at ${widthDp}dp (sdk=$simulatedSdk)", refreshBtn.right <= header.width)
                        assertTrue("Settings button must not overlap brand area at ${widthDp}dp (sdk=$simulatedSdk)", configBtn.left >= headerBrand.right)

                        val minTitleDp = when {
                            widthDp <= 140 -> 38f
                            widthDp <= 160 -> 58f
                            widthDp < 220 -> 50f
                            widthDp < 280 -> 70f
                            else -> 130f
                        }
                        assertTrue(
                            "Title block must retain >= ${minTitleDp}dp at ${widthDp}dp (sdk=$simulatedSdk), got ${titleBlock.width / density}dp",
                            titleBlock.width >= kotlin.math.round(minTitleDp * density).toInt()
                        )

                        if (expectedTier != WidgetWidthTier.COMPACT) {
                            assertEquals(View.VISIBLE, badge.visibility)
                            assertTrue(
                                "Visible preset badge must be >= 11sp at ${widthDp}dp",
                                badge.textSize >= minBadgePx - 0.01f
                            )
                        }
                    }
                }
            }

            // 4. Verify RTL layout direction preserves exact separation and alignment with emblem both GONE (140dp) and VISIBLE (280dp)
            for ((rtlWidthDp, rtlTier) in listOf(140 to WidgetWidthTier.COMPACT, 280 to WidgetWidthTier.STANDARD)) {
                val rtlProfile = WidgetSizeProfile.fromDimensions(rtlWidthDp, 280)
                val rtlSizing = MintlayerAioWidgetProvider.resolveHeaderActionSizing(rtlTier)
                val rtlShell = MintlayerAioWidgetProvider.buildRemoteViews(
                    context = ctx,
                    appWidgetId = testWidgetId,
                    snap = snap,
                    isPoolOpsLayout = false,
                    sizeProfile = rtlProfile
                ).apply(ctx, FrameLayout(ctx))
                rtlShell.layoutDirection = View.LAYOUT_DIRECTION_RTL
                val rtlW = kotlin.math.round(rtlWidthDp * density).toInt()
                val rtlH = kotlin.math.round(280f * density).toInt()
                rtlShell.measure(
                    View.MeasureSpec.makeMeasureSpec(rtlW, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(rtlH, View.MeasureSpec.EXACTLY)
                )
                rtlShell.layout(0, 0, rtlW, rtlH)
                val rtlHeader = rtlShell.findViewById<View>(R.id.widget_header_bar)
                val rtlBrand = rtlShell.findViewById<View>(R.id.widget_header_brand)
                val rtlTitle = rtlShell.findViewById<View>(R.id.widget_title_block)
                val rtlCfg = rtlShell.findViewById<View>(R.id.widget_config_btn)
                val rtlRef = rtlShell.findViewById<View>(R.id.widget_refresh_btn)
                assertEquals(
                    "RTL separation between Settings and Refresh at ${rtlWidthDp}dp must match MARGIN_END",
                    kotlin.math.round(rtlSizing.gapDp * density).toInt(),
                    rtlCfg.left - rtlRef.right
                )
                assertTrue("RTL Refresh must stay >= 0 left bound at ${rtlWidthDp}dp", rtlRef.left >= 0)
                assertTrue("RTL Brand must stay to the right of Settings at ${rtlWidthDp}dp", rtlBrand.left >= rtlCfg.right)
                assertTrue("RTL Brand must stay within header right bound at ${rtlWidthDp}dp", rtlBrand.right <= rtlHeader.width)
                assertTrue("RTL Title block must retain >= 40dp width at ${rtlWidthDp}dp", rtlTitle.width >= kotlin.math.round(40f * density).toInt())
            }

            // 5. Verify high accessibility font scale (1.5x) does not clip, shrink, or overlap action buttons
            val largeFontConfig = Configuration(ctx.resources.configuration).apply { fontScale = 1.5f }
            val largeFontCtx = ctx.createConfigurationContext(largeFontConfig)
            val lfDensity = largeFontCtx.resources.displayMetrics.density
            for ((widthDp, tier) in listOf(
                140 to WidgetWidthTier.COMPACT,
                220 to WidgetWidthTier.STANDARD,
                280 to WidgetWidthTier.STANDARD,
                340 to WidgetWidthTier.WIDE
            )) {
                val sizing = MintlayerAioWidgetProvider.resolveHeaderActionSizing(tier)
                val lfShell = MintlayerAioWidgetProvider.buildRemoteViews(
                    context = largeFontCtx,
                    appWidgetId = testWidgetId,
                    snap = snap,
                    isPoolOpsLayout = true,
                    sizeProfile = WidgetSizeProfile.fromDimensions(widthDp, 320)
                ).apply(largeFontCtx, FrameLayout(largeFontCtx))
                val wPx = kotlin.math.round(widthDp * lfDensity).toInt()
                val hPx = kotlin.math.round(320f * lfDensity).toInt()
                lfShell.measure(
                    View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY)
                )
                lfShell.layout(0, 0, wPx, hPx)
                val lfHeader = lfShell.findViewById<View>(R.id.widget_header_bar)
                val lfBrand = lfShell.findViewById<View>(R.id.widget_header_brand)
                val lfCfg = lfShell.findViewById<View>(R.id.widget_config_btn)
                val lfRef = lfShell.findViewById<View>(R.id.widget_refresh_btn)
                assertEquals(kotlin.math.round(sizing.buttonSizeDp * lfDensity).toInt(), lfCfg.width)
                assertEquals(kotlin.math.round(sizing.buttonSizeDp * lfDensity).toInt(), lfRef.width)
                assertEquals(kotlin.math.round(sizing.gapDp * lfDensity).toInt(), lfRef.left - lfCfg.right)
                assertTrue("1.5x fontScale refresh must stay in header at ${widthDp}dp", lfRef.right <= lfHeader.width)
                assertTrue("1.5x fontScale settings must not overlap brand at ${widthDp}dp", lfCfg.left >= lfBrand.right)
            }

            // 6. Verify Android Widget Picker preview layouts stay in parity with live widget headers
            for (previewRes in listOf(R.layout.widget_mintlayer_aio_preview, R.layout.widget_poolops_fleet_preview)) {
                val previewRoot = inflater.inflate(previewRes, FrameLayout(ctx), false)
                val pw = kotlin.math.round(260f * density).toInt()
                val ph = kotlin.math.round(280f * density).toInt()
                previewRoot.measure(
                    View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY)
                )
                previewRoot.layout(0, 0, pw, ph)
                val pHeader = previewRoot.findViewById<View>(R.id.widget_header_bar)
                val pBrand = previewRoot.findViewById<View>(R.id.widget_header_brand)
                val pBadge = previewRoot.findViewById<TextView>(R.id.widget_preset_badge)
                val pCfg = previewRoot.findViewById<View>(R.id.widget_config_btn)
                val pRef = previewRoot.findViewById<View>(R.id.widget_refresh_btn)
                assertNotNull(pCfg)
                assertNotNull(pRef)
                assertEquals(kotlin.math.round(34f * density).toInt(), pCfg.width)
                assertEquals(kotlin.math.round(34f * density).toInt(), pRef.width)
                assertEquals(kotlin.math.round(14f * density).toInt(), pRef.left - pCfg.right)
                assertTrue("Preview refresh button must fit inside header", pRef.right <= pHeader.width)
                assertTrue("Preview settings button must not overlap brand", pCfg.left >= pBrand.right)
                assertTrue("Preview badge must be >= 11sp", pBadge.textSize >= minBadgePx - 0.01f)
            }
        } finally {
            MintlayerWidgetConfigStore.delete(ctx, testWidgetId)
        }
    }

    // -------------------------------------------------------------------------
    // P1-12: MintlayerWidgetConfigActivity Ownership, Extra Spoofing, Screenshot Allowance & Lock Gate
    // -------------------------------------------------------------------------

    @Test
    fun p1_12_widgetOwnershipValidator_rejectsForgedForeignAndInvalidProviders() {
        val pkg = ctx.packageName
        // Invalid widget ID or null provider
        assertNull(validateOwnedWidgetProvider(pkg, AppWidgetManager.INVALID_APPWIDGET_ID, ComponentName(pkg, MintlayerAioWidgetProvider::class.java.name)))
        assertNull(validateOwnedWidgetProvider(pkg, 42, null))

        // Foreign package provider (third-party app trying to spoof widget ID)
        assertNull(validateOwnedWidgetProvider(pkg, 42, ComponentName("com.evil.attacker", MintlayerAioWidgetProvider::class.java.name)))
        assertNull(validateOwnedWidgetProvider(pkg, 42, ComponentName(pkg, "com.example.UnrelatedReceiver")))

        // Owned Basic widget
        val basicTarget = validateOwnedWidgetProvider(pkg, 42, ComponentName(pkg, MintlayerAioWidgetProvider::class.java.name))
        assertNotNull(basicTarget)
        assertEquals(42, basicTarget!!.appWidgetId)
        assertFalse(basicTarget.isPoolOpsWidget)

        // Owned PoolOps widget
        val poolOpsTarget = validateOwnedWidgetProvider(pkg, 43, ComponentName(pkg, MintlayerPoolOpsWidgetProvider::class.java.name))
        assertNotNull(poolOpsTarget)
        assertEquals(43, poolOpsTarget!!.appWidgetId)
        assertTrue(poolOpsTarget.isPoolOpsWidget)
    }

    @Test
    fun p1_12_widgetConfigActivity_finishesCanceledOnForgedOrForeignWidgetId() {
        // 1) Unregistered widget ID -> finishes immediately with RESULT_CANCELED
        val forgedIntent = Intent(ctx, MintlayerWidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 77777)
            putExtra(MintlayerWidgetConfigActivity.EXTRA_IS_POOLOPS_WIDGET, true)
        }
        val forgedController = Robolectric.buildActivity(MintlayerWidgetConfigActivity::class.java, forgedIntent)
            .create()
        try {
            val forgedActivity = forgedController.get()
            assertTrue("Forged/unregistered appWidgetId must finish immediately", forgedActivity.isFinishing)
            assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(forgedActivity).resultCode)
        } finally {
            forgedController.destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        // 2) Foreign package provider -> finishes immediately with RESULT_CANCELED
        MintlayerWidgetConfigActivity.providerLookupOverrideForTest = {
            ComponentName("com.malicious.widgethost", "com.malicious.Widget")
        }
        val foreignController = Robolectric.buildActivity(MintlayerWidgetConfigActivity::class.java, forgedIntent)
            .create()
        try {
            val foreignActivity = foreignController.get()
            assertTrue("Foreign-owned appWidgetId must finish immediately", foreignActivity.isFinishing)
            assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(foreignActivity).resultCode)
        } finally {
            foreignController.destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun p1_12_widgetConfigActivity_ignoresSpoofedExtra_allowsScreenshots_andLocksUnderAppLock() {
        val basicWidgetId = 501
        val poolOpsWidgetId = 502
        MintlayerAioWidgetStore.save(ctx, sampleSensitiveSnapshot())

        // Owned Basic widget launched with SPOOFED EXTRA_IS_POOLOPS_WIDGET=true while App Lock is ON
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, true)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
        MintlayerWidgetConfigActivity.providerLookupOverrideForTest = { id ->
            when (id) {
                basicWidgetId -> ComponentName(ctx.packageName, MintlayerAioWidgetProvider::class.java.name)
                poolOpsWidgetId -> ComponentName(ctx.packageName, MintlayerPoolOpsWidgetProvider::class.java.name)
                else -> null
            }
        }

        val spoofedBasicIntent = Intent(ctx, MintlayerWidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, basicWidgetId)
            putExtra(MintlayerWidgetConfigActivity.EXTRA_IS_POOLOPS_WIDGET, true) // Attempt to spoof PoolOps mode
        }
        val basicController = Robolectric.buildActivity(MintlayerWidgetConfigActivity::class.java, spoofedBasicIntent)
            .create()
            .start()
            .resume()
            .visible()
        var basicStopped = false
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val basicActivity = basicController.get()
            assertFalse("Owned widget activity should remain open", basicActivity.isFinishing)
            assertFalse("Must ignore caller-supplied EXTRA_IS_POOLOPS_WIDGET=true for Basic widget", basicActivity.isPoolOpsWidget)
            assertTrue("Must engage App Lock gate before revealing widget config", basicActivity.isLockedState.value)
            assertEquals(
                "FLAG_SECURE must not be set after resume/composition so screenshots and mirroring work",
                0,
                basicActivity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE
            )

            // Unlocking and then stopping the activity MUST re-lock immediately
            basicActivity.isLockedState.value = false
            basicController.pause().stop()
            basicStopped = true
            assertTrue("onStop must re-lock MintlayerWidgetConfigActivity when App Lock is enabled", basicActivity.isLockedState.value)
        } finally {
            if (!basicStopped) {
                runCatching { basicController.pause().stop() }
            }
            basicController.destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        // Owned PoolOps widget with Hide Balances ON (App Lock OFF) -> derives isPoolOpsWidget=true & does not set FLAG_SECURE
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, true)
        val spoofedPoolOpsIntent = Intent(ctx, MintlayerWidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, poolOpsWidgetId)
            putExtra(MintlayerWidgetConfigActivity.EXTRA_IS_POOLOPS_WIDGET, false) // Attempt to spoof Basic mode
        }
        val poolOpsController = Robolectric.buildActivity(MintlayerWidgetConfigActivity::class.java, spoofedPoolOpsIntent)
            .create()
            .start()
            .resume()
            .visible()
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val poolOpsActivity = poolOpsController.get()
            assertFalse(poolOpsActivity.isFinishing)
            assertTrue("Must derive isPoolOpsWidget=true from AppWidgetManager provider", poolOpsActivity.isPoolOpsWidget)
            assertFalse("Should not be locked when App Lock is OFF", poolOpsActivity.isLockedState.value)
            assertEquals(
                "FLAG_SECURE must not be set after resume/composition when Hide Balances is enabled",
                0,
                poolOpsActivity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE
            )
        } finally {
            runCatching { poolOpsController.pause().stop() }
            poolOpsController.destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun mainActivity_allowsScreenshotsUnderAppLockAndHideBalances() {
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, true)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, true)
        // Simulate an upgrade from v2.1.11 with a leftover phone_link_mode_enabled key
        ctx.getSharedPreferences("mintlayer_aio_privacy_prefs_v1", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("phone_link_mode_enabled", true)
            .commit()

        val controller = Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
            .visible()
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            assertFalse("MainActivity should remain active", activity.isFinishing)
            assertEquals(
                "MainActivity must not set FLAG_SECURE even when App Lock and Hide Balances are ON",
                0,
                activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE
            )
        } finally {
            runCatching { controller.pause().stop() }
            runCatching { controller.destroy() }
            ctx.getSharedPreferences("mintlayer_aio_privacy_prefs_v1", Context.MODE_PRIVATE)
                .edit()
                .remove("phone_link_mode_enabled")
                .commit()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun mainActivity_handlesPhoneLinkDisplayAndInputConfigChangesWithoutRecreation() {
        val requiredFlags = ActivityInfo.CONFIG_ORIENTATION or
            ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_DENSITY or
            ActivityInfo.CONFIG_KEYBOARD or
            ActivityInfo.CONFIG_KEYBOARD_HIDDEN or
            ActivityInfo.CONFIG_NAVIGATION or
            ActivityInfo.CONFIG_TOUCHSCREEN or
            ActivityInfo.CONFIG_UI_MODE or
            ActivityInfo.CONFIG_FONT_SCALE or
            ActivityInfo.CONFIG_COLOR_MODE or
            ActivityInfo.CONFIG_LAYOUT_DIRECTION

        val mainInfo = ctx.packageManager.getActivityInfo(
            ComponentName(ctx, MainActivity::class.java),
            0
        )
        assertEquals(
            "MainActivity must declare Phone Link virtual-display & PC input configChanges to prevent activity recreation",
            requiredFlags,
            mainInfo.configChanges and requiredFlags
        )

        val widgetConfigInfo = ctx.packageManager.getActivityInfo(
            ComponentName(ctx, MintlayerWidgetConfigActivity::class.java),
            0
        )
        assertEquals(
            "MintlayerWidgetConfigActivity must declare Phone Link virtual-display & PC input configChanges",
            requiredFlags,
            widgetConfigInfo.configChanges and requiredFlags
        )

        // 1. MainActivity survives simulated Phone Link virtual-display + colorMode + uiMode + DPI
        //    changes in-place AND actually updates live configuration & dark/light theme state.
        val controller = Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
            .visible()
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            val originalActivity = controller.get()
            val phoneLinkDarkConfig = Configuration(originalActivity.resources.configuration).apply {
                densityDpi = 320
                keyboard = Configuration.KEYBOARD_QWERTY
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO
                navigation = Configuration.NAVIGATION_NONAV
                screenWidthDp = 540
                screenHeightDp = 960
                uiMode = Configuration.UI_MODE_TYPE_DESK or Configuration.UI_MODE_NIGHT_YES
                fontScale = 1.15f
                colorMode = Configuration.COLOR_MODE_WIDE_COLOR_GAMUT_NO or Configuration.COLOR_MODE_HDR_NO
            }
            controller.configurationChange(phoneLinkDarkConfig)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))

            assertTrue(
                "MainActivity instance must be preserved across Phone Link configChanges without teardown",
                controller.get() === originalActivity
            )
            assertFalse("MainActivity must not finish on Phone Link configChange", originalActivity.isFinishing)
            assertFalse("MainActivity must not be destroyed on Phone Link configChange", originalActivity.isDestroyed)
            assertEquals(320, originalActivity.resources.configuration.densityDpi)
            assertEquals(1.15f, originalActivity.resources.configuration.fontScale, 0.001f)
            assertTrue(
                "ActiveVisualThemeState.isSystemDark must reactively switch to dark on in-place uiMode change",
                ActiveVisualThemeState.isSystemDark
            )
            assertEquals(
                "MainActivity must still omit FLAG_SECURE after Phone Link virtual-display configChange",
                0,
                originalActivity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE
            )

            // Switching back to physical-phone light mode must also update live without recreating.
            val lightPhoneConfig = Configuration(originalActivity.resources.configuration).apply {
                densityDpi = 420
                uiMode = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_NO
                colorMode = Configuration.COLOR_MODE_WIDE_COLOR_GAMUT_YES or Configuration.COLOR_MODE_HDR_NO
            }
            controller.configurationChange(lightPhoneConfig)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            assertTrue("MainActivity must still be preserved returning to physical display", controller.get() === originalActivity)
            assertFalse(
                "ActiveVisualThemeState.isSystemDark must reactively switch to light on in-place uiMode change",
                ActiveVisualThemeState.isSystemDark
            )
        } finally {
            runCatching { controller.pause().stop() }
            runCatching { controller.destroy() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        // 2. MintlayerWidgetConfigActivity survives Phone Link configChange without re-locking or recreation.
        val ownedWidgetId = 515
        MintlayerWidgetConfigActivity.providerLookupOverrideForTest = { id ->
            if (id == ownedWidgetId) ComponentName(ctx, MintlayerAioWidgetProvider::class.java) else null
        }
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, true)
        val widgetIntent = Intent(ctx, MintlayerWidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ownedWidgetId)
        }
        val widgetController = Robolectric.buildActivity(MintlayerWidgetConfigActivity::class.java, widgetIntent)
            .create()
            .start()
            .resume()
            .visible()
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            val widgetActivity = widgetController.get()
            widgetActivity.isLockedState.value = false
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))

            val widgetPhoneLinkConfig = Configuration(widgetActivity.resources.configuration).apply {
                densityDpi = 320
                screenWidthDp = 500
                screenHeightDp = 820
                uiMode = Configuration.UI_MODE_TYPE_DESK or Configuration.UI_MODE_NIGHT_YES
                colorMode = Configuration.COLOR_MODE_WIDE_COLOR_GAMUT_NO or Configuration.COLOR_MODE_HDR_NO
            }
            widgetController.configurationChange(widgetPhoneLinkConfig)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))

            assertTrue(
                "MintlayerWidgetConfigActivity must not recreate on Phone Link configChange",
                widgetController.get() === widgetActivity
            )
            assertFalse(
                "Unlocked MintlayerWidgetConfigActivity must remain unlocked across in-place Phone Link configChange",
                widgetActivity.isLockedState.value
            )
        } finally {
            runCatching { widgetController.pause().stop() }
            runCatching { widgetController.destroy() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    // -------------------------------------------------------------------------
    // P1-5 & P1-12: ViewModel App Lock Prompt-Background Bypass & Widget Refresh
    // -------------------------------------------------------------------------

    @Test
    fun p1_5_and_p1_12_viewModelAppLock_handlesPromptBackgroundBypassAndUpdatesWidgetPrivacy() {
        var fakeElapsedMs = 10_000L
        InAppAuthPromptGuard.resetForTests { fakeElapsedMs }
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            vm.setAppLockEnabled(true)
            assertTrue(AppPrivacyAndLockStore.isAppLockEnabled(app))
            assertTrue(MintlayerAioWidgetProvider.isSensitiveWidgetDataMasked(app))

            // Unlock app
            vm.unlockApp()
            assertFalse(vm.isAppLocked.value)

            // Case A: Backgrounding while an in-app biometric/PIN prompt is active records pending lock
            // and engages App Lock immediately when the prompt cancels (OS cancellation on switch/cancel).
            InAppAuthPromptGuard.begin()
            vm.lockAppIfEnabled()
            assertFalse("Should defer lock while prompt is still open", vm.isAppLocked.value)
            assertTrue("Must record pendingLockAfterPrompt on stop", InAppAuthPromptGuard.isPendingLockAfterPrompt())

            InAppAuthPromptGuard.end(succeeded = false)
            assertTrue("Cancelling prompt after backgrounding MUST immediately lock app", vm.isAppLocked.value)

            // Case B: Legitimate ConfirmDeviceCredentialActivity PIN/Pattern return (end(succeeded = true))
            // clears deferred lock and does NOT break the in-flight signing flow.
            vm.unlockApp()
            assertFalse(vm.isAppLocked.value)
            InAppAuthPromptGuard.begin()
            vm.lockAppIfEnabled()
            assertFalse(vm.isAppLocked.value)
            InAppAuthPromptGuard.end(succeeded = true)
            assertFalse("Successful credential return must clear pending lock", InAppAuthPromptGuard.isPendingLockAfterPrompt())
            assertFalse("Successful credential return must keep app unlocked", vm.isAppLocked.value)

            // Case C: Screen-off / keyguard lock (forceCancelOnDeviceLock) followed by foregrounding
            // MUST immediately consume pending lock and engage App Lock.
            InAppAuthPromptGuard.begin()
            vm.lockAppIfEnabled()
            InAppAuthPromptGuard.forceCancelOnDeviceLock()
            vm.onAppForegrounded()
            assertTrue("onAppForegrounded after device lock MUST immediately engage App Lock", vm.isAppLocked.value)

            // Case D: Prompt safety expiry (> 60s) while backgrounded MUST expire grace window and lock on foreground.
            vm.unlockApp()
            assertFalse(vm.isAppLocked.value)
            InAppAuthPromptGuard.begin()
            vm.lockAppIfEnabled()
            fakeElapsedMs += InAppAuthPromptGuard.SAFETY_EXPIRY_MS + 1_000L
            vm.onAppForegrounded()
            assertTrue("Expired prompt grace window MUST engage App Lock on foreground", vm.isAppLocked.value)

            // Disabling App Lock clears lock & pending flag and restores widget masking state
            vm.setAppLockEnabled(false)
            assertFalse(vm.isAppLocked.value)
            assertFalse(InAppAuthPromptGuard.isPendingLockAfterPrompt())
            assertFalse(MintlayerAioWidgetProvider.isSensitiveWidgetDataMasked(app))
        } finally {
            vm.closeForTest()
        }
    }

    // -------------------------------------------------------------------------
    // P1-4: ViewModel Immediate Local Pending-Spent UTXO Eviction (BTC & ML)
    // -------------------------------------------------------------------------

    @Test
    fun p1_4_viewModel_immediatelyEvictsBroadcastInputsFromBtcAndMlSnapshots() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            val accountId = "acct_wave2_rbf"
            val btcUtxo1 = BitcoinUtxoInputSpec(
                txid = "11".repeat(32),
                vout = 0,
                valueSats = 50_000L,
                address = "bc1qtestaddr000000000000000000000000000000",
                addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                chainType = HdChainType.EXTERNAL,
                keyIndex = 0
            )
            val btcUtxo2 = btcUtxo1.copy(txid = "22".repeat(32), vout = 1, valueSats = 80_000L)
            val btcSnap = BitcoinWalletSnapshot(
                primarySegwitAddress = btcUtxo1.address,
                primaryNestedSegwitAddress = "3NestedTestAddr",
                primarySegwitPubKeyHex = "02" + "aa".repeat(32),
                nextUnusedSegwitReceiveAddress = btcUtxo1.address,
                nextUnusedSegwitReceiveIndex = 1,
                nextUnusedNestedSegwitReceiveAddress = "3NestedTestAddr",
                nextUnusedNestedSegwitReceiveIndex = 0,
                nextUnusedSegwitChangeAddress = btcUtxo1.address,
                nextUnusedSegwitChangeIndex = 0,
                confirmedSats = 130_000L,
                unconfirmedDeltaSats = 0L,
                chainTipHeight = 890_000L,
                btcSpotPriceUsd = 97_000.0,
                recommendedFees = BitcoinFeeRecommendations(10, 8, 5, 2),
                derivedAddresses = emptyList(),
                spendableUtxos = listOf(btcUtxo1, btcUtxo2),
                transactions = emptyList()
            )

            // Simulate broadcast spending btcUtxo1
            vm.recordAndEvictPendingSpentBtcInputs(accountId, listOf(btcUtxo1), "tx_btc_broadcast_1")
            val filteredBtc = vm.applyPendingSpentBtcFilter(accountId, btcSnap)
            assertEquals(1, filteredBtc.spendableUtxos.size)
            assertEquals(btcUtxo2.txid, filteredBtc.spendableUtxos.single().txid)
            assertEquals(80_000L, filteredBtc.totalSats)
            assertTrue(vm.pendingSpentUtxoTracker.isSpent(PendingSpentChain.BITCOIN, btcUtxo1.txid, btcUtxo1.vout))

            // Simulate Mintlayer broadcast spending mlUtxo1
            val mlUtxo1 = SpendableUtxoInputSpec(
                sourceIdHex = "aa".repeat(32),
                outputIndex = 0,
                ownerAddress = "mtc1qyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpq000001",
                chainType = HdChainType.EXTERNAL,
                keyIndex = 0,
                coinAtoms = BigInteger("10000000000000") // 100 ML
            )
            val mlUtxo2 = mlUtxo1.copy(sourceIdHex = "bb".repeat(32), outputIndex = 2, coinAtoms = BigInteger("5000000000000")) // 50 ML
            val mlSnap = NonCustodialWalletSnapshot(
                primaryReceiveAddress = mlUtxo1.ownerAddress,
                nextUnusedReceiveAddress = mlUtxo1.ownerAddress,
                nextUnusedReceiveIndex = 1,
                nextUnusedChangeAddress = mlUtxo1.ownerAddress,
                nextUnusedChangeIndex = 0,
                chainTipHeight = 745_000L,
                spendableMlAtoms = BigInteger("15000000000000"),
                stakedMlAtoms = BigInteger.ZERO,
                unbondingLockedMlAtoms = BigInteger.ZERO,
                dexLockedMlAtoms = BigInteger.ZERO,
                derivedAddresses = emptyList(),
                spendableUtxos = listOf(mlUtxo1, mlUtxo2),
                delegations = emptyList(),
                dexLockedOrders = emptyList(),
                tokenHoldings = emptyList(),
                mergedTransactionIds = emptyList()
            )

            vm.recordAndEvictPendingSpentMlInputs(accountId, listOf(mlUtxo1), "tx_ml_broadcast_1")
            val filteredMl = vm.applyPendingSpentMlFilter(accountId, mlSnap, reconcileWithChain = false)
            assertEquals(1, filteredMl.spendableUtxos.size)
            assertEquals(mlUtxo2.sourceIdHex, filteredMl.spendableUtxos.single().sourceIdHex)
            assertEquals(BigInteger("5000000000000"), filteredMl.spendableMlAtoms)
            assertTrue(vm.pendingSpentUtxoTracker.isSpent(PendingSpentChain.MINTLAYER, mlUtxo1.sourceIdHex, mlUtxo1.outputIndex))

            // Once chain sync confirms mlUtxo1 is gone from UTXO set, reconcileWithChain evicts tracker entry
            val syncedPostConfirm = mlSnap.copy(
                spendableUtxos = listOf(mlUtxo2),
                spendableMlAtoms = BigInteger("5000000000000")
            )
            vm.applyPendingSpentMlFilter(accountId, syncedPostConfirm, reconcileWithChain = true)
            assertFalse(
                "Tracker should evict confirmed-spent ML outpoint on chain reconciliation",
                vm.pendingSpentUtxoTracker.isSpent(PendingSpentChain.MINTLAYER, mlUtxo1.sourceIdHex, mlUtxo1.outputIndex)
            )
            assertEquals(
                emptySet<String>(),
                vm.pendingSpentUtxoTracker.pendingOutpointKeys(PendingSpentChain.MINTLAYER, accountId)
            )
        } finally {
            vm.closeForTest()
        }
    }
}
