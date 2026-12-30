package com.example

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppPrivacyAndLockStore
import com.example.poolops.PoolOpsCompanionTelemetry
import com.example.poolops.PoolOpsCoreUpgradeReadiness
import com.example.poolops.PoolOpsHarvestQueueTelemetry
import com.example.poolops.PoolOpsHealthSnapshot
import com.example.poolops.PoolOpsNetworkPulseTelemetry
import com.example.poolops.PoolOpsNodeStatus
import com.example.poolops.PoolOpsPoolSnapshot
import com.example.poolops.PoolOpsRedistributionTransfer
import com.example.poolops.PoolOpsRewardStrategyTelemetry
import com.example.poolops.PoolOpsSseEvent
import com.example.poolops.PoolOpsStakingTelemetry
import com.example.poolops.PoolOpsSyncTelemetry
import com.example.poolops.PoolOpsUnbondingDelegationSnapshot
import com.example.ui.components.PoolOpsAutoFillRedistributionCard
import com.example.ui.components.PoolOpsAutopilotHarvestStrip
import com.example.ui.components.PoolOpsFleetLuckBanner
import com.example.ui.components.PoolOpsLiveEventsSection
import com.example.ui.components.PoolOpsPoolRowCard
import com.example.ui.components.PoolOpsPoolsAlertTone
import com.example.ui.components.PoolOpsPoolsSection
import com.example.ui.components.formatAutopilotCountdownLabel
import com.example.ui.components.formatBlockLuckSummary
import com.example.ui.components.formatPoolOpsSaturationPct
import com.example.ui.components.resolveVisiblePoolOpsHealthFlags
import com.example.ui.components.summarizePoolOpsPools
import com.example.ui.theme.MyApplicationTheme
import com.example.widget.MintlayerAioWidgetProvider
import com.example.widget.MintlayerAioWidgetStore
import com.example.widget.MintlayerWidgetCardBuilder
import com.example.widget.MintlayerWidgetSnapshot
import com.example.widget.WidgetCardKind
import com.example.widget.WidgetSizeProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PoolOpsMonitorAndWidgetUpgradesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun upgrade1_poolOpsFleetUnbondingWidgetSummary_andFleetYieldCard_withPrivacyMask() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)

        val unbondingPool = PoolOpsPoolSnapshot(
            poolId = "mpool1qtestpool000000000000000000000000000000000000000000",
            poolName = "Home Staker #1",
            statusLabel = "UNBONDING_LOCK",
            isDecommissioned = true,
            unbondingStartHeight = 753_150L,
            unbondingBlocksRemaining = 5_649L,
            unbondingTotalBlocks = 7_200L,
            unbondingUnlockHeight = 760_350L,
            unbondingEtaSeconds = 381_307L // legacy skewed ETA must be ignored
        )
        val unbondingDelg = PoolOpsUnbondingDelegationSnapshot(
            id = "unbond-2",
            kind = "delegation_unstake",
            status = "UNBONDING_LOCK",
            poolId = "mpool1qtestpool222222222222222222222222222222222222222222",
            poolLabel = "Home Staker #2",
            blocksRemaining = 6_200L,
            totalBlocks = 7_200L,
            unlockHeight = 760_901L
        )
        // Advance tip by 4 blocks to #754,705 -> soonest lock is 5,645 blks (~7d 20h 10m left)
        val summary = MintlayerAioWidgetProvider.summarizePoolOpsUnbondingForWidget(
            pools = listOf(unbondingPool),
            delegations = listOf(unbondingDelg),
            currentChainHeight = 754_705L,
            targetBlockTimeSec = 120
        )
        assertEquals("~7d 20h 10m left", summary.etaLabel)
        assertEquals(5_645L, summary.blocksRemaining)
        assertEquals(2, summary.activeCount)
        assertEquals("Home Staker #1", summary.nextLabel)

        val snap = MintlayerWidgetSnapshot(
            poolOpsLabel = "Home Node",
            poolOpsStatus = "HEALTHY",
            activePoolsOperated = 2,
            fleetTotalStakeMl = 1_500_000.0,
            estDailyYieldMl = 250.0,
            estMonthlyYieldMl = 7_500.0,
            blocks24h = 3,
            blocks7d = 19,
            blocks30d = 76,
            poolOpsUnbondingNextEtaLabel = summary.etaLabel,
            poolOpsUnbondingNextBlocksRemaining = summary.blocksRemaining,
            poolOpsUnbondingActiveCount = summary.activeCount,
            poolOpsUnbondingNextLabel = summary.nextLabel
        )
        // Store round-trip preserves new PoolOps unbonding fields
        MintlayerAioWidgetStore.save(ctx, snap)
        val reloaded = MintlayerAioWidgetStore.load(ctx)
        assertEquals("~7d 20h 10m left", reloaded.poolOpsUnbondingNextEtaLabel)
        assertEquals(5_645L, reloaded.poolOpsUnbondingNextBlocksRemaining)
        assertEquals(2, reloaded.poolOpsUnbondingActiveCount)
        assertEquals("Home Staker #1", reloaded.poolOpsUnbondingNextLabel)

        val items = MintlayerWidgetCardBuilder.buildCardItems(
            context = ctx,
            appWidgetId = 101,
            snap = reloaded,
            isPoolOpsLayout = true,
            sizeProfile = WidgetSizeProfile.DEFAULT
        )
        val fleetView = items.first { it.kind == WidgetCardKind.FLEET_YIELD }
            .remoteViews.apply(ctx, FrameLayout(ctx))
        val unbRow = fleetView.findViewById<TextView>(R.id.widget_fleet_unbonding_row)
        assertEquals(View.VISIBLE, unbRow.visibility)
        assertEquals("Unbonding: Home Staker #1 • ~7d 20h 10m left (+1)", unbRow.text.toString())

        // Privacy / App Lock MUST hide PoolOps unbonding row completely
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, true)
        val maskedItems = MintlayerWidgetCardBuilder.buildCardItems(
            context = ctx,
            appWidgetId = 101,
            snap = reloaded,
            isPoolOpsLayout = true,
            sizeProfile = WidgetSizeProfile.DEFAULT
        )
        val maskedFleetView = maskedItems.first { it.kind == WidgetCardKind.FLEET_YIELD }
            .remoteViews.apply(ctx, FrameLayout(ctx))
        assertEquals(View.GONE, maskedFleetView.findViewById<TextView>(R.id.widget_fleet_unbonding_row).visibility)
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
    }

    @Test
    fun upgrade2_poolOpsPoolRowCard_rendersSaturationStakeBreakdownHideBalancesAndTapToInspect() {
        val nearSatPool = PoolOpsPoolSnapshot(
            poolId = "mpool1qnearsat000000000000000000000000000000000000000000",
            poolName = "Alpha Operator Pool",
            role = "OPERATED",
            totalStakedMl = 2_450_000.0,
            operatorPledgeMl = 150_000.0,
            delegatedBalanceMl = 2_300_000.0,
            marginPercent = 2.5,
            costPerBlockMl = 5.0,
            effectiveApyPercent = 14.25,
            saturationPercent = 91.2,
            delegatorCount = 42,
            blocksProduced24h = 2,
            blocksProduced7d = 14,
            rewardsEarned24hMl = 280.4
        )
        val overSatPool = nearSatPool.copy(
            poolId = "mpool1qoversat000000000000000000000000000000000000000000",
            poolName = "Beta Oversat Pool",
            saturationPercent = 112.4,
            delegatorCount = 18,
            blocksProduced7d = 8
        )
        var inspectedPoolId: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsPoolRowCard(
                        pool = nearSatPool,
                        hideBalances = false,
                        onInspectPool = { inspectedPoolId = it }
                    )
                    PoolOpsPoolRowCard(
                        pool = overSatPool,
                        hideBalances = true
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Stake 2,450,000 ML (150,000 pledge / 2,300,000 delg)", substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("42 delegators • 7d: 14 blk • Cost 5.0 ML", substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Saturation 91.2%", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("NEAR SATURATION").assertIsDisplayed()

        // Oversaturated hidden-balance card masks stake while showing OVERSATURATED warning
        composeTestRule.onNodeWithText("Stake •••• ML (•••• pledge / •••• delg)", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("OVERSATURATED").performScrollTo().assertIsDisplayed()

        // Tapping pool row triggers Explorer inspection callback
        composeTestRule.onNodeWithTag("poolops_pool_row_${nearSatPool.poolId}")
            .performScrollTo()
            .performClick()
        assertEquals(nearSatPool.poolId, inspectedPoolId)
    }

    @Test
    fun upgrade3And4_luckBanner_autopilotCountdown_andWidgetTelemetryPersistenceAndMasking() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)

        val nowMs = 1_800_000_000_000L
        val luck = formatBlockLuckSummary(blocks7d = 19, expectedBlocks7d = 18.4)
        assertNotNull(luck)
        assertEquals(103, luck!!.first)
        assertEquals("103% luck (19 / 18.4 exp)", luck.second)
        assertNull(formatBlockLuckSummary(blocks7d = 0, expectedBlocks7d = 0.0))

        assertEquals(
            "Next check ~2m 15s",
            formatAutopilotCountdownLabel(nextAutopilotSyncInSec = 150, healthTimestampMs = nowMs - 15_000L, nowMs = nowMs)
        )
        assertEquals(
            "Autopilot check due",
            formatAutopilotCountdownLabel(nextAutopilotSyncInSec = 10, healthTimestampMs = nowMs - 30_000L, nowMs = nowMs)
        )

        val staking = PoolOpsStakingTelemetry(
            stakingEnabled = true,
            activePoolsOperated = 2,
            lastBlockProducedHeight = 754_610L,
            lastBlockProducedAtMs = nowMs - 4 * 3_600_000L,
            blocksProduced24h = 3,
            blocksProduced7d = 19,
            blocksProduced30d = 76,
            expectedBlocks7d = 18.4
        )
        val harvestQueue = PoolOpsHarvestQueueTelemetry(
            eligiblePoolCount = 5,
            nextBatchCount = 4,
            remainingAfterNextBatch = 1,
            inMempoolCooldownCount = 1,
            maxPerTick = 4,
            totalAutoHarvestedMl = 4_120.5,
            nextAutopilotSyncInSec = 150
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsFleetLuckBanner(staking = staking, nowMs = nowMs)
                    PoolOpsAutopilotHarvestStrip(
                        harvestQueue = harvestQueue,
                        healthTimestampMs = nowMs - 15_000L,
                        hideBalances = false,
                        nowMs = nowMs
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("poolops_fleet_luck_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("7D LUCK 103%").assertIsDisplayed()
        composeTestRule.onNodeWithText("19 / 18.4 exp • 30d: 76 blk").assertIsDisplayed()
        composeTestRule.onNodeWithText("Last block won: #754,610 • 4h ago").assertIsDisplayed()

        composeTestRule.onNodeWithTag("poolops_autopilot_harvest_strip").assertIsDisplayed()
        composeTestRule.onNodeWithText("Next check ~2m 15s").assertIsDisplayed()
        composeTestRule.onNodeWithText("Queue: 5 • Batch: 4/4 • +1 queued • 1 cooldown • Harvested: 4,120.50 ML")
            .assertIsDisplayed()

        // Verify mergePoolOpsHealth populates widget luck, last block, autopilot sync, and Core fork fields
        val health = PoolOpsHealthSnapshot(
            timestampMs = System.currentTimeMillis(),
            nodeId = "home-node",
            status = PoolOpsNodeStatus.HEALTHY,
            sync = PoolOpsSyncTelemetry(isSynced = true, bestBlockHeight = 754_701L, peerCount = 24),
            staking = staking.copy(lastBlockProducedAtMs = System.currentTimeMillis() - 7_200_000L),
            telemetry = PoolOpsCompanionTelemetry(
                nodeDaemonReachable = true,
                walletDaemonReachable = true,
                networkPulse = PoolOpsNetworkPulseTelemetry(currentHeight = 754_701L, targetBlockTimeSec = 120),
                harvestQueue = harvestQueue.copy(nextAutopilotSyncInSec = 180)
            ),
            upgradeReadiness = PoolOpsCoreUpgradeReadiness(
                installedVersion = "v1.5.1",
                consensusForkHeight = 806_500L,
                blocksRemaining = 51_799L,
                isNodeReady = true,
                compatibilityStatus = "compatible"
            )
        )
        val merged = MintlayerAioWidgetProvider.mergePoolOpsHealth(MintlayerWidgetSnapshot(), "Home Node", health)
        assertEquals(18.4, merged.expectedBlocks7d, 0.001)
        assertEquals(754_610L, merged.lastBlockProducedHeight)
        assertEquals(1, merged.harvestRemainingAfterNextBatch)
        assertTrue(merged.nextAutopilotSyncAtMs > System.currentTimeMillis())
        assertEquals(806_500L, merged.coreConsensusForkHeight)
        assertEquals("v1.5.1", merged.coreInstalledVersion)

        val cards = MintlayerWidgetCardBuilder.buildCardItems(
            context = ctx,
            appWidgetId = 102,
            snap = merged,
            isPoolOpsLayout = true,
            sizeProfile = WidgetSizeProfile.DEFAULT
        )
        val fleetView = cards.first { it.kind == WidgetCardKind.FLEET_YIELD }.remoteViews.apply(ctx, FrameLayout(ctx))
        val luckView = fleetView.findViewById<TextView>(R.id.widget_fleet_luck_meta)
        assertEquals(View.VISIBLE, luckView.visibility)
        assertTrue("Expected Luck 103% and Last #754,610, got: ${luckView.text}", luckView.text.contains("Luck 103%") && luckView.text.contains("#754,610"))

        val harvestView = cards.first { it.kind == WidgetCardKind.HARVEST_QUEUE }.remoteViews.apply(ctx, FrameLayout(ctx))
        val autopilotView = harvestView.findViewById<TextView>(R.id.widget_harvest_autopilot_meta)
        assertEquals(View.VISIBLE, autopilotView.visibility)
        assertTrue("Expected Next check & +1 after batch, got: ${autopilotView.text}", autopilotView.text.contains("Next check") && autopilotView.text.contains("+1 after batch"))

        val nodeView = cards.first { it.kind == WidgetCardKind.NODE_SYNC_HEALTH }.remoteViews.apply(ctx, FrameLayout(ctx))
        val corePill = nodeView.findViewById<TextView>(R.id.widget_node_core_pill)
        assertEquals(View.VISIBLE, corePill.visibility)
        assertTrue("Expected Core v1.5.1 Ready and 51,799 blks, got: ${corePill.text}", corePill.text.contains("Core v1.5.1 Ready") && corePill.text.contains("51,799 blks"))

        // Privacy mode hides luck & autopilot rows on widget
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, true)
        val privateCards = MintlayerWidgetCardBuilder.buildCardItems(
            context = ctx,
            appWidgetId = 102,
            snap = merged,
            isPoolOpsLayout = true,
            sizeProfile = WidgetSizeProfile.DEFAULT
        )
        assertEquals(
            View.GONE,
            privateCards.first { it.kind == WidgetCardKind.FLEET_YIELD }.remoteViews.apply(ctx, FrameLayout(ctx))
                .findViewById<TextView>(R.id.widget_fleet_luck_meta).visibility
        )
        assertEquals(
            View.GONE,
            privateCards.first { it.kind == WidgetCardKind.HARVEST_QUEUE }.remoteViews.apply(ctx, FrameLayout(ctx))
                .findViewById<TextView>(R.id.widget_harvest_autopilot_meta).visibility
        )
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)
    }

    @Test
    fun upgrade5_poolOpsLiveEventsSection_supportsCategoryFilterChipsClearAndTapToExplorer() {
        val nowMs = 1_800_000_000_000L
        val blockTx = "aa".repeat(32)
        val events = listOf(
            PoolOpsSseEvent(
                eventId = "evt-crit-1",
                eventType = "staking_stopped",
                severity = "CRITICAL",
                timestampMs = nowMs - 60_000L,
                title = "Staking Paused on Node",
                message = "Wallet locked after reboot"
            ),
            PoolOpsSseEvent(
                eventId = "evt-blk-1",
                eventType = "block_produced",
                severity = "INFO",
                timestampMs = nowMs - 120_000L,
                poolId = "mpool1qtestpool000000000000000000000000000000000000000000",
                txHash = blockTx,
                title = "Block Produced #754,701",
                message = "Earned 151.2 ML block reward"
            ),
            PoolOpsSseEvent(
                eventId = "evt-dlg-1",
                eventType = "delegation_surge",
                severity = "HIGH",
                timestampMs = nowMs - 180_000L,
                poolId = "mpool1qtestpool000000000000000000000000000000000000000000",
                title = "Delegation Inflow (+40,000 ML)",
                message = "New stake delegated"
            )
        )
        var inspectedTarget: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsLiveEventsSection(
                        events = events,
                        onClearEvents = {},
                        nowMs = nowMs,
                        onInspectEntity = { inspectedTarget = it }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("poolops_events_filter_ALL").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_events_filter_ALERTS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_events_filter_BLOCKS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_events_filter_DELEGATIONS").assertIsDisplayed()

        // Filter to BLOCKS -> only block event visible; tapping it inspects txHash in Explorer
        composeTestRule.onNodeWithTag("poolops_events_filter_BLOCKS").performClick()
        composeTestRule.onNodeWithText("Block Produced #754,701", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Staking Paused on Node", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Delegation Inflow", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("poolops_event_card_evt-blk-1").performClick()
        assertEquals(blockTx, inspectedTarget)

        // Filter to DELEGATIONS -> only delegation event visible; tapping it inspects poolId
        composeTestRule.onNodeWithTag("poolops_events_filter_DELEGATIONS").performClick()
        composeTestRule.onNodeWithText("Delegation Inflow (+40,000 ML)", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Block Produced #754,701", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("poolops_event_card_evt-dlg-1").performClick()
        assertEquals("mpool1qtestpool000000000000000000000000000000000000000000", inspectedTarget)
    }

    @Test
    fun upgrade6_widgetCardDeepLinks_routePoolOpsToOperatorHub_andEnforceMainActivityAllowlist() {
        val fleetIntent = MintlayerWidgetCardBuilder.buildCardFillInIntent(WidgetCardKind.FLEET_YIELD, isPaired = true)
        assertEquals(2 to 1, MainActivity.resolveWidgetNavigationTarget(fleetIntent))

        val nodeIntent = MintlayerWidgetCardBuilder.buildCardFillInIntent(WidgetCardKind.NODE_SYNC_HEALTH, isPaired = true)
        assertEquals(2 to 1, MainActivity.resolveWidgetNavigationTarget(nodeIntent))

        val alertsIntent = MintlayerWidgetCardBuilder.buildCardFillInIntent(WidgetCardKind.FLEET_ALERTS, isPaired = true)
        assertEquals(2 to 1, MainActivity.resolveWidgetNavigationTarget(alertsIntent))

        val walletIntent = MintlayerWidgetCardBuilder.buildCardFillInIntent(WidgetCardKind.WALLET_STAKING, isPaired = true)
        assertEquals(0 to null, MainActivity.resolveWidgetNavigationTarget(walletIntent))

        val unpairedPulseIntent = MintlayerWidgetCardBuilder.buildCardFillInIntent(WidgetCardKind.NETWORK_PULSE, isPaired = false)
        assertEquals(6 to null, MainActivity.resolveWidgetNavigationTarget(unpairedPulseIntent))

        // Untrusted / out-of-range nav index must be rejected by MainActivity allowlist
        val invalidNav = Intent().apply {
            putExtra(MintlayerAioWidgetProvider.EXTRA_WIDGET_TARGET_NAV_INDEX, 99)
        }
        assertNull(MainActivity.resolveWidgetNavigationTarget(invalidNav))
    }

    @Test
    fun upgrade7_summarizePoolOpsPools_sanitizesNonFiniteTelemetryAndRanksAlertSeverity() {
        val mixedPools = listOf(
            PoolOpsPoolSnapshot(
                poolId = "mpool1qalpha00000000000000000000000000000000000000000000",
                poolName = "Alpha Pool",
                role = "OPERATED",
                totalStakedMl = 600_000.0,
                saturationPercent = 108.4,
                blocksProduced24h = 2,
                rewardsEarned24hMl = 120.5,
                healthFlags = listOf("NEAR_SATURATION", "OVERSATURATED")
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qbeta000000000000000000000000000000000000000000000",
                poolName = "Beta Pool",
                role = "OPERATED",
                totalStakedMl = Double.NaN,
                saturationPercent = 91.2,
                blocksProduced24h = 1,
                rewardsEarned24hMl = Double.POSITIVE_INFINITY,
                healthFlags = listOf("NEAR_SATURATION", "LOW_PEERS")
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qgamma00000000000000000000000000000000000000000000",
                poolName = "Gamma Watched",
                role = "WATCHED",
                isDecommissioned = true,
                statusLabel = "UNBONDING_LOCK",
                unbondingBlocksRemaining = 1_200L,
                totalStakedMl = -10.0,
                saturationPercent = Double.POSITIVE_INFINITY,
                blocksProduced24h = 0,
                rewardsEarned24hMl = -5.0,
                healthFlags = listOf("DECOMMISSIONED", "UNBONDING")
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qdelta00000000000000000000000000000000000000000000",
                poolName = "Delta Pool",
                role = "OPERATED",
                totalStakedMl = 100_000.0,
                saturationPercent = -5.0,
                blocksProduced24h = 0,
                rewardsEarned24hMl = 10.0
            )
        )

        val summary = summarizePoolOpsPools(mixedPools)
        assertEquals(4, summary.totalPools)
        assertEquals(3, summary.operatedCount)
        assertEquals(1, summary.watchedCount)
        assertEquals(700_000.0, summary.totalStakedMl, 0.001)
        assertEquals(3, summary.blocks24h)
        assertEquals(130.5, summary.rewards24hMl, 0.001)
        assertEquals(108.4, summary.maxSaturationPct, 0.001)
        assertEquals(1, summary.oversaturatedCount)
        assertEquals(1, summary.nearSaturationCount)
        assertEquals(1, summary.unbondingCount)
        assertEquals(1, summary.decommissionedCount)
        // Companion-redundant NEAR_SATURATION / OVERSATURATED / DECOMMISSIONED / UNBONDING flags must not double-count;
        // only Beta Pool's separate LOW_PEERS flag counts as an additional flagged pool.
        assertEquals(1, summary.healthFlagPoolCount)
        assertEquals(PoolOpsPoolsAlertTone.CRITICAL, summary.alertTone)

        val redundantFlagsOnlySummary = summarizePoolOpsPools(
            listOf(
                PoolOpsPoolSnapshot(
                    poolId = "mpool1qnearonly00000000000000000000000000000000000000000",
                    poolName = "Near Sat Companion Pool",
                    saturationPercent = 90.0,
                    healthFlags = listOf("NEAR_SATURATION")
                )
            )
        )
        assertEquals(0, redundantFlagsOnlySummary.healthFlagPoolCount)
        assertEquals(1, redundantFlagsOnlySummary.nearSaturationCount)
        assertEquals(PoolOpsPoolsAlertTone.WARNING, redundantFlagsOnlySummary.alertTone)

        val warningSummary = summarizePoolOpsPools(
            listOf(
                PoolOpsPoolSnapshot(
                    poolId = "mpool1qwarn000000000000000000000000000000000000000000000",
                    poolName = "Near Sat Pool",
                    saturationPercent = 88.5
                )
            )
        )
        assertEquals(PoolOpsPoolsAlertTone.WARNING, warningSummary.alertTone)
        assertEquals(1, warningSummary.nearSaturationCount)

        val healthySummary = summarizePoolOpsPools(
            listOf(
                PoolOpsPoolSnapshot(
                    poolId = "mpool1qok00000000000000000000000000000000000000000000000",
                    poolName = "Healthy Pool",
                    totalStakedMl = 250_000.0,
                    saturationPercent = 41.7
                )
            )
        )
        assertEquals(PoolOpsPoolsAlertTone.NORMAL, healthySummary.alertTone)
        assertEquals(41.7, healthySummary.maxSaturationPct, 0.001)
    }

    @Test
    fun upgrade8a_poolOpsPoolsSection_defaultsExpandedForUpToTwoPools_andCollapsesOnToggle() {
        val pools = listOf(
            PoolOpsPoolSnapshot(
                poolId = "mpool1qpool100000000000000000000000000000000000000000000",
                poolName = "Pool One",
                totalStakedMl = 450_000.0,
                saturationPercent = 75.0,
                blocksProduced24h = 1,
                rewardsEarned24hMl = 55.0
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qpool200000000000000000000000000000000000000000000",
                poolName = "Pool Two",
                totalStakedMl = 300_000.0,
                saturationPercent = 50.0,
                blocksProduced24h = 2,
                rewardsEarned24hMl = 110.0
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsPoolsSection(pools = pools, hideBalances = false)
                }
            }
        }

        composeTestRule.onNodeWithText("OPERATED & MONITORED POOLS (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("HIDE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_pool_row_${pools[0].poolId}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_pool_row_${pools[1].poolId}").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("poolops_pools_collapsed_summary").fetchSemanticsNodes().size
        )

        // Collapse via header toggle
        composeTestRule.onNodeWithTag("poolops_pools_toggle_btn").performClick()
        composeTestRule.onNodeWithText("SHOW").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_pools_collapsed_summary").assertIsDisplayed()
        composeTestRule.onNodeWithText("750,000 ML • 2 pools", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("All healthy • Max sat 75.0%", substring = true).assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("poolops_pool_row_${pools[0].poolId}").fetchSemanticsNodes().size
        )
    }

    @Test
    fun upgrade8b_poolOpsPoolsSection_autoCollapsesAboveTwo_masksHiddenBalances_andExpandsOnTap() {
        val pools = listOf(
            PoolOpsPoolSnapshot(
                poolId = "mpool1qover100000000000000000000000000000000000000000000",
                poolName = "Pool Alpha",
                role = "OPERATED",
                totalStakedMl = 1_450_000.0,
                saturationPercent = 112.4,
                blocksProduced24h = 2,
                rewardsEarned24hMl = 220.4
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qnorm200000000000000000000000000000000000000000000",
                poolName = "Pool Beta",
                role = "OPERATED",
                totalStakedMl = 500_000.0,
                saturationPercent = 83.3,
                blocksProduced24h = 1,
                rewardsEarned24hMl = 100.0
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qwatch30000000000000000000000000000000000000000000",
                poolName = "Pool Gamma",
                role = "WATCHED",
                totalStakedMl = 500_000.0,
                saturationPercent = 83.3,
                blocksProduced24h = 0,
                rewardsEarned24hMl = 0.0
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsPoolsSection(pools = pools, hideBalances = true)
                }
            }
        }

        // Auto-collapsed when > 2 pools, masking balances while surfacing oversat alert
        composeTestRule.onNodeWithText("SHOW").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_pools_collapsed_summary").assertIsDisplayed()
        composeTestRule.onNodeWithText("•••• ML • 3 pools (2 op / 1 watched)", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("24h: 3 blk (+•••• ML)", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("1 oversat", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Tap to expand").assertIsDisplayed()
        composeTestRule.onNodeWithText("2,450,000", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("320.4", substring = true).assertDoesNotExist()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("poolops_pool_row_${pools[0].poolId}").fetchSemanticsNodes().size
        )

        // Tap collapsed summary card -> expands all 3 pool rows
        composeTestRule.onNodeWithTag("poolops_pools_collapsed_summary").performClick()
        composeTestRule.onNodeWithText("HIDE").assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("poolops_pools_collapsed_summary").fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithTag("poolops_pool_row_${pools[0].poolId}").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_pool_row_${pools[1].poolId}").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_pool_row_${pools[2].poolId}").performScrollTo().assertIsDisplayed()

        // Tap header toggle -> collapses back
        composeTestRule.onNodeWithTag("poolops_pools_toggle_btn").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("poolops_pools_collapsed_summary").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun upgrade9_walletDossier_displaysPoolPledgesFundedOnlyForOperatorWalletsWithoutInflatingTotalControlled() {
        val operatorHotWallet = com.example.data.model.WalletSummary(
            address = "mtc1qxw3ja0000000000000000000000000000000000000006ehppz",
            liquidBalanceMl = 7.27,
            lockedBalanceMl = 0.0,
            stakedBalanceMl = 6_086_097.28,
            totalControlledMl = 6_086_104.55,
            estimatedBalance = 6_086_104.55,
            totalReceivedMl = 6_564_000.0,
            totalSentMl = 0.0,
            totalStakedHistoricalMl = 6_083_982.64,
            totalUnstakedMl = 0.0,
            netStakingRewardsMl = 2_214.64,
            totalPoolPledgesFundedMl = 480_000.0,
            fundedPoolPledgeCount = 12
        )
        val retailWallet = operatorHotWallet.copy(
            address = "mtc1qretail0000000000000000000000000000000000000000000",
            totalPoolPledgesFundedMl = 0.0,
            fundedPoolPledgeCount = 0
        )
        val directPoolEntity = operatorHotWallet.copy(
            address = "mpool1qpoolentity0000000000000000000000000000000000000",
            totalPoolPledgesFundedMl = 40_000.0,
            fundedPoolPledgeCount = 1
        )
        val activeWallet = androidx.compose.runtime.mutableStateOf(operatorHotWallet)

        composeTestRule.setContent {
            MyApplicationTheme {
                com.example.ui.dialogs.WalletDetailBottomSheet(
                    wallet = activeWallet.value,
                    onDismiss = {},
                    onSaveWallet = { _, _, _, _, _ -> },
                    onRemoveWallet = {}
                )
            }
        }

        // 1. Operator hot wallet renders WALLET OVERVIEW header and POOL PLEDGES FUNDED without adding it to TOTAL CONTROLLED ML
        composeTestRule.onNodeWithText("WALLET OVERVIEW").assertIsDisplayed()
        composeTestRule.onNodeWithText("DEEP DIVE WALLET DOSSIER").assertDoesNotExist()
        composeTestRule.onNodeWithTag("deep_dive_total_controlled_box").assertIsDisplayed()
        composeTestRule.onNodeWithText("6,086,104.55 ML").assertIsDisplayed()
        composeTestRule.onNodeWithTag("deep_dive_pool_pledges_funded_box").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("POOL PLEDGES FUNDED").assertIsDisplayed()
        composeTestRule.onNodeWithText("480,000.00 ML").assertIsDisplayed()
        composeTestRule.onNodeWithText("12 Pool(s) Launched • Held by mpool1 / Cold Decomm (excl. from Controlled)")
            .assertIsDisplayed()

        // 2. Retail wallet with 0 pool pledges hides POOL PLEDGES FUNDED cleanly
        activeWallet.value = retailWallet
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("deep_dive_pool_pledges_funded_box").fetchSemanticsNodes().size
        )

        // 3. Direct mpool1 lookup never shows redundant POOL PLEDGES FUNDED box
        activeWallet.value = directPoolEntity
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("deep_dive_pool_pledges_funded_box").fetchSemanticsNodes().size
        )
    }

    @Test
    fun upgrade10_poolOperatorSuiteNotice_canBeClosedPersistedAndRestored() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        com.example.ui.screens.PoolOperatorNoticePrefs.setCompanionNoticeDismissed(app, false)
        val vm = com.example.ui.viewmodel.MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        val remountEpoch = androidx.compose.runtime.mutableStateOf(0)
        try {
            composeTestRule.setContent {
                MyApplicationTheme {
                    androidx.compose.runtime.key(remountEpoch.value) {
                        com.example.ui.screens.PoolOperatorHubScreen(viewModel = vm)
                    }
                }
            }

            // Initially visible with Close button
            composeTestRule.onNodeWithTag("pool_operator_companion_notice_card").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pool_operator_companion_notice_close_btn").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()

            // Card dismissed & persisted in SharedPreferences; 2-tier custody card stays visible
            assertEquals(
                0,
                composeTestRule.onAllNodesWithTag("pool_operator_companion_notice_card").fetchSemanticsNodes().size
            )
            assertTrue(com.example.ui.screens.PoolOperatorNoticePrefs.isCompanionNoticeDismissed(app))
            composeTestRule.onNodeWithTag("pool_operator_separation_card").assertIsDisplayed()

            // Fresh composition remount must keep the notice hidden from persisted SharedPreferences
            remountEpoch.value = 1
            composeTestRule.waitForIdle()
            assertEquals(
                0,
                composeTestRule.onAllNodesWithTag("pool_operator_companion_notice_card").fetchSemanticsNodes().size
            )
            composeTestRule.onNodeWithTag("pool_operator_separation_card").assertIsDisplayed()

            // Restore link at bottom brings the intro card back and clears persisted flag
            composeTestRule.onNodeWithTag("pool_operator_hub_screen")
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("pool_operator_restore_notice_btn"))
            composeTestRule.onNodeWithTag("pool_operator_restore_notice_btn").assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()

            assertEquals(false, com.example.ui.screens.PoolOperatorNoticePrefs.isCompanionNoticeDismissed(app))
            composeTestRule.onNodeWithTag("pool_operator_hub_screen")
                .performScrollToNode(androidx.compose.ui.test.hasTestTag("pool_operator_companion_notice_card"))
            composeTestRule.onNodeWithTag("pool_operator_companion_notice_card").assertIsDisplayed()

            // Fresh composition remount after restore keeps the intro card visible
            remountEpoch.value = 2
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("pool_operator_companion_notice_card").assertIsDisplayed()
        } finally {
            com.example.ui.screens.PoolOperatorNoticePrefs.setCompanionNoticeDismissed(app, false)
            vm.closeForTest()
        }
    }

    @Test
    fun upgrade11_poolOpsSummaryUsesFleetBlocks24h_formatsSaturationBoundary_andDisplaysTotalBlocks() {
        // 1. Saturation boundary formatter prevents 99.99% vs 100.01%/100.05% colliding as "100.0%"
        assertEquals("99.99%", formatPoolOpsSaturationPct(99.99))
        assertEquals("99.95%", formatPoolOpsSaturationPct(99.95))
        assertEquals("99.9%", formatPoolOpsSaturationPct(99.94))
        assertEquals("100.0%", formatPoolOpsSaturationPct(100.0))
        assertEquals("100.01%", formatPoolOpsSaturationPct(100.01))
        assertEquals("100.05%", formatPoolOpsSaturationPct(100.05))
        assertEquals("100.1%", formatPoolOpsSaturationPct(100.06))
        assertEquals("99.99%", formatPoolOpsSaturationPct(99.999))
        assertEquals("100.01%", formatPoolOpsSaturationPct(100.001))
        assertEquals("0.0%", formatPoolOpsSaturationPct(Double.NaN))

        // 2. Authoritative fleetBlocks24h overrides rounded-to-zero or rounded-up operated pool sums
        val legacyZeroRoundedPools = (1..11).map { idx ->
            PoolOpsPoolSnapshot(
                poolId = "mpool1qop${idx.toString().padStart(2, '0')}000000000000000000000000000000000000000000",
                poolName = "Pool #${idx.toString().padStart(2, '0')}",
                role = "OPERATED",
                totalStakedMl = 599_990.0,
                saturationPercent = 99.99,
                blocksProduced24h = 0,
                rewardsEarned24hMl = 0.0
            )
        }
        val legacySummary = summarizePoolOpsPools(legacyZeroRoundedPools, fleetBlocks24h = 5)
        assertEquals(5, legacySummary.blocks24h)

        val legacyOverRoundedPools = legacyZeroRoundedPools.map { it.copy(blocksProduced24h = 1) }
        val overRoundedSummary = summarizePoolOpsPools(legacyOverRoundedPools, fleetBlocks24h = 6)
        assertEquals(6, overRoundedSummary.blocks24h)

        // Mixed operated + watched preserves watched blocks alongside authoritative fleet 24h count
        val mixedWithWatched = legacyZeroRoundedPools.take(2) + PoolOpsPoolSnapshot(
            poolId = "mpool1qwatched000000000000000000000000000000000000000000",
            poolName = "Watched Pool",
            role = "WATCHED",
            blocksProduced24h = 2
        )
        assertEquals(7, summarizePoolOpsPools(mixedWithWatched, fleetBlocks24h = 5).blocks24h)

        // Watched-only list ignores operated fleetBlocks24h
        val watchedOnly = listOf(
            PoolOpsPoolSnapshot(
                poolId = "mpool1qwatchedonly00000000000000000000000000000000000000",
                poolName = "Watched Only",
                role = "WATCHED",
                blocksProduced24h = 2
            )
        )
        assertEquals(2, summarizePoolOpsPools(watchedOnly, fleetBlocks24h = 9).blocks24h)

        // 3. UI renders exact 99.99% vs 100.01% saturation, collapsed authoritative 24h count, and lifetime Total blocks
        val uiPools = listOf(
            PoolOpsPoolSnapshot(
                poolId = "mpool1qp500000000000000000000000000000000000000000000000",
                poolName = "Pool #05",
                role = "OPERATED",
                totalStakedMl = 599_990.0,
                operatorPledgeMl = 40_000.0,
                delegatedBalanceMl = 559_990.0,
                saturationPercent = 99.99,
                blocksProduced24h = 0,
                blocksProduced7d = 0,
                blocksSignedTotal = 0
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qp600000000000000000000000000000000000000000000000",
                poolName = "Pool #06",
                role = "OPERATED",
                totalStakedMl = 600_103.0,
                operatorPledgeMl = 40_007.5,
                delegatedBalanceMl = 559_990.0,
                saturationPercent = 100.01,
                blocksProduced24h = 1,
                blocksProduced7d = 1,
                blocksSignedTotal = 4
            ),
            PoolOpsPoolSnapshot(
                poolId = "mpool1qp100000000000000000000000000000000000000000000000",
                poolName = "Pool #01",
                role = "OPERATED",
                isDecommissioned = true,
                statusLabel = "UNBONDING_LOCK",
                totalStakedMl = 40_225.48,
                operatorPledgeMl = 40_225.48,
                saturationPercent = 6.7,
                blocksProduced24h = 0,
                blocksProduced7d = 0,
                blocksSignedTotal = 2
            )
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsPoolsSection(
                        pools = uiPools,
                        hideBalances = false,
                        fleetBlocks24h = 5
                    )
                }
            }
        }

        // Auto-collapsed (>2 pools) surfaces authoritative fleetBlocks24h = 5
        composeTestRule.onNodeWithTag("poolops_pools_collapsed_summary").assertIsDisplayed()
        composeTestRule.onNodeWithText("24h: 5 blk", substring = true).assertIsDisplayed()

        // Expand and verify 99.99% vs 100.01% and Total lifetime blocks
        composeTestRule.onNodeWithTag("poolops_pools_collapsed_summary").performClick()
        composeTestRule.onNodeWithText("Saturation 99.99%", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Saturation 100.01%", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Total: 4 blk", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Total: 2 blk", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun upgrade12_autoFillRedistributionCard_poolRowFlow_andWidgetPersistenceAndMasking() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AppPrivacyAndLockStore.setAppLockEnabled(ctx, false)
        AppPrivacyAndLockStore.setHideBalancesEnabled(ctx, false)

        val nowMs = 1_797_012_000_000L // 2026-12-11T18:00:00Z approx
        val strategy = PoolOpsRewardStrategyTelemetry(
            mode = "auto_fill_pools",
            launchBehavior = "manual_hold",
            autoFillPhase = "filling_pool",
            autoFillPoolSelection = "lowest_saturation",
            autoFillTargetSaturationPct = 100.0,
            autoFillTargetCapMl = 599_990.0,
            autoFillMinBatchMl = 500.0,
            harvestThresholdMl = 100.0,
            autoFillActivePoolId = "mpool1qpool05",
            autoFillActivePoolLabel = "Pool #05",
            autoFillActivePoolSaturationPct = 88.4,
            autoFillRemainingToTargetMl = 69_600.0,
            autoFillTotalFleetRemainingMl = 69_600.0,
            autoFillTotalStakedMl = 12_400.0,
            autoFillLastStakedAt = "2026-12-11T17:20:00.000Z",
            nextPoolNumber = 12,
            nextPoolReserveMl = 4_200.0,
            nextPoolRequiredMl = 40_025.0,
            nextPoolProgressPct = 10.5,
            stagingSpendableMl = 850.0,
            flowHarvestedOutMl = 15_200.0,
            flowHarvestedOutCount = 14,
            flowLastHarvestOutAt = "2026-12-11T17:55:00.000Z",
            flowMaturingHarvestMl = 1_950.0,
            flowMaturingHarvestCount = 2,
            flowNextMaturingBlocks = 3_120L,
            flowAutoFilledInMl = 12_400.0,
            flowAutoFilledInCount = 9,
            flowRecentTransfers = listOf(
                PoolOpsRedistributionTransfer(
                    id = "af-in-1",
                    direction = "auto_fill_in",
                    timestamp = "2026-12-11T17:20:00.000Z",
                    poolLabel = "Pool #05",
                    amountMl = 1_500.0,
                    txHash = "aa11"
                ),
                PoolOpsRedistributionTransfer(
                    id = "af-out-1",
                    direction = "harvest_out",
                    timestamp = "2026-12-11T16:10:00.000Z",
                    poolLabel = "Pool #02",
                    amountMl = 620.5,
                    txHash = "bb22"
                )
            )
        )
        val highThresholdIdle = strategy.copy(
            harvestThresholdMl = 560_000.0,
            autoFillActivePoolLabel = "Pool #09",
            autoFillActivePoolSaturationPct = 71.0,
            autoFillPoolSelection = "selected_pool",
            flowHarvestedOutCount = 0,
            flowHarvestedOutMl = 0.0,
            flowMaturingHarvestMl = 0.0,
            flowAutoFilledInMl = 0.0,
            stagingSpendableMl = 0.0,
            flowRecentTransfers = emptyList()
        )
        val targetPool = PoolOpsPoolSnapshot(
            poolId = "mpool1qpool05",
            poolName = "Pool #05",
            role = "OPERATED",
            totalStakedMl = 530_400.0,
            saturationPercent = 88.4,
            isAutoFillTarget = true,
            autoFilledInMl = 12_400.0
        )
        val sourcePool = PoolOpsPoolSnapshot(
            poolId = "mpool1qpool02",
            poolName = "Pool #02",
            role = "OPERATED",
            totalStakedMl = 600_120.0,
            saturationPercent = 100.02,
            isAutoFillTarget = false,
            harvestedOutMl = 4_800.0,
            maturingOutMl = 950.0
        )

        val hideState = androidx.compose.runtime.mutableStateOf(false)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsAutoFillRedistributionCard(
                        strategy = strategy,
                        hideBalances = hideState.value,
                        nowMs = nowMs
                    )
                    PoolOpsAutoFillRedistributionCard(
                        strategy = highThresholdIdle,
                        hideBalances = hideState.value,
                        nowMs = nowMs
                    )
                    PoolOpsPoolRowCard(pool = targetPool, hideBalances = hideState.value)
                    PoolOpsPoolRowCard(pool = sourcePool, hideBalances = hideState.value)
                }
            }
        }

        // Visible mode: progress, 4 flow tiles, high-threshold note, TARGET badge, and per-pool Flow line
        composeTestRule.onNodeWithText("Filling Pool #05 (Lowest Sat.) • 88.4% → 100%", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("15,200 ML").assertIsDisplayed()
        composeTestRule.onNodeWithText("1,950 ML").assertIsDisplayed()
        composeTestRule.onNodeWithText("12,400 ML").assertIsDisplayed()
        composeTestRule.onNodeWithText("560,000 ML", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("TARGET").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Flow: Auto-Fill +12,400 ML", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Flow: Out -4,800 ML • 10d Lock 950 ML", substring = true).performScrollTo().assertIsDisplayed()

        // Expand recent transfers drawer
        composeTestRule.onNodeWithTag("poolops_autofill_transfers_toggle").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("poolops_autofill_transfers_list").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("+1,500.00 ML").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("-620.50 ML").performScrollTo().assertIsDisplayed()

        // Hide balances mode masks all ML amounts, pool names in transfers, and hides high-threshold note
        hideState.value = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Filling Target (Lowest Sat.)", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("15,200 ML", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("+1,500.00 ML", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("560,000 ML", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Flow: Auto-Fill ••••", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Flow: In ••••", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Flow: Out •••• • Lock ••••", substring = true).performScrollTo().assertIsDisplayed()

        // Widget mergePoolOpsHealth + store round-trip + clearPoolOpsFields + deep-link route
        val health = PoolOpsHealthSnapshot(
            timestampMs = nowMs,
            nodeId = "home-node",
            status = PoolOpsNodeStatus.HEALTHY,
            sync = PoolOpsSyncTelemetry(isSynced = true, bestBlockHeight = 792_180L, peerCount = 24),
            staking = PoolOpsStakingTelemetry(stakingEnabled = true, activePoolsOperated = 11),
            telemetry = PoolOpsCompanionTelemetry(
                nodeDaemonReachable = true,
                walletDaemonReachable = true,
                rewardStrategy = strategy
            )
        )
        val merged = MintlayerAioWidgetProvider.mergePoolOpsHealth(MintlayerWidgetSnapshot(), "Home Node", health)
        MintlayerAioWidgetStore.save(ctx, merged)
        val restored = MintlayerAioWidgetStore.load(ctx)
        assertEquals("auto_fill_pools", restored.rewardStrategyMode)
        assertEquals("filling_pool", restored.autoFillPhase)
        assertEquals("Pool #05", restored.autoFillActivePoolLabel)
        assertEquals(88.4, restored.autoFillActivePoolSaturationPct, 0.01)
        assertEquals(69_600.0, restored.autoFillRemainingToTargetMl, 0.01)
        assertEquals(12_400.0, restored.autoFillTotalStakedMl, 0.01)
        assertEquals(15_200.0, restored.autoFillHarvestedOutMl, 0.01)
        assertEquals(1_950.0, restored.autoFillMaturingHarvestMl, 0.01)
        assertEquals(3_120L, restored.autoFillNextMaturingBlocks)
        assertEquals(850.0, restored.autoFillStagingSpendableMl, 0.01)
        assertTrue(restored.autoFillLastStakedAtMs > 0L)
        assertTrue(restored.autoFillLastHarvestOutAtMs > 0L)

        // Deep-link fill-in intent routes AUTO_FILL_STRATEGY card to Pool Operator Hub (2, 1)
        val afIntent = MintlayerWidgetCardBuilder.buildCardFillInIntent(WidgetCardKind.AUTO_FILL_STRATEGY, isPaired = true)
        assertEquals(2 to 1, MainActivity.resolveWidgetNavigationTarget(afIntent))

        // Audit regression: 99.99% optimal saturation on widget MUST NOT falsely round to 100.0%
        val nearCapSnap = restored.copy(autoFillActivePoolSaturationPct = 99.99)
        val nearCapCard = MintlayerWidgetCardBuilder.buildCardItems(
            context = ctx,
            appWidgetId = 109,
            snap = nearCapSnap,
            isPoolOpsLayout = true,
            sizeProfile = WidgetSizeProfile.DEFAULT
        ).first { it.kind == WidgetCardKind.AUTO_FILL_STRATEGY }
            .remoteViews.apply(ctx, FrameLayout(ctx))
        val nearCapPill = nearCapCard.findViewById<TextView>(R.id.widget_autofill_target_pill).text.toString()
        assertTrue("Expected 99.99% in widget pill, got: $nearCapPill", nearCapPill.contains("99.99%"))

        // clearPoolOpsFields wipes Auto-Fill snapshot fields cleanly
        val cleared = MintlayerAioWidgetProvider.clearPoolOpsFields(restored)
        assertEquals("", cleared.rewardStrategyMode)
        assertEquals("", cleared.autoFillActivePoolLabel)
        assertEquals(0.0, cleared.autoFillTotalStakedMl, 0.001)
        assertEquals(0.0, cleared.autoFillHarvestedOutMl, 0.001)
        assertEquals(0L, cleared.autoFillLastStakedAtMs)
    }

    @Test
    fun upgrade13_poolOpsHealthFlags_suppressRedundantSaturationBadges_andStandaloneOversaturatedState() {
        // 1. Pure filter helper: suppresses NEAR_SATURATION/OVERSATURATED when bar shows saturation or pool is decommissioned,
        //    preserves unrelated operational flags (e.g. LOW_PEERS), deduplicates case-insensitively, and handles fallback payloads.
        val oversatLegacyFlagPool = PoolOpsPoolSnapshot(
            poolId = "mpool1qoverlegacy000000000000000000000000000000000000000",
            poolName = "Pool #09",
            role = "OPERATED",
            totalStakedMl = 600_442.0,
            operatorPledgeMl = 40_030.0,
            delegatedBalanceMl = 559_990.0,
            saturationPercent = 100.07,
            healthFlags = listOf("NEAR_SATURATION")
        )
        assertEquals(emptyList<String>(), resolveVisiblePoolOpsHealthFlags(oversatLegacyFlagPool))

        val oversatNewFlagPool = oversatLegacyFlagPool.copy(
            poolId = "mpool1qovernew000000000000000000000000000000000000000000",
            poolName = "Pool #10",
            healthFlags = listOf("OVERSATURATED", "low_peers", "LOW_PEERS")
        )
        assertEquals(listOf("LOW_PEERS"), resolveVisiblePoolOpsHealthFlags(oversatNewFlagPool))

        val nearSatWithPeerFlagPool = PoolOpsPoolSnapshot(
            poolId = "mpool1qnearflag00000000000000000000000000000000000000000",
            poolName = "Pool #11",
            role = "OPERATED",
            saturationPercent = 91.2,
            healthFlags = listOf("NEAR_SATURATION", "LOW_PEERS")
        )
        assertEquals(listOf("LOW_PEERS"), resolveVisiblePoolOpsHealthFlags(nearSatWithPeerFlagPool))

        val decommWithStaleSatFlag = PoolOpsPoolSnapshot(
            poolId = "mpool1qdecommsat0000000000000000000000000000000000000000",
            poolName = "Pool #01",
            role = "OPERATED",
            isDecommissioned = true,
            statusLabel = "UNBONDING_LOCK",
            saturationPercent = 100.2,
            healthFlags = listOf("decommissioned", "NEAR_SATURATION", "OVERSATURATED")
        )
        assertEquals(listOf("DECOMMISSIONED"), resolveVisiblePoolOpsHealthFlags(decommWithStaleSatFlag))
        assertEquals(0, summarizePoolOpsPools(listOf(decommWithStaleSatFlag)).healthFlagPoolCount)

        // Fallback payload omitting numeric saturation (0.0) still drops NEAR_SATURATION when OVERSATURATED is present
        val fallbackZeroSat = PoolOpsPoolSnapshot(
            poolId = "mpool1qfallback00000000000000000000000000000000000000000",
            poolName = "Pool Fallback",
            saturationPercent = 0.0,
            healthFlags = listOf("NEAR_SATURATION", "OVERSATURATED")
        )
        assertEquals(listOf("OVERSATURATED"), resolveVisiblePoolOpsHealthFlags(fallbackZeroSat))

        // 2. Standalone MintlayerStakingMath.resolvePoolStatusLabel distinguishes OVERSATURATED (>= 100%) vs NEAR SATURATION (85..99.99%)
        assertEquals(
            "OVERSATURATED",
            com.example.data.model.MintlayerStakingMath.resolvePoolStatusLabel(
                operatorPledgeMl = 40_000.0,
                marginPercent = 0.0,
                saturationPercent = 100.0,
                isDecommissioned = false
            )
        )
        assertEquals(
            "OVERSATURATED",
            com.example.data.model.MintlayerStakingMath.resolvePoolStatusLabel(
                operatorPledgeMl = 40_000.0,
                marginPercent = 0.0,
                saturationPercent = 100.1,
                isDecommissioned = false
            )
        )
        assertEquals(
            "NEAR SATURATION",
            com.example.data.model.MintlayerStakingMath.resolvePoolStatusLabel(
                operatorPledgeMl = 40_000.0,
                marginPercent = 0.0,
                saturationPercent = 99.99,
                isDecommissioned = false
            )
        )

        // 3. Compose UI verification: PoolOpsPoolRowCard renders bar status ONCE with zero contradictory/duplicate yellow chips
        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PoolOpsPoolRowCard(pool = oversatLegacyFlagPool)
                    PoolOpsPoolRowCard(pool = oversatNewFlagPool)
                    PoolOpsPoolRowCard(pool = nearSatWithPeerFlagPool)
                }
            }
        }

        // Pool #09 & #10 (100.07%): exactly 2 OVERSATURATED labels (one per bar, zero duplicate chips),
        // and only 1 NEAR SATURATION label total (on Pool #11's bar, zero yellow chip under Pool #09/#10 or #11)
        assertEquals(
            2,
            composeTestRule.onAllNodesWithText("OVERSATURATED").fetchSemanticsNodes().size
        )
        assertEquals(
            1,
            composeTestRule.onAllNodesWithText("NEAR SATURATION").fetchSemanticsNodes().size
        )
        // Non-saturation operational chip LOW PEERS still renders cleanly on Pool #10 and Pool #11
        assertEquals(
            2,
            composeTestRule.onAllNodesWithText("LOW PEERS").fetchSemanticsNodes().size
        )
    }
}
