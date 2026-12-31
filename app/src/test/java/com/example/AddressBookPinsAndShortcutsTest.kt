package com.example

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.WalletSummary
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.PoolOpsAddressBookSyncStrip
import com.example.ui.dialogs.WalletDetailBottomSheet
import com.example.ui.screens.AddWalletDialog
import com.example.ui.screens.WalletAndTxSearchDialog
import com.example.ui.screens.WalletExplorerScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.ui.viewmodel.filterAddressBookForSearch
import com.example.ui.viewmodel.resolveAddressBookLookup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class AddressBookPinsAndShortcutsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun validMtc(seed: Int): String = MintlayerBech32mCodec.encode(
        "mtc",
        ByteArray(21) { idx -> if (idx == 0) 0 else ((seed * 17 + idx * 13) and 0xFF).toByte() }
    )

    private fun validPool(seed: Int): String = MintlayerBech32mCodec.encode(
        "mpool",
        ByteArray(32) { idx -> ((seed * 29 + idx * 7 + 1) and 0xFF).toByte() }
    )

    private fun validDelegation(seed: Int): String = MintlayerBech32mCodec.encode(
        "mdelg",
        ByteArray(32) { idx -> ((seed * 31 + idx * 11 + 3) and 0xFF).toByte() }
    )

    @Test
    fun saveTrackedWallet_preservesExistingPinStateAcrossPoolOpsResync() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            seenDexOrderDao = db.seenDexOrderDao(),
            scope = scope,
            autoStartSimulation = false
        )
        try {
            val poolAddr = validPool(12)
            val newSyncedPool = validPool(11)

            repo.saveTrackedWallet(
                address = poolAddr,
                nickname = "Pool #12",
                category = "Staking Pool",
                notes = "Operated pool (40,000 ML pledge)",
                alertOnWithdrawal = true
            )
            // Brand-new entry with default isPinned = null must default to unpinned
            val beforePin = db.trackedWalletDao().getWalletDirect(poolAddr)
            assertNotNull(beforePin)
            assertFalse(beforePin!!.isPinned)
            assertEquals(0L, beforePin.pinnedTimestamp)

            // User pins Pool #12
            repo.setWalletPinned(poolAddr, pinned = true)
            val pinnedRow = db.trackedWalletDao().getWalletDirect(poolAddr)!!
            assertTrue(pinnedRow.isPinned)
            assertTrue(pinnedRow.pinnedTimestamp > 0L)

            // PoolOps re-sync overwrites Pool #12 metadata with default isPinned = null and adds Pool #11
            repo.saveTrackedWallet(
                address = poolAddr,
                nickname = "Pool #12",
                category = "Staking Pool",
                notes = "Operated pool (40,000 ML pledge) - refreshed",
                alertOnWithdrawal = true
            )
            repo.saveTrackedWallet(
                address = newSyncedPool,
                nickname = "Pool #11",
                category = "Staking Pool",
                notes = "Operated pool (40,000 ML pledge)",
                alertOnWithdrawal = true
            )

            val afterResync = db.trackedWalletDao().getWalletDirect(poolAddr)!!
            assertTrue("PoolOps re-sync must preserve existing pin", afterResync.isPinned)
            assertEquals(
                "PoolOps re-sync must preserve pinnedTimestamp",
                pinnedRow.pinnedTimestamp,
                afterResync.pinnedTimestamp
            )
            val newlySynced = db.trackedWalletDao().getWalletDirect(newSyncedPool)!!
            assertFalse("Newly synced PoolOps entries must default to unpinned", newlySynced.isPinned)
            assertEquals(0L, newlySynced.pinnedTimestamp)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun updateTrackedWallet_preservesPinStateAcrossNicknameAndAddressUpdate() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            seenDexOrderDao = db.seenDexOrderDao(),
            scope = scope,
            autoStartSimulation = false
        )
        try {
            val addrA = validMtc(1)
            val addrB = validMtc(2)

            repo.saveTrackedWallet(
                address = addrA,
                nickname = "Cold Vault",
                category = "Personal",
                notes = "",
                alertOnWithdrawal = true,
                isPinned = true
            )
            val pinnedBefore = db.trackedWalletDao().getWalletDirect(addrA)!!
            assertTrue(pinnedBefore.isPinned)
            assertTrue(pinnedBefore.pinnedTimestamp > 0L)

            repo.updateTrackedWallet(
                originalAddress = addrA,
                newAddress = addrB,
                nickname = "Cold Vault Renamed",
                category = "Personal",
                notes = "Migrated",
                alertOnWithdrawal = true
            )

            val updatedRow = db.trackedWalletDao().getWalletDirect(addrB)!!
            assertEquals("Cold Vault Renamed", updatedRow.nickname)
            assertTrue("updateTrackedWallet must preserve pin across address rename", updatedRow.isPinned)
            assertEquals(pinnedBefore.pinnedTimestamp, updatedRow.pinnedTimestamp)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun setWalletPinned_movesPinnedEntryAboveNewerUnpinnedEntries() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            seenDexOrderDao = db.seenDexOrderDao(),
            scope = scope,
            autoStartSimulation = false
        )
        try {
            val addrA = validMtc(10)
            val addrB = validMtc(11)

            db.trackedWalletDao().insertWallet(
                TrackedWalletEntity(
                    address = addrA,
                    nickname = "Wallet A",
                    category = "Personal",
                    savedTimestamp = 1_000L
                )
            )
            db.trackedWalletDao().insertWallet(
                TrackedWalletEntity(
                    address = addrB,
                    nickname = "Wallet B",
                    category = "Personal",
                    savedTimestamp = 5_000L
                )
            )
            assertEquals(listOf(addrB, addrA), repo.trackedWallets.first().map { it.address })

            repo.setWalletPinned(addrA, pinned = true)
            assertEquals(listOf(addrA, addrB), repo.trackedWallets.first().map { it.address })

            repo.setWalletPinned(addrA, pinned = false)
            assertEquals(listOf(addrB, addrA), repo.trackedWallets.first().map { it.address })
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun resolveAddressBookLookup_handlesBech32mPassthroughExactNicknameAndPinnedFirstSubstring() {
        val pool12Addr = validPool(12)
        val coldVaultAddr = validMtc(21)
        val hotVaultAddr = validMtc(22)
        val standaloneBech32 = validMtc(99)

        // Input order simulates DAO pinned-first ordering
        val entries = listOf(
            TrackedWalletEntity(
                address = coldVaultAddr,
                nickname = "Cold Vault",
                category = "Personal",
                isPinned = true,
                pinnedTimestamp = 20_000L,
                savedTimestamp = 1_000L
            ),
            TrackedWalletEntity(
                address = hotVaultAddr,
                nickname = "Hot Vault",
                category = "Personal",
                isPinned = false,
                savedTimestamp = 9_000L
            ),
            TrackedWalletEntity(
                address = pool12Addr,
                nickname = "Pool #12",
                category = "Staking Pool",
                notes = "Contains ${standaloneBech32.take(12)}",
                isPinned = false,
                savedTimestamp = 8_000L
            )
        )

        // Valid Mainnet Bech32m address always passes through unchanged
        assertEquals(standaloneBech32, resolveAddressBookLookup("  $standaloneBech32  ", entries))

        // Exact case-insensitive trimmed nickname resolves to its pool/wallet address
        assertEquals(pool12Addr, resolveAddressBookLookup("  pool #12  ", entries))

        // Ambiguous substring prefers pinned entry first
        assertEquals(coldVaultAddr, resolveAddressBookLookup("vault", entries))

        // Exact match wins over earlier pinned substring match
        assertEquals(hotVaultAddr, resolveAddressBookLookup("hot vault", entries))

        // Unknown text returns trimmed input unchanged
        assertEquals("unknown_alias", resolveAddressBookLookup("  unknown_alias  ", entries))
    }

    @Test
    fun filterAddressBookForSearch_matchesNicknameAddressAndNotesPreservingPinnedFirstOrder() {
        val pinnedVault = validMtc(31)
        val unpinnedVault = validMtc(32)
        val poolAddr = validPool(33)
        val dlgAddr = validDelegation(34)

        val entries = listOf(
            TrackedWalletEntity(
                address = pinnedVault,
                nickname = "Treasury Vault",
                category = "Personal",
                notes = "Hardware backup",
                isPinned = true,
                pinnedTimestamp = 50_000L
            ),
            TrackedWalletEntity(
                address = unpinnedVault,
                nickname = "Spending Vault",
                category = "Personal",
                notes = "Daily expenses",
                isPinned = false
            ),
            TrackedWalletEntity(
                address = poolAddr,
                nickname = "Pool #12",
                category = "Staking Pool",
                notes = "Operated pool (40,000 ML pledge)",
                isPinned = false
            ),
            TrackedWalletEntity(
                address = dlgAddr,
                nickname = "Pool #12 Self-Delegation",
                category = "Staking Pool",
                notes = "Self-delegation slot",
                isPinned = false
            )
        )

        assertEquals(
            listOf(pinnedVault, unpinnedVault),
            filterAddressBookForSearch(entries, "VAULT").map { it.address }
        )
        assertEquals(
            listOf(poolAddr),
            filterAddressBookForSearch(entries, "40,000 ML").map { it.address }
        )
        assertEquals(
            listOf(dlgAddr),
            filterAddressBookForSearch(entries, dlgAddr.take(14)).map { it.address }
        )
        assertTrue(filterAddressBookForSearch(entries, "   ").isEmpty())
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !predicate()) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.mainClock.advanceTimeByFrame()
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
    }

    @Test
    fun walletExplorerScreen_pinButtonMovesCardToTopShowsPinnedFilterAndResetsWhenLastUnpinned() {
        val db = AppDatabase.getDatabase(app)
        val addrA = validMtc(41)
        val addrB = validMtc(42)
        runBlocking {
            db.trackedWalletDao().getAllTrackedWallets().first().forEach {
                db.trackedWalletDao().deleteWallet(it.address)
            }
            db.trackedWalletDao().insertWallet(
                TrackedWalletEntity(
                    address = addrA,
                    nickname = "Older Vault",
                    category = "Personal",
                    savedTimestamp = 1_000L
                )
            )
            db.trackedWalletDao().insertWallet(
                TrackedWalletEntity(
                    address = addrB,
                    nickname = "Newer Vault",
                    category = "Personal",
                    savedTimestamp = 5_000L
                )
            )
        }

        val viewModel = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            composeTestRule.setContent {
                MyApplicationTheme {
                    WalletExplorerScreen(viewModel = viewModel)
                }
            }
            awaitCondition {
                viewModel.trackedWallets.value.map { it.address } == listOf(addrB, addrA)
            }
            assertEquals(listOf(addrB, addrA), viewModel.trackedWallets.value.map { it.address })

            // Pinned filter pill must not exist before any entry is pinned
            composeTestRule.onNodeWithTag("address_book_filter_PINNED").assertDoesNotExist()

            // Pin the older wallet
            composeTestRule.onNodeWithTag("toggle_wallet_pin_$addrA").performClick()
            awaitCondition {
                viewModel.trackedWallets.value.firstOrNull()?.let { it.address == addrA && it.isPinned } == true
            }
            assertEquals(listOf(addrA, addrB), viewModel.trackedWallets.value.map { it.address })
            composeTestRule
                .onNodeWithTag("saved_wallet_pinned_badge_$addrA", useUnmergedTree = true)
                .assertIsDisplayed()
            composeTestRule.onNodeWithTag("address_book_filter_PINNED")
                .assertIsDisplayed()
                .assertTextContains("Pinned (1)", substring = true)

            // Filter by Pinned -> only addrA shown
            composeTestRule.onNodeWithTag("address_book_filter_PINNED").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("saved_wallet_card_$addrA").assertIsDisplayed()
            composeTestRule.onNodeWithTag("saved_wallet_card_$addrB").assertDoesNotExist()

            // Unpin last pinned item while Pinned filter is active -> auto-resets to ALL
            composeTestRule.onNodeWithTag("toggle_wallet_pin_$addrA").performClick()
            awaitCondition {
                viewModel.trackedWallets.value.none { it.isPinned }
            }
            composeTestRule.onNodeWithTag("address_book_filter_PINNED").assertDoesNotExist()
            composeTestRule.onNodeWithTag("saved_wallet_card_$addrA").assertIsDisplayed()
            composeTestRule.onNodeWithTag("saved_wallet_card_$addrB").assertIsDisplayed()
        } finally {
            viewModel.closeForTest()
            runBlocking {
                db.trackedWalletDao().deleteWallet(addrA)
                db.trackedWalletDao().deleteWallet(addrB)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp-xhdpi")
    fun addWalletDialog_pinTogglePassesPinnedFlagOnSave() {
        val sampleAddr = validMtc(51)
        var capturedAddr: String? = null
        var capturedNickname: String? = null
        var capturedAlerts: Boolean? = null
        var capturedPinned: Boolean? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                AddWalletDialog(
                    onDismiss = {},
                    onAdd = { _, _, _, _, _ -> },
                    onAddWithPin = { addr, nick, _, _, alerts, pinned ->
                        capturedAddr = addr
                        capturedNickname = nick
                        capturedAlerts = alerts
                        capturedPinned = pinned
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("add_dialog_address").performTextInput(sampleAddr)
        composeTestRule.onNodeWithTag("add_dialog_nickname").performTextInput("Pinned Cold Wallet")
        composeTestRule.onNodeWithTag("add_dialog_pin_toggle").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("confirm_add_wallet_btn").performClick()
        composeTestRule.waitForIdle()

        assertEquals(sampleAddr, capturedAddr)
        assertEquals("Pinned Cold Wallet", capturedNickname)
        assertEquals(true, capturedAlerts)
        assertEquals(true, capturedPinned)
    }

    @Test
    fun walletDetailBottomSheet_togglesPinInViewAndEditModes() {
        val sampleAddr = validMtc(61)
        val pinnedState = mutableStateOf(false)
        val toggledEvents = mutableListOf<Pair<String, Boolean>>()
        var savedPinArg: Boolean? = null

        val savedSummary = WalletSummary(
            address = sampleAddr,
            nickname = "Main Vault",
            isSaved = true,
            alertEnabled = true
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletDetailBottomSheet(
                    wallet = savedSummary,
                    isPinned = pinnedState.value,
                    onDismiss = {},
                    onSaveWallet = { _, _, _, _, _ -> },
                    onToggleWalletPinned = { addr, pinned ->
                        toggledEvents.add(addr to pinned)
                        pinnedState.value = pinned
                    },
                    onSaveWalletWithPin = { _, _, _, _, _, pinned ->
                        savedPinArg = pinned
                        pinnedState.value = pinned
                    },
                    onRemoveWallet = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Toggle pin directly from saved view mode
        composeTestRule.onNodeWithTag("wallet_detail_view_pin_toggle")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(sampleAddr to true), toggledEvents)

        // 2. Enter edit mode, toggle pin off, and save
        composeTestRule.onNodeWithTag("edit_wallet_details")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_detail_edit_pin_toggle")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("save_wallet_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(false, savedPinArg)
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp-xhdpi")
    fun searchDialog_withZeroPinnedEntriesNeverShowsUnpinnedPoolShortcuts() {
        val pool11 = validPool(11)
        val pool12 = validPool(12)
        val dlg11 = validDelegation(11)
        val dlg12 = validDelegation(12)
        val unpinnedPoolOpsEntries = listOf(
            TrackedWalletEntity(address = dlg11, nickname = "Pool #11 Self-Delegation", category = "Staking Pool", isPinned = false),
            TrackedWalletEntity(address = pool12, nickname = "Pool #12", category = "Staking Pool", isPinned = false),
            TrackedWalletEntity(address = dlg12, nickname = "Pool #12 Self-Delegation", category = "Staking Pool", isPinned = false),
            TrackedWalletEntity(address = pool11, nickname = "Pool #11", category = "Staking Pool", isPinned = false)
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAndTxSearchDialog(
                    initialQuery = "",
                    trackedWallets = unpinnedPoolOpsEntries,
                    onTogglePin = { _, _ -> },
                    onDismiss = {},
                    onSubmitAddress = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_pinned_shortcuts_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_pinned_shortcuts_empty_hint").assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_search_pin_picker_btn").assertIsDisplayed()
        unpinnedPoolOpsEntries.forEach { entry ->
            composeTestRule.onNodeWithTag("search_pinned_chip_${entry.address}").assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp-xhdpi")
    fun searchDialog_pinPickerAddsShortcutAndInlineCloseButtonRemovesIt() {
        val addr1 = validMtc(71)
        val addr2 = validPool(72)
        val entriesState = mutableStateOf(
            listOf(
                TrackedWalletEntity(address = addr1, nickname = "Primary Vault", category = "Personal", isPinned = false),
                TrackedWalletEntity(address = addr2, nickname = "Pool #12", category = "Staking Pool", isPinned = false)
            )
        )
        val pinEvents = mutableListOf<Pair<String, Boolean>>()
        val submitted = mutableListOf<String>()

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAndTxSearchDialog(
                    initialQuery = "",
                    trackedWallets = entriesState.value,
                    onTogglePin = { addr, pinned ->
                        pinEvents.add(addr to pinned)
                        entriesState.value = entriesState.value.map {
                            if (it.address == addr) it.copy(isPinned = pinned, pinnedTimestamp = if (pinned) 1000L else 0L) else it
                        }.sortedWith(compareByDescending<TrackedWalletEntity> { it.isPinned }.thenByDescending { it.pinnedTimestamp })
                    },
                    onDismiss = {},
                    onSubmitAddress = { submitted.add(it) }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Open inline + Pin picker and pin Primary Vault
        composeTestRule.onNodeWithTag("toggle_search_pin_picker_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search_pin_picker_list").assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_pin_picker_row_$addr1").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf(addr1 to true), pinEvents)
        composeTestRule.onNodeWithTag("search_pinned_chip_$addr1").performScrollTo().assertIsDisplayed()

        // Tap chip -> inspects addr1
        composeTestRule.onNodeWithTag("search_pinned_chip_$addr1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(addr1), submitted)

        // Tap inline X -> unpins addr1 and returns to empty hint
        composeTestRule.onNodeWithTag("unpin_search_shortcut_$addr1").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(addr1 to true, addr1 to false), pinEvents)
        composeTestRule.onNodeWithTag("search_pinned_chip_$addr1").assertDoesNotExist()
        composeTestRule.onNodeWithTag("search_pinned_shortcuts_empty_hint").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp-xhdpi")
    fun searchDialog_typingFiltersAddressBookAndPrefilledNonMatchKeepsShortcutsVisible() {
        val vaultAddr = validMtc(81)
        val poolAddr = validPool(82)
        val otherAddr = validMtc(83)
        val entries = listOf(
            TrackedWalletEntity(address = vaultAddr, nickname = "Vault Alpha", category = "Personal", isPinned = true, pinnedTimestamp = 10_000L),
            TrackedWalletEntity(address = poolAddr, nickname = "Pool #12", category = "Staking Pool", isPinned = false)
        )
        val pinEvents = mutableListOf<Pair<String, Boolean>>()
        val submitted = mutableListOf<String>()

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAndTxSearchDialog(
                    initialQuery = otherAddr,
                    trackedWallets = entries,
                    onTogglePin = { addr, pinned -> pinEvents.add(addr to pinned) },
                    onDismiss = {},
                    onSubmitAddress = { submitted.add(it) }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Even with a prefilled non-matching address, pinned shortcuts stay visible
        composeTestRule.onNodeWithTag("search_pinned_shortcuts_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_pinned_chip_$vaultAddr").performScrollTo().assertIsDisplayed()

        // Clear and type "vault" -> live Address Book matches show Vault Alpha only
        composeTestRule.onNodeWithTag("clear_tracker_search_btn").performClick()
        composeTestRule.onNodeWithTag("wallet_tracker_search_input").performTextInput("vault")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("search_address_book_matches_list").assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_match_row_$vaultAddr").assertIsDisplayed()
        composeTestRule.onNodeWithTag("search_match_row_$poolAddr").assertDoesNotExist()

        composeTestRule.onNodeWithTag("search_match_pin_$vaultAddr").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(vaultAddr to false), pinEvents)

        composeTestRule.onNodeWithTag("search_match_row_$vaultAddr").performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(vaultAddr), submitted)
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp-xhdpi")
    fun searchDialog_submittingNicknameResolvesToAddress() {
        val pool12Addr = validPool(92)
        val entries = listOf(
            TrackedWalletEntity(address = pool12Addr, nickname = "Pool #12", category = "Staking Pool", isPinned = false)
        )
        var submittedTarget: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAndTxSearchDialog(
                    initialQuery = "",
                    trackedWallets = entries,
                    onTogglePin = { _, _ -> },
                    onDismiss = {},
                    onSubmitAddress = { submittedTarget = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wallet_tracker_search_input").performTextInput("Pool #12")
        composeTestRule.onNodeWithTag("global_search_submit_btn").performClick()
        composeTestRule.waitForIdle()

        assertEquals(pool12Addr, submittedTarget)
    }

    @Test
    fun poolOpsWatchlistSyncStrip_clearlyStatesPoolsAreAddedToAddressBook() {
        var syncClicked = 0
        var exportClicked = 0
        var importClicked = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                PoolOpsAddressBookSyncStrip(
                    onSyncToAddressBook = { syncClicked++ },
                    onExportJson = { exportClicked++ },
                    onImportJson = { importClicked++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("poolops_address_book_sync_hint")
            .assertIsDisplayed()
            .assertTextContains("Address Book", substring = true)
            .assertTextContains("self-delegations", substring = true)
        composeTestRule.onNodeWithTag("poolops_pull_watchlist_btn")
            .assertIsDisplayed()
            .assertTextContains("SYNC TO ADDRESS BOOK", substring = true)
            .performClick()
        composeTestRule.onNodeWithTag("poolops_copy_watchlist_btn").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("poolops_import_watchlist_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, syncClicked)
        assertEquals(1, exportClicked)
        assertEquals(1, importClicked)
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp-xhdpi")
    fun searchDialog_longPinnedNicknameKeepsUnpinButtonVisibleInNarrowWidth() {
        val longPoolAddr = validDelegation(12)
        val entries = listOf(
            TrackedWalletEntity(
                address = longPoolAddr,
                nickname = "Pool #12 Self-Delegation (Primary Vault)",
                category = "Staking Pool",
                isPinned = true,
                pinnedTimestamp = 10_000L
            )
        )
        val pinEvents = mutableListOf<Pair<String, Boolean>>()

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAndTxSearchDialog(
                    initialQuery = "",
                    trackedWallets = entries,
                    onTogglePin = { addr, pinned -> pinEvents.add(addr to pinned) },
                    onDismiss = {},
                    onSubmitAddress = {},
                    modifier = Modifier.width(260.dp)
                )
            }
        }
        composeTestRule.waitForIdle()

        val unpinNode = composeTestRule.onNodeWithTag("unpin_search_shortcut_$longPoolAddr")
        unpinNode.assertIsDisplayed()
        assertTrue(
            "Unpin button must retain >= 32.dp width on narrow phone screens, got ${unpinNode.getBoundsInRoot().width}",
            unpinNode.getBoundsInRoot().width >= 32.dp
        )
        unpinNode.performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(longPoolAddr to false), pinEvents)
    }

    @Test
    fun resolveAddressBookLookup_resolvesNotesMatchAndDoesNotHijackTestnetAddresses() {
        val vaultAddr = validMtc(101)
        val testnetAddr = MintlayerBech32mCodec.encode(
            "tmt",
            ByteArray(21) { idx -> if (idx == 0) 0 else (idx + 5).toByte() }
        )
        val entries = listOf(
            TrackedWalletEntity(
                address = vaultAddr,
                nickname = "Primary Cold",
                category = "Personal",
                notes = "Hardware backup • ignores ${testnetAddr.take(12)}",
                isPinned = false
            )
        )

        // Notes keyword that appears in live ADDRESS BOOK MATCHES must resolve on submit
        assertEquals(vaultAddr, resolveAddressBookLookup("Hardware backup", entries))

        // Testnet address must never be hijacked into a Mainnet wallet by substring match
        assertEquals(testnetAddr, resolveAddressBookLookup(testnetAddr, entries))
    }

    @Test
    fun filterAddressBookForSearch_ranksExactAndPrefixMatchesAboveNewerPoolOpsSubstrings() {
        // Simulate 12 PoolOps pools + 12 self-delegations in DAO newest-first order
        val entries = buildList {
            for (n in 12 downTo 1) {
                add(
                    TrackedWalletEntity(
                        address = validDelegation(n),
                        nickname = "Pool #$n Self-Delegation",
                        category = "Staking Pool",
                        savedTimestamp = (n * 2L + 1L) * 1_000L
                    )
                )
                add(
                    TrackedWalletEntity(
                        address = validPool(n),
                        nickname = "Pool #$n",
                        category = "Staking Pool",
                        savedTimestamp = (n * 2L) * 1_000L
                    )
                )
            }
        }

        val matches = filterAddressBookForSearch(entries, "Pool #1")
        assertEquals("Exact nickname 'Pool #1' must rank first", "Pool #1", matches.first().nickname)
        assertTrue(
            "Exact match 'Pool #1' must be inside top 8 dropdown slice",
            matches.take(8).any { it.nickname == "Pool #1" }
        )
    }

    @Test
    @Config(qualifiers = "w800dp-h600dp-xhdpi")
    fun searchDialog_nicknameContainingDigitOneDoesNotShowFalseBech32mError() {
        val coldAddr = validMtc(105)
        val entries = listOf(
            TrackedWalletEntity(
                address = coldAddr,
                nickname = "ColdWallet1",
                category = "Personal",
                isPinned = false
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAndTxSearchDialog(
                    initialQuery = "",
                    trackedWallets = entries,
                    onTogglePin = { _, _ -> },
                    onDismiss = {},
                    onSubmitAddress = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wallet_tracker_search_input").performTextInput("ColdWallet1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("search_match_row_$coldAddr").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tracker_search_bech32m_diagnostic").assertDoesNotExist()

        // A genuinely malformed Mainnet Bech32m address must still display its diagnostic warning
        composeTestRule.onNodeWithTag("clear_tracker_search_btn").performClick()
        composeTestRule.onNodeWithTag("wallet_tracker_search_input").performTextInput("mtc1invalidchecksum0000")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("tracker_search_bech32m_diagnostic").assertIsDisplayed()
    }

    @Test
    fun setWalletPinned_rapidAlternatingTogglesSerializeToFinalState() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = MintlayerRepository(
            trackedWalletDao = db.trackedWalletDao(),
            seenDexOrderDao = db.seenDexOrderDao(),
            scope = scope,
            autoStartSimulation = false
        )
        try {
            val addr = validMtc(109)
            repo.saveTrackedWallet(
                address = addr,
                nickname = "Rapid Toggle Vault",
                category = "Personal",
                notes = "",
                alertOnWithdrawal = true
            )
            // Exercise mutex-guarded serialization under repeated rapid pin/unpin calls
            val toggleSequence = listOf(true, false, true, false, true, true, false, true)
            toggleSequence.forEach { target ->
                repo.setWalletPinned(addr, target)
            }
            val finalRow = db.trackedWalletDao().getWalletDirect(addr)!!
            assertTrue("Final state after serialized toggle sequence ending in true must be pinned", finalRow.isPinned)
            assertTrue(finalRow.pinnedTimestamp > 0L)
        } finally {
            repo.close()
            scope.cancel()
            db.close()
        }
    }
}
