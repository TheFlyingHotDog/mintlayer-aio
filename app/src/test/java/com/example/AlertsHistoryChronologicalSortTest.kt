package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.BackgroundAlertRecord
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRuleStore
import com.example.data.model.AlertTransactionType
import com.example.data.model.NetworkType
import com.example.data.model.SurveillanceAlert
import com.example.data.model.WalletLabelType
import com.example.data.repository.MintlayerRepository
import com.example.ui.screens.AlertHistoryEntry
import com.example.ui.screens.AlertHistorySortOrder
import com.example.ui.screens.AlertsScreen
import com.example.ui.screens.buildAlertHistoryEntries
import com.example.ui.screens.matchesBackgroundAlertFilter
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlertsHistoryChronologicalSortTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun onChainAlertRuleStore_loadAndAppend_sortTriggeredHistoryNewestFirstAndKeep50Newest() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("onchain_alert_rules_v1", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        // Seed legacy unsorted JSON in SharedPreferences (oldest before newest)
        val unsortedJson = JSONArray().apply {
            put(JSONObject().apply {
                put("id", "legacy_old")
                put("ruleId", "r1")
                put("category", OnChainAlertCategory.STAKING_REWARDS.name)
                put("title", "Old Staking Alert")
                put("summary", "Old summary")
                put("timestampMs", 1_700_000_000_000L)
            })
            put(JSONObject().apply {
                put("id", "legacy_newest")
                put("ruleId", "r1")
                put("category", OnChainAlertCategory.STAKING_REWARDS.name)
                put("title", "Newest Staking Alert")
                put("summary", "Newest summary")
                put("timestampMs", 1_700_000_900_000L)
            })
            put(JSONObject().apply {
                put("id", "legacy_mid")
                put("ruleId", "r1")
                put("category", OnChainAlertCategory.WALLET_TX.name)
                put("title", "Mid Wallet Alert")
                put("summary", "Mid summary")
                put("timestampMs", 1_700_000_500_000L)
            })
        }
        prefs.edit().putString("bg_triggered_history_json_v1", unsortedJson.toString()).commit()

        val loaded = OnChainAlertRuleStore.loadTriggeredHistory(ctx)
        assertEquals(
            "loadTriggeredHistory must normalize legacy unsorted records to newest-first",
            listOf("legacy_newest", "legacy_mid", "legacy_old"),
            loaded.map { it.id }
        )

        // Append 55 out-of-order records and ensure newest 50 survive in strictly descending timestamp order
        val batch = (1..55).map { idx ->
            val ts = if (idx % 2 == 0) 1_700_100_000_000L + idx * 1000L else 1_700_050_000_000L + idx * 1000L
            BackgroundAlertRecord(
                id = "rec_$idx",
                ruleId = "r1",
                category = OnChainAlertCategory.STAKING_REWARDS,
                title = "Alert $idx",
                summary = "Summary $idx",
                timestampMs = ts
            )
        }
        OnChainAlertRuleStore.appendTriggeredHistory(ctx, batch)

        val afterAppend = OnChainAlertRuleStore.loadTriggeredHistory(ctx)
        assertEquals(50, afterAppend.size)
        val timestamps = afterAppend.map { it.timestampMs }
        assertEquals(
            "appendTriggeredHistory must keep records sorted newest-first",
            timestamps.sortedDescending(),
            timestamps
        )
        assertTrue(
            "appendTriggeredHistory must retain the very newest record rather than dropping it",
            afterAppend.first().timestampMs == batch.maxOf { it.timestampMs }
        )
    }

    @Test
    fun mintlayerRepository_emitCustomAlert_maintainsNewestFirstOrderWhenBatchArrivesNewestFirst() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        val repoJob = SupervisorJob()
        val repoScope = CoroutineScope(repoJob + Dispatchers.Unconfined)
        val repository = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = repoScope,
            autoStartSimulation = false
        )
        try {
            val batch = listOf(
                makeAlert(id = "a_300", timestampMs = 1_700_000_300_000L),
                makeAlert(id = "a_200", timestampMs = 1_700_000_200_000L),
                makeAlert(id = "a_100", timestampMs = 1_700_000_100_000L)
            )
            batch.forEach { repository.emitCustomAlert(it) }
            repository.emitCustomAlert(makeAlert(id = "a_400", timestampMs = 1_700_000_400_000L))

            assertEquals(
                "Repository alerts must stay sorted newest-first rather than reversing newest-first batches",
                listOf("a_400", "a_300", "a_200", "a_100"),
                repository.alerts.value.map { it.id }
            )
        } finally {
            repoJob.cancel()
            db.close()
        }
    }

    @Test
    fun mintlayerRepository_emitCustomAlert_retainsNewest100AlertsNotOldest() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        val repoJob = SupervisorJob()
        val repoScope = CoroutineScope(repoJob + Dispatchers.Unconfined)
        val repository = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            scope = repoScope,
            autoStartSimulation = false
        )
        try {
            for (i in 105 downTo 1) {
                repository.emitCustomAlert(
                    makeAlert(id = "alert_$i", timestampMs = 1_700_000_000_000L + i * 1_000L)
                )
            }
            val current = repository.alerts.value
            assertEquals(100, current.size)
            assertEquals("alert_105", current.first().id)
            assertEquals("alert_6", current.last().id)
        } finally {
            repoJob.cancel()
            db.close()
        }
    }

    @Test
    fun buildAlertHistoryEntries_mergesLiveAndBackgroundChronologicallyWithDeterministicTieBreak() {
        val liveNew = makeAlert(id = "live_new", timestampMs = 1_700_000_900_000L)
        val liveMidTie = makeAlert(id = "live_tie", timestampMs = 1_700_000_500_000L)
        val liveZeroTs = makeAlert(id = "live_zero", timestampMs = 0L)
        val bgOld = BackgroundAlertRecord(
            id = "bg_old",
            ruleId = "r1",
            category = OnChainAlertCategory.STAKING_REWARDS,
            title = "Staking Reward",
            summary = "Delegation increased",
            timestampMs = 1_700_000_100_000L
        )
        val bgMidTie = BackgroundAlertRecord(
            id = "bg_tie",
            ruleId = "r1",
            category = OnChainAlertCategory.STAKING_REWARDS,
            title = "Staking Tie",
            summary = "Same timestamp as live_tie",
            timestampMs = 1_700_000_500_000L
        )

        val newestFirst = buildAlertHistoryEntries(
            nativeAlerts = listOf(liveZeroTs, liveMidTie, liveNew),
            bgRecords = listOf(bgOld, bgMidTie),
            selectedTxTypeFilter = null,
            filterSavedOnly = false,
            trackedAddressesLower = emptySet(),
            sortOrder = AlertHistorySortOrder.NEWEST_FIRST
        )
        assertEquals(
            "Newest-first must place newer live alert above older background alerts and break ties deterministically by id",
            listOf("live_new", "bg_bg_tie", "live_tie", "bg_bg_old", "live_zero"),
            newestFirst.map { it.id }
        )

        val oldestFirst = buildAlertHistoryEntries(
            nativeAlerts = listOf(liveZeroTs, liveMidTie, liveNew),
            bgRecords = listOf(bgOld, bgMidTie),
            selectedTxTypeFilter = null,
            filterSavedOnly = false,
            trackedAddressesLower = emptySet(),
            sortOrder = AlertHistorySortOrder.OLDEST_FIRST
        )
        assertEquals(
            "Oldest-first must order ascending by timestamp with deterministic id tie-breaker",
            listOf("live_zero", "bg_bg_old", "bg_bg_tie", "live_tie", "live_new"),
            oldestFirst.map { it.id }
        )
        assertTrue(newestFirst.first() is AlertHistoryEntry.Live)
        assertTrue(oldestFirst[1] is AlertHistoryEntry.Background)
    }

    @Test
    fun matchesBackgroundAlertFilter_handlesCategoryMappingAndCaseInsensitiveSavedAddresses() {
        val tracked = setOf("mdelg1pneltest0000000000000000000000000vgnzuz")
        val stakingBg = BackgroundAlertRecord(
            id = "stk1",
            ruleId = "r1",
            category = OnChainAlertCategory.STAKING_REWARDS,
            title = "Staking Rewards",
            summary = "Delegation increased",
            targetIdentifier = "MDELG1PNELTEST0000000000000000000000000VGNZUZ",
            timestampMs = 1_700_000_200_000L
        )
        val tradeBg = BackgroundAlertRecord(
            id = "trd1",
            ruleId = "r2",
            category = OnChainAlertCategory.ORDER_SWAP_BRIDGE,
            title = "Limit Order Filled",
            summary = "Order filled",
            targetIdentifier = "mordr1testorder",
            timestampMs = 1_700_000_300_000L
        )
        val walletBg = BackgroundAlertRecord(
            id = "wal1",
            ruleId = "r3",
            category = OnChainAlertCategory.WALLET_TX,
            title = "Wallet Transfer",
            summary = "Received 100 ML",
            targetIdentifier = "mtc1quntracked",
            timestampMs = 1_700_000_400_000L
        )
        val pulseBg = BackgroundAlertRecord(
            id = "net_pulse",
            ruleId = "r4",
            category = OnChainAlertCategory.NETWORK_EXPLORER,
            title = "Mempool Pulse",
            summary = "10 pending transactions",
            targetIdentifier = "",
            timestampMs = 1_700_000_500_000L
        )
        val watchedNetBg = pulseBg.copy(
            id = "net_watched",
            targetIdentifier = "mdelg1pneltest0000000000000000000000000vgnzuz"
        )

        assertTrue(matchesBackgroundAlertFilter(stakingBg, AlertTransactionType.STAKING_OR_DELEGATION, false, tracked))
        assertFalse(matchesBackgroundAlertFilter(stakingBg, AlertTransactionType.BUYING_COINS, false, tracked))
        assertTrue(matchesBackgroundAlertFilter(stakingBg, AlertTransactionType.STAKING_OR_DELEGATION, true, tracked))

        assertTrue(matchesBackgroundAlertFilter(tradeBg, AlertTransactionType.BUYING_COINS, false, tracked))
        assertTrue(matchesBackgroundAlertFilter(tradeBg, AlertTransactionType.SELLING_COINS, false, tracked))
        assertTrue(matchesBackgroundAlertFilter(tradeBg, AlertTransactionType.HTLC_ATOMIC_SWAP, false, tracked))
        assertFalse(matchesBackgroundAlertFilter(tradeBg, AlertTransactionType.STAKING_OR_DELEGATION, false, tracked))
        assertFalse(matchesBackgroundAlertFilter(tradeBg, null, true, tracked))

        assertTrue(matchesBackgroundAlertFilter(walletBg, AlertTransactionType.WALLET_TO_WALLET_TRANSFER, false, tracked))
        assertTrue(matchesBackgroundAlertFilter(walletBg, AlertTransactionType.WITHDRAWING_FROM_EXCHANGE, false, tracked))
        assertFalse(matchesBackgroundAlertFilter(walletBg, AlertTransactionType.PRICE_TARGET, false, tracked))

        assertTrue(matchesBackgroundAlertFilter(pulseBg, null, false, tracked))
        assertFalse(matchesBackgroundAlertFilter(pulseBg, AlertTransactionType.WALLET_TO_WALLET_TRANSFER, false, tracked))
        assertFalse(matchesBackgroundAlertFilter(pulseBg, null, true, tracked))

        assertTrue(matchesBackgroundAlertFilter(watchedNetBg, AlertTransactionType.WALLET_TO_WALLET_TRANSFER, true, tracked))
    }

    @Test
    fun alertTransactionTypeShortTags_usePlainEnglishConsumerLabels() {
        assertEquals("RECEIVED", AlertTransactionType.WITHDRAWING_FROM_EXCHANGE.shortTag)
        assertEquals("STAKING", AlertTransactionType.STAKING_OR_DELEGATION.shortTag)
        assertEquals("TRANSFER", AlertTransactionType.WALLET_TO_WALLET_TRANSFER.shortTag)
        assertEquals("LARGE VOLUME", AlertTransactionType.VOLUME_THRESHOLD_EXCEEDED.shortTag)
        assertEquals("NEW MARKET", AlertTransactionType.NEW_EXCHANGE_LISTING.shortTag)
        AlertTransactionType.entries.forEach { type ->
            assertFalse("No shortTag should contain cryptic 'BG'", type.shortTag.contains("BG"))
            assertFalse("No shortTag should contain developer 'P2P'", type.shortTag.contains("P2P"))
            assertFalse("No shortTag should contain 'VOL '", type.shortTag.contains("VOL "))
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h960dp")
    fun alertsScreen_historyDefaultsNewestFirst_togglesToOldestFirst_andUsesPlainEnglishBadges() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences("onchain_alert_rules_v1", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val nowMs = System.currentTimeMillis()
        val dayMs = 86_400_000L
        OnChainAlertRuleStore.appendTriggeredHistory(
            app,
            listOf(
                BackgroundAlertRecord(
                    id = "bg_24d",
                    ruleId = "default_staking_rewards",
                    category = OnChainAlertCategory.STAKING_REWARDS,
                    title = "Staking Rewards, Pool Health & Unlock",
                    summary = "Delegation mdelg1pnel...vgnzuz increased by +75.56 ML (now 485,593.58 ML)",
                    targetIdentifier = "mdelg1pneltest0000000000000000000000000vgnzuz",
                    amountMl = 75.56,
                    timestampMs = nowMs - 24L * dayMs
                ),
                BackgroundAlertRecord(
                    id = "bg_25d",
                    ruleId = "default_staking_rewards",
                    category = OnChainAlertCategory.STAKING_REWARDS,
                    title = "Staking Rewards, Pool Health & Unlock",
                    summary = "Delegation mdelg1pnel...vgnzuz increased by +75.57 ML (now 485,442.45 ML)",
                    targetIdentifier = "mdelg1pneltest0000000000000000000000000vgnzuz",
                    amountMl = 75.57,
                    timestampMs = nowMs - 25L * dayMs
                )
            )
        )

        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            composeTestRule.setContent {
                MyApplicationTheme {
                    Box(modifier = Modifier.size(width = 360.dp, height = 960.dp)) {
                        AlertsScreen(viewModel = vm)
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Emit one brand-new live PRICE_TARGET alert (nowMs) so History has 1 fresh live + 2 older background STAKING = 3 total
            vm.triggerTestPhoneNotification(AlertTransactionType.PRICE_TARGET)
            composeTestRule.waitUntil(timeoutMillis = 3_000L) { vm.alerts.value.isNotEmpty() }
            composeTestRule.waitForIdle()
            val liveAlertId = vm.alerts.value.first().id

            // Switch to History tab
            composeTestRule.onNodeWithTag("alerts_view_mode_stream").performClick()
            composeTestRule.waitForIdle()

            // Verify unified count (3) on both tab and filter selector, plus default Newest-first sort button
            composeTestRule.onNodeWithTag("alerts_view_mode_stream").assertTextContains("HISTORY (3)", substring = true)
            composeTestRule.onNodeWithTag("alerts_history_filter_selector").assertTextContains("ALL TYPES (3)", substring = true)
            composeTestRule.onNodeWithTag("alerts_history_sort_toggle_btn")
                .assertIsDisplayed()
                .assertTextContains("Newest", substring = true)

            // Verify clean category badges in History (zero "BG •" and zero "BACKGROUND" tag clutter)
            composeTestRule.onAllNodesWithText("BG •", substring = true).assertCountEquals(0)
            composeTestRule.onAllNodesWithText("BACKGROUND", substring = true, ignoreCase = true).assertCountEquals(0)
            composeTestRule.onAllNodesWithText("STAKING", substring = false).fetchSemanticsNodes().let { nodes ->
                assertTrue("Staking history cards must display clean STAKING category badge", nodes.isNotEmpty())
            }

            // Default order must be Newest -> Oldest: liveAlert (now) ABOVE bg_24d ABOVE bg_25d
            val liveTopNewest = composeTestRule.onNodeWithTag("alert_card_$liveAlertId").getUnclippedBoundsInRoot().top
            val bg24TopNewest = composeTestRule.onNodeWithTag("bg_alert_card_bg_24d").getUnclippedBoundsInRoot().top
            val bg25TopNewest = composeTestRule.onNodeWithTag("bg_alert_card_bg_25d").getUnclippedBoundsInRoot().top
            assertTrue(
                "Newest-first must render brand-new live alert ($liveTopNewest) above 24d-old background alert ($bg24TopNewest)",
                liveTopNewest < bg24TopNewest
            )
            assertTrue(
                "Newest-first must render 24d-old background alert ($bg24TopNewest) above 25d-old background alert ($bg25TopNewest)",
                bg24TopNewest < bg25TopNewest
            )

            // Flip sort order to Oldest -> Newest
            composeTestRule.onNodeWithTag("alerts_history_sort_toggle_btn").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("alerts_history_sort_toggle_btn")
                .assertTextContains("Oldest", substring = true)

            val bg25TopOldest = composeTestRule.onNodeWithTag("bg_alert_card_bg_25d").getUnclippedBoundsInRoot().top
            val bg24TopOldest = composeTestRule.onNodeWithTag("bg_alert_card_bg_24d").getUnclippedBoundsInRoot().top
            val liveTopOldest = composeTestRule.onNodeWithTag("alert_card_$liveAlertId").getUnclippedBoundsInRoot().top
            assertTrue(
                "Oldest-first must render 25d-old alert ($bg25TopOldest) above 24d-old alert ($bg24TopOldest)",
                bg25TopOldest < bg24TopOldest
            )
            assertTrue(
                "Oldest-first must render 24d-old alert ($bg24TopOldest) above brand-new live alert ($liveTopOldest)",
                bg24TopOldest < liveTopOldest
            )

            // Filtering by STAKING keeps the 2 matching background staking cards visible and updates counts cleanly
            composeTestRule.onNodeWithTag("alerts_history_filter_selector").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("filter_alert_type_STAKING_OR_DELEGATION").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("alerts_view_mode_stream").assertTextContains("HISTORY (2)", substring = true)
            composeTestRule.onNodeWithTag("alerts_history_filter_selector").assertTextContains("STAKING (2)", substring = true)
            composeTestRule.onNodeWithTag("alert_card_$liveAlertId").assertDoesNotExist()
            composeTestRule.onNodeWithTag("bg_alert_card_bg_25d").assertIsDisplayed()
            composeTestRule.onNodeWithTag("bg_alert_card_bg_24d").assertIsDisplayed()

            // Verify narrow-screen 360dp filter/sort bar renders without overlap
            val selectorBounds = composeTestRule.onNodeWithTag("alerts_history_filter_selector").getUnclippedBoundsInRoot()
            val sortBounds = composeTestRule.onNodeWithTag("alerts_history_sort_toggle_btn").getUnclippedBoundsInRoot()
            val savedBounds = composeTestRule.onNodeWithTag("filter_saved_alerts_btn").getUnclippedBoundsInRoot()
            assertTrue("Filter selector must sit cleanly to the left of Sort toggle", selectorBounds.right <= sortBounds.left)
            assertTrue("Sort toggle must sit cleanly to the left of Saved chip", sortBounds.right <= savedBounds.left)

            // Verify Settings tab also uses plain-English copy (no "RECENT BACKGROUND TRIGGERS" or "Vib")
            composeTestRule.onNodeWithTag("alerts_view_mode_push_rules").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("RECENT BACKGROUND ALERTS (2)", substring = false)
                .performScrollTo()
                .assertIsDisplayed()
            composeTestRule.onAllNodesWithText("Vibrate", substring = false).fetchSemanticsNodes().let { nodes ->
                assertTrue("Settings sound/vibration row must show plain-English Vibrate label", nodes.isNotEmpty())
            }
            composeTestRule.onAllNodesWithText("RECENT BACKGROUND TRIGGERS", substring = true).assertCountEquals(0)
            composeTestRule.onAllNodesWithText("Vib", substring = false).assertCountEquals(0)
        } finally {
            vm.closeForTest()
        }
    }

    private fun makeAlert(
        id: String,
        timestampMs: Long,
        txType: AlertTransactionType = AlertTransactionType.STAKING_OR_DELEGATION,
        walletAddress: String = "mtc1qtestwallet000000000000000000000000000",
        isSaved: Boolean = false
    ): SurveillanceAlert = SurveillanceAlert(
        id = id,
        timestamp = timestampMs,
        title = "Alert $id",
        message = "Details for $id",
        walletAddress = walletAddress,
        walletLabel = WalletLabelType.RETAIL,
        amountMl = 100.0,
        totalUsd = 10.0,
        exchange = null,
        isWithdrawal = false,
        isSavedWallet = isSaved,
        isSearchedWallet = false,
        transactionType = txType,
        network = NetworkType.MAINNET
    )
}
