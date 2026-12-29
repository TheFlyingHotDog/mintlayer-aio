package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppPrivacyAndLockStore
import com.example.ui.screens.AlertsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.widget.MintlayerAioWidgetStore
import com.example.widget.MintlayerWidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivacyLockAndWidgetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun privacyAndAppLockStore_persistsTogglesCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)

        assertFalse(AppPrivacyAndLockStore.isHideBalancesEnabled(ctx))
        assertFalse(AppPrivacyAndLockStore.isAppLockEnabled(ctx))

        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, true)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, true)

        assertTrue(AppPrivacyAndLockStore.isHideBalancesEnabled(ctx))
        assertTrue(AppPrivacyAndLockStore.isAppLockEnabled(ctx))
    }

    @Test
    fun widgetStore_roundTripsPriceAndPoolOpsSnapshot() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val snap = MintlayerWidgetSnapshot(
            mlPriceUsd = 0.0842,
            mlChange24hPct = 4.35,
            btcPriceUsd = 96500.0,
            poolOpsLabel = "Home Staker",
            poolOpsStatus = "HEALTHY",
            updatedAtMs = 1796300000000L
        )
        MintlayerAioWidgetStore.save(ctx, snap)
        val restored = MintlayerAioWidgetStore.load(ctx)

        assertEquals(0.0842, restored.mlPriceUsd, 0.00001)
        assertEquals(4.35, restored.mlChange24hPct, 0.001)
        assertEquals(96500.0, restored.btcPriceUsd, 0.01)
        assertEquals("Home Staker", restored.poolOpsLabel)
        assertEquals("HEALTHY", restored.poolOpsStatus)
        assertEquals(1796300000000L, restored.updatedAtMs)
    }

    @Test
    fun widgetConfigStore_persistsBasicPoolOpsAndCustomPresetsPerWidgetId() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val basicWidgetId = 701
        val poolOpsWidgetId = 702
        com.example.widget.MintlayerWidgetConfigStore.delete(ctx, basicWidgetId)
        com.example.widget.MintlayerWidgetConfigStore.delete(ctx, poolOpsWidgetId)

        val defaultBasic = com.example.widget.MintlayerWidgetConfigStore.load(
            ctx,
            basicWidgetId,
            com.example.widget.WidgetPreset.BASIC
        )
        assertEquals(com.example.widget.WidgetPreset.BASIC, defaultBasic.preset)
        assertTrue(defaultBasic.showNodeSyncHealth)
        assertTrue(defaultBasic.showWalletStaking)
        assertTrue(defaultBasic.showNetworkPulse)
        assertFalse(defaultBasic.showFleetYield)
        assertFalse(defaultBasic.showAutoFillStrategy)
        assertFalse(defaultBasic.showPcSafety)

        val defaultPoolOps = com.example.widget.MintlayerWidgetConfigStore.load(
            ctx,
            poolOpsWidgetId,
            com.example.widget.WidgetPreset.POOLOPS
        )
        assertEquals(com.example.widget.WidgetPreset.POOLOPS, defaultPoolOps.preset)
        assertTrue(defaultPoolOps.showNodeSyncHealth)
        assertTrue(defaultPoolOps.showFleetYield)
        assertTrue(defaultPoolOps.showAutoFillStrategy)
        assertTrue(defaultPoolOps.showHarvestQueue)
        assertTrue(defaultPoolOps.showRpcIndexer)
        assertTrue(defaultPoolOps.showPcSafety)
        assertTrue(defaultPoolOps.showFleetAlerts)

        val custom = defaultBasic.copy(showPcSafety = true)
        com.example.widget.MintlayerWidgetConfigStore.save(ctx, basicWidgetId, custom)
        val reloaded = com.example.widget.MintlayerWidgetConfigStore.load(
            ctx,
            basicWidgetId,
            com.example.widget.WidgetPreset.BASIC
        )
        assertEquals(com.example.widget.WidgetPreset.CUSTOM, reloaded.preset)
        assertTrue(reloaded.showPcSafety)
        assertTrue(reloaded.showWalletStaking)

        com.example.widget.MintlayerWidgetConfigStore.delete(ctx, basicWidgetId)
        val afterDelete = com.example.widget.MintlayerWidgetConfigStore.load(
            ctx,
            basicWidgetId,
            com.example.widget.WidgetPreset.BASIC
        )
        assertEquals(com.example.widget.WidgetPreset.BASIC, afterDelete.preset)
        assertFalse(afterDelete.showPcSafety)
    }

    @Test
    fun widgetStore_roundTripsExtendedBasicAndPoolOpsTelemetry() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val snap = MintlayerWidgetSnapshot(
            mlPriceUsd = 0.0521,
            mlChange24hPct = -1.25,
            btcPriceUsd = 98000.0,
            poolOpsLabel = "Primary Staker PC",
            poolOpsStatus = "HEALTHY",
            updatedAtMs = 1796400000000L,
            nodeDaemonReachable = true,
            walletDaemonReachable = true,
            syncProgressPct = 100.0,
            peerCount = 14,
            uptimeSeconds = 86_400L,
            walletLiquidMl = 12_500.0,
            walletStakedMl = 120_000.0,
            walletPendingRewardsMl = 48.75,
            stakingActive = true,
            activePoolsOperated = 18,
            chainHeight = 742_900L,
            observedAvgBlockTimeSec = 119.5,
            fleetTotalPledgeMl = 720_000.0,
            fleetTotalDelegatedMl = 4_280_000.0,
            fleetTotalStakeMl = 5_000_000.0,
            blocks24h = 5,
            blocks7d = 34,
            blocks30d = 142,
            estDailyYieldMl = 94.2,
            estMonthlyYieldMl = 2826.0,
            harvestEligibleCount = 3,
            harvestNextBatchCount = 3,
            harvestMaxPerTick = 5,
            totalAutoHarvestedMl = 1580.4,
            walletRpcLastLatencyMs = 19L,
            walletRpcAvgLatencyMs = 24L,
            indexerFreshPools = 18,
            indexerStalePools = 0,
            indexerTotalPools = 18,
            indexer429Count = 0,
            pcSafetyTier = "balanced",
            pcSafetyActivePools = 18,
            pcSafetyMaxSafePools = 48,
            pcSafetyRamUsedPct = 56.0,
            pcSafetyRamGatePct = 90.0,
            pcSafetySsdFreeGb = 182.5,
            anomalyCount = 0
        )
        MintlayerAioWidgetStore.save(ctx, snap)
        val restored = MintlayerAioWidgetStore.load(ctx)

        assertTrue(restored.nodeDaemonReachable)
        assertTrue(restored.walletDaemonReachable)
        assertEquals(14, restored.peerCount)
        assertEquals(12_500.0, restored.walletLiquidMl, 0.01)
        assertEquals(120_000.0, restored.walletStakedMl, 0.01)
        assertEquals(742_900L, restored.chainHeight)
        assertEquals(18, restored.activePoolsOperated)
        assertEquals(142, restored.blocks30d)
        assertEquals(3, restored.harvestEligibleCount)
        assertEquals(19L, restored.walletRpcLastLatencyMs)
        assertEquals("balanced", restored.pcSafetyTier)
        assertEquals(48, restored.pcSafetyMaxSafePools)
        assertEquals(182.5, restored.pcSafetySsdFreeGb, 0.01)
        assertEquals(0, restored.anomalyCount)
    }

    @Test
    fun alertsScreen_settingsTabOpensAndNoFloatingReturnToTopButton() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            composeTestRule.setContent {
                MyApplicationTheme {
                    AlertsScreen(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()

            // Switch to History (tab 1) and verify compact filter bar is collapsed by default & auto-collapses after selection
            composeTestRule.onNodeWithTag("alerts_view_mode_stream").performClick()
            composeTestRule.waitForIdle()
            assertEquals(1, vm.alertsSubTab.value)
            composeTestRule.onNodeWithTag("alerts_resume_auto_scroll_banner").assertDoesNotExist()
            composeTestRule.onNodeWithTag("alerts_history_filter_selector").assertIsDisplayed()
            composeTestRule.onNodeWithTag("alerts_history_filter_drawer").assertDoesNotExist()

            // Expand filter drawer, select Staking/Pool, and confirm drawer immediately collapses
            composeTestRule.onNodeWithTag("alerts_history_filter_selector").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("alerts_history_filter_drawer").assertIsDisplayed()
            composeTestRule.onNodeWithTag("filter_alert_type_STAKING_OR_DELEGATION").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("alerts_history_filter_drawer").assertDoesNotExist()
            composeTestRule.onNodeWithTag("alerts_history_filter_reset_btn").assertIsDisplayed()

            // Switch to Settings (tab 2) and verify subTab is 2 and settings sections render cleanly
            composeTestRule.onNodeWithTag("alerts_view_mode_push_rules").performClick()
            composeTestRule.waitForIdle()
            assertEquals(2, vm.alertsSubTab.value)
            composeTestRule.onNodeWithTag("phone_notification_settings_card").assertIsDisplayed()
            composeTestRule.onNodeWithTag("bg_alert_delivery_settings_card").assertIsDisplayed()
            composeTestRule.onNodeWithTag("alerts_resume_auto_scroll_banner").assertDoesNotExist()
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun copySensitiveToClipboard_marksExtraIsSensitiveTrue() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        com.example.ui.components.copySensitiveToClipboard(ctx, "HTLC Secret Preimage", "a".repeat(64))
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = cm.primaryClip
        assertEquals("a".repeat(64), clip?.getItemAt(0)?.text?.toString())
        assertTrue(
            "Sensitive clip must set EXTRA_IS_SENSITIVE = true",
            clip?.description?.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        )
    }

    @Test
    fun nonCustodialWalletCard_omitsPhoneLinkToggleAndKeepsPrivacyControls() {
        val profile = com.example.wallet.NonCustodialVaultProfile(
            walletName = "Main Vault",
            primaryReceiveAddress = "mtc1qprimaryvaultaddress00000000000000000000",
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                com.example.ui.components.NonCustodialWalletCard(
                    profile = profile,
                    snapshot = null,
                    txHistory = emptyList(),
                    spotPriceUsd = 0.05,
                    isSyncing = false,
                    statusMessage = null,
                    onOpenCreateWallet = {},
                    onOpenImportWallet = {},
                    onSyncNow = {},
                    onOpenSend = {},
                    onOpenReceive = {},
                    onOpenSecurity = {},
                    onSelectTransaction = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_hide_balances_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_app_lock_toggle_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_vault_security_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_hd_sync_btn").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_phone_link_toggle_btn").assertDoesNotExist()
    }

    @Test
    fun widgets_basicAndPoolOpsInflateAndApplyRemoteViewsCleanly_withHideBalancesCompliance() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val parent = android.widget.FrameLayout(ctx)
        val basicId = 811
        val poolOpsId = 812
        val customId = 813

        com.example.widget.MintlayerWidgetConfigStore.delete(ctx, basicId)
        com.example.widget.MintlayerWidgetConfigStore.delete(ctx, poolOpsId)
        com.example.widget.MintlayerWidgetConfigStore.delete(ctx, customId)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)

        val richSnap = MintlayerWidgetSnapshot(
            mlPriceUsd = 0.0482,
            mlChange24hPct = 4.35,
            btcPriceUsd = 96_500.0,
            poolOpsLabel = "Primary Staker PC",
            poolOpsStatus = "HEALTHY",
            updatedAtMs = 1796400000000L,
            nodeDaemonReachable = true,
            walletDaemonReachable = true,
            syncProgressPct = 100.0,
            peerCount = 14,
            uptimeSeconds = 90_000L,
            walletLiquidMl = 12_500.0,
            walletStakedMl = 120_000.0,
            walletUnbondingMl = 4_000.0,
            walletPendingRewardsMl = 48.75,
            stakingActive = true,
            activePoolsOperated = 18,
            chainHeight = 742_810L,
            observedAvgBlockTimeSec = 119.5,
            lastBlockTimestampMs = System.currentTimeMillis() - 65_000L,
            fleetTotalPledgeMl = 720_000.0,
            fleetTotalDelegatedMl = 4_280_000.0,
            fleetTotalStakeMl = 5_000_000.0,
            blocks24h = 5,
            blocks7d = 34,
            blocks30d = 142,
            estDailyYieldMl = 94.2,
            estMonthlyYieldMl = 2_826.0,
            harvestEligibleCount = 3,
            harvestNextBatchCount = 3,
            harvestMaxPerTick = 5,
            lastHarvestAtMs = System.currentTimeMillis() - 600_000L,
            totalAutoHarvestedMl = 1_580.4,
            rewardStrategyMode = "auto_fill_pools",
            autoFillPhase = "filling_pool",
            autoFillPoolSelection = "lowest_saturation",
            autoFillTargetSaturationPct = 100.0,
            autoFillActivePoolLabel = "Pool #05",
            autoFillActivePoolSaturationPct = 88.5,
            autoFillRemainingToTargetMl = 69_000.0,
            autoFillTotalStakedMl = 12_400.0,
            autoFillLastStakedAtMs = System.currentTimeMillis() - 900_000L,
            autoFillHarvestedOutMl = 15_200.0,
            autoFillLastHarvestOutAtMs = System.currentTimeMillis() - 300_000L,
            autoFillMaturingHarvestMl = 1_950.0,
            autoFillNextMaturingBlocks = 3_120L,
            autoFillStagingSpendableMl = 850.0,
            walletRpcLastLatencyMs = 19L,
            walletRpcAvgLatencyMs = 24L,
            indexerFreshPools = 18,
            indexerStalePools = 0,
            indexerTotalPools = 18,
            indexer429Count = 0,
            pcSafetyTier = "balanced",
            pcSafetyActivePools = 18,
            pcSafetyMaxSafePools = 48,
            pcSafetyRamUsedPct = 54.0,
            pcSafetyRamGatePct = 90.0,
            pcSafetySsdFreeGb = 184.0,
            anomalyCount = 0
        )

        fun inflateCardsByKind(
            widgetId: Int,
            snap: MintlayerWidgetSnapshot,
            isPoolOpsLayout: Boolean
        ): Map<com.example.widget.WidgetCardKind, android.view.View> {
            val items = com.example.widget.MintlayerWidgetCardBuilder.buildCardItems(
                context = ctx,
                appWidgetId = widgetId,
                snap = snap,
                isPoolOpsLayout = isPoolOpsLayout
            )
            return items.associate { item -> item.kind to item.remoteViews.apply(ctx, parent) }
        }

        // 1. Basic widget inflates scrollable ListView shell + all enabled cards cleanly
        val basicRv = com.example.widget.MintlayerAioWidgetProvider.buildRemoteViews(
            context = ctx,
            appWidgetId = basicId,
            snap = richSnap,
            isPoolOpsLayout = false
        )
        val basicView = basicRv.apply(ctx, parent)
        val basicList = basicView.findViewById<android.widget.ListView>(R.id.widget_cards_list)
        assertNotNull(basicList)
        assertEquals("BASIC", basicView.findViewById<android.widget.TextView>(R.id.widget_preset_badge).text.toString())
        val basicCards = inflateCardsByKind(basicId, richSnap, isPoolOpsLayout = false)
        assertEquals(5, basicCards.size)
        assertTrue(basicCards.containsKey(com.example.widget.WidgetCardKind.WALLET_STAKING))
        assertFalse(basicCards.containsKey(com.example.widget.WidgetCardKind.PC_SAFETY))
        assertEquals("$0.0482", basicCards.getValue(com.example.widget.WidgetCardKind.HERO_MARKET).findViewById<android.widget.TextView>(R.id.widget_ml_price).text.toString())
        assertEquals("+4.35%", basicCards.getValue(com.example.widget.WidgetCardKind.HERO_MARKET).findViewById<android.widget.TextView>(R.id.widget_ml_change).text.toString())
        assertEquals("#742,810", basicCards.getValue(com.example.widget.WidgetCardKind.NETWORK_PULSE).findViewById<android.widget.TextView>(R.id.widget_pulse_height_val).text.toString())
        assertEquals(100, basicCards.getValue(com.example.widget.WidgetCardKind.NODE_SYNC_HEALTH).findViewById<android.widget.ProgressBar>(R.id.widget_sync_progress_bar).progress)
        assertTrue(basicCards.getValue(com.example.widget.WidgetCardKind.WALLET_STAKING).findViewById<android.widget.TextView>(R.id.widget_wallet_liquid_val).text.toString().contains("12.5K"))

        // 2. PoolOps widget inflates scrollable ListView shell + all 8 PoolOps cards cleanly
        val poolOpsRv = com.example.widget.MintlayerAioWidgetProvider.buildRemoteViews(
            context = ctx,
            appWidgetId = poolOpsId,
            snap = richSnap,
            isPoolOpsLayout = true
        )
        val poolOpsView = poolOpsRv.apply(ctx, parent)
        assertNotNull(poolOpsView.findViewById<android.widget.ListView>(R.id.widget_cards_list))
        assertEquals("POOLOPS", poolOpsView.findViewById<android.widget.TextView>(R.id.widget_preset_badge).text.toString())
        val poolOpsCards = inflateCardsByKind(poolOpsId, richSnap, isPoolOpsLayout = true)
        assertEquals(8, poolOpsCards.size)
        assertEquals("18", poolOpsCards.getValue(com.example.widget.WidgetCardKind.FLEET_YIELD).findViewById<android.widget.TextView>(R.id.widget_fleet_pools_val).text.toString())
        val autoFillCard = poolOpsCards.getValue(com.example.widget.WidgetCardKind.AUTO_FILL_STRATEGY)
        assertTrue(autoFillCard.findViewById<android.widget.TextView>(R.id.widget_autofill_target_pill).text.toString().contains("POOL #05"))
        assertEquals("15.2K ML", autoFillCard.findViewById<android.widget.TextView>(R.id.widget_autofill_out_val).text.toString())
        assertEquals("1,950 ML", autoFillCard.findViewById<android.widget.TextView>(R.id.widget_autofill_lock_val).text.toString())
        assertEquals("12.4K ML", autoFillCard.findViewById<android.widget.TextView>(R.id.widget_autofill_in_val).text.toString())
        assertEquals("19ms", poolOpsCards.getValue(com.example.widget.WidgetCardKind.RPC_INDEXER).findViewById<android.widget.TextView>(R.id.widget_rpc_ms_val).text.toString())
        assertEquals("BALANCED", poolOpsCards.getValue(com.example.widget.WidgetCardKind.PC_SAFETY).findViewById<android.widget.TextView>(R.id.widget_safety_tier_pill).text.toString())
        assertEquals(54, poolOpsCards.getValue(com.example.widget.WidgetCardKind.PC_SAFETY).findViewById<android.widget.ProgressBar>(R.id.widget_ram_progress).progress)
        assertEquals("● All Systems Nominal", poolOpsCards.getValue(com.example.widget.WidgetCardKind.FLEET_ALERTS).findViewById<android.widget.TextView>(R.id.widget_alerts_line1).text.toString())

        // 3. Critical alert + RAM brake + Hide Balances on ALL 9 sections (Custom preset -> 11 scrollable items)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, true)
        com.example.widget.MintlayerWidgetConfigStore.save(
            ctx,
            customId,
            com.example.widget.MintlayerWidgetConfig.forPreset(com.example.widget.WidgetPreset.CUSTOM)
        )
        val alertSnap = richSnap.copy(
            pcSafetyRamUsedPct = 93.0,
            pcSafetyRamBlocked = true,
            pcSafetyDiskBrakeActive = true,
            pcSafetySsdFreeGb = 3.2,
            anomalyCount = 2,
            anomalyCriticalCount = 1,
            topAnomalyTitle = "RAM pressure brake engaged"
        )
        val hiddenRv = com.example.widget.MintlayerAioWidgetProvider.buildRemoteViews(
            context = ctx,
            appWidgetId = customId,
            snap = alertSnap,
            isPoolOpsLayout = false
        )
        val hiddenView = hiddenRv.apply(ctx, parent)
        assertEquals("CUSTOM", hiddenView.findViewById<android.widget.TextView>(R.id.widget_preset_badge).text.toString())
        val hiddenCards = inflateCardsByKind(customId, alertSnap, isPoolOpsLayout = false)
        assertEquals(11, hiddenCards.size)
        val maskedAutoFill = hiddenCards.getValue(com.example.widget.WidgetCardKind.AUTO_FILL_STRATEGY)
        assertEquals("PRIVATE", maskedAutoFill.findViewById<android.widget.TextView>(R.id.widget_autofill_target_pill).text.toString())
        assertEquals("••••", maskedAutoFill.findViewById<android.widget.TextView>(R.id.widget_autofill_out_val).text.toString())
        assertEquals("••••", maskedAutoFill.findViewById<android.widget.TextView>(R.id.widget_autofill_lock_val).text.toString())
        assertEquals("••••", maskedAutoFill.findViewById<android.widget.TextView>(R.id.widget_autofill_in_val).text.toString())
        assertEquals(android.view.View.GONE, maskedAutoFill.findViewById<android.view.View>(R.id.widget_autofill_meta).visibility)
        val walletCard = hiddenCards.getValue(com.example.widget.WidgetCardKind.WALLET_STAKING)
        assertEquals("••••", walletCard.findViewById<android.widget.TextView>(R.id.widget_wallet_liquid_val).text.toString())
        assertEquals("••••", walletCard.findViewById<android.widget.TextView>(R.id.widget_wallet_staked_val).text.toString())
        assertEquals("••••", walletCard.findViewById<android.widget.TextView>(R.id.widget_wallet_rewards_val).text.toString())
        assertEquals("PRIVATE", walletCard.findViewById<android.widget.TextView>(R.id.widget_wallet_status_pill).text.toString())
        assertEquals(android.view.View.GONE, walletCard.findViewById<android.view.View>(R.id.widget_wallet_unbonding_row).visibility)
        val fleetCard = hiddenCards.getValue(com.example.widget.WidgetCardKind.FLEET_YIELD)
        assertEquals("••", fleetCard.findViewById<android.widget.TextView>(R.id.widget_fleet_pools_val).text.toString())
        assertEquals("••••", fleetCard.findViewById<android.widget.TextView>(R.id.widget_fleet_stake_val).text.toString())
        assertEquals("••••", fleetCard.findViewById<android.widget.TextView>(R.id.widget_fleet_daily_val).text.toString())
        assertEquals("24H ••", fleetCard.findViewById<android.widget.TextView>(R.id.widget_fleet_blocks_24h).text.toString())
        val harvestCard = hiddenCards.getValue(com.example.widget.WidgetCardKind.HARVEST_QUEUE)
        assertEquals("••", harvestCard.findViewById<android.widget.TextView>(R.id.widget_harvest_queue_val).text.toString())
        assertEquals("••••", harvestCard.findViewById<android.widget.TextView>(R.id.widget_harvest_total_val).text.toString())
        val rpcCard = hiddenCards.getValue(com.example.widget.WidgetCardKind.RPC_INDEXER)
        assertEquals("••/••", rpcCard.findViewById<android.widget.TextView>(R.id.widget_rpc_cache_val).text.toString())
        val safetyCard = hiddenCards.getValue(com.example.widget.WidgetCardKind.PC_SAFETY)
        assertEquals("•• / •• POOLS", safetyCard.findViewById<android.widget.TextView>(R.id.widget_safety_cap_pill).text.toString())
        assertEquals(android.view.View.VISIBLE, safetyCard.findViewById<android.view.View>(R.id.widget_ram_progress_crit).visibility)
        assertEquals(93, safetyCard.findViewById<android.widget.ProgressBar>(R.id.widget_ram_progress_crit).progress)
        val alertsCard = hiddenCards.getValue(com.example.widget.WidgetCardKind.FLEET_ALERTS)
        assertEquals("⚠ Fleet Alert Active", alertsCard.findViewById<android.widget.TextView>(R.id.widget_alerts_line1).text.toString())
        assertEquals("Unlock Mintlayer AIO to inspect", alertsCard.findViewById<android.widget.TextView>(R.id.widget_alerts_line2).text.toString())

        // Reset privacy flags after test
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
    }
}
