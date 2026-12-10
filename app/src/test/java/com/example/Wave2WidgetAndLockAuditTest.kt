package com.example

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
 *               FLAG_SECURE, BiometricPrompt lock gate, and AppWidgetManager ownership verification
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

                val expectedCount = if (isPoolOpsLayout) 9 else 10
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
            // Real AOSP AppWidgetHostView attaches RemoteCollectionItemsAdapter directly to ListView with all 10 scrollable cards
            assertNotNull("AppWidgetHostView must attach RemoteCollectionItemsAdapter to ListView", compactList.adapter)
            assertEquals(10, compactList.adapter.count)
            val renderedHeroFromAdapter = compactList.adapter.getView(0, null, compactList)
            assertEquals("$0.0521", renderedHeroFromAdapter.findViewById<TextView>(R.id.widget_ml_price).text.toString())
            assertEquals(View.GONE, renderedHeroFromAdapter.findViewById<View>(R.id.widget_hero_pair_label).visibility)

            val compactItems = MintlayerWidgetCardBuilder.buildCardItems(ctx, basicId, snap, false, compactProfile)
            assertEquals(10, compactItems.size)
            assertEquals(
                R.layout.widget_card_wallet_staking_compact,
                compactItems.first { it.kind == WidgetCardKind.WALLET_STAKING }.layoutResId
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
            assertEquals(7, poolOpsFactory.count)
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

    // -------------------------------------------------------------------------
    // P1-12: MintlayerWidgetConfigActivity Ownership, Extra Spoofing, FLAG_SECURE & Lock Gate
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
    fun p1_12_widgetConfigActivity_ignoresSpoofedExtra_setsFlagSecure_andLocksUnderAppLock() {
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
        var basicStopped = false
        try {
            val basicActivity = basicController.get()
            assertFalse("Owned widget activity should remain open", basicActivity.isFinishing)
            assertFalse("Must ignore caller-supplied EXTRA_IS_POOLOPS_WIDGET=true for Basic widget", basicActivity.isPoolOpsWidget)
            assertTrue("Must engage App Lock gate before revealing widget config", basicActivity.isLockedState.value)
            assertTrue(
                "FLAG_SECURE must be set when App Lock is enabled",
                (basicActivity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )

            // Unlocking and then stopping the activity MUST re-lock immediately
            basicActivity.isLockedState.value = false
            basicController.start().resume().pause().stop()
            basicStopped = true
            assertTrue("onStop must re-lock MintlayerWidgetConfigActivity when App Lock is enabled", basicActivity.isLockedState.value)
        } finally {
            if (!basicStopped) {
                runCatching { basicController.start().resume().pause().stop() }
            }
            basicController.destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        // Owned PoolOps widget with Hide Balances ON (App Lock OFF) -> derives isPoolOpsWidget=true & sets FLAG_SECURE
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, true)
        val spoofedPoolOpsIntent = Intent(ctx, MintlayerWidgetConfigActivity::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, poolOpsWidgetId)
            putExtra(MintlayerWidgetConfigActivity.EXTRA_IS_POOLOPS_WIDGET, false) // Attempt to spoof Basic mode
        }
        val poolOpsController = Robolectric.buildActivity(MintlayerWidgetConfigActivity::class.java, spoofedPoolOpsIntent)
            .create()
        try {
            val poolOpsActivity = poolOpsController.get()
            assertFalse(poolOpsActivity.isFinishing)
            assertTrue("Must derive isPoolOpsWidget=true from AppWidgetManager provider", poolOpsActivity.isPoolOpsWidget)
            assertFalse("Should not be locked when App Lock is OFF", poolOpsActivity.isLockedState.value)
            assertTrue(
                "FLAG_SECURE must be set when Hide Balances is enabled",
                (poolOpsActivity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            )
        } finally {
            runCatching { poolOpsController.start().resume().pause().stop() }
            poolOpsController.destroy()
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
