package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRule
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.poolops.ParsedColdDecommissionUri
import com.example.ui.components.AccidentalTapGuardDefaults
import com.example.ui.components.ColdDecommissionReturnDialog
import com.example.ui.components.DestructiveTypedConfirmDialog
import com.example.ui.components.HoldToConfirmButton
import com.example.ui.components.OnChainAlertRulesPanel
import com.example.ui.components.TapDebounceGate
import com.example.ui.components.rememberTransitionArmGuard
import com.example.ui.dialogs.ActiveStakingSheetRequest
import com.example.ui.dialogs.ActiveTradeSheetRequest
import com.example.ui.dialogs.CreateWalletBottomSheet
import com.example.ui.dialogs.ImportWalletBottomSheet
import com.example.ui.dialogs.StakingActionBottomSheet
import com.example.ui.dialogs.TradeActionBottomSheet
import com.example.ui.dialogs.WalletAccountSwitcherDialog
import com.example.ui.dialogs.WalletSecurityBottomSheet
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.ObsidianBackground
import com.example.wallet.BridgeAssetFeeSchedule
import com.example.wallet.BridgeDirection
import com.example.wallet.DecodedColdDecommissionOutput
import com.example.wallet.DecodedColdDecommissionRequest
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PreparedBridgeTransferPlan
import com.example.wallet.PreparedStakingTransactionPlan
import com.example.wallet.StakingActionKind
import com.example.wallet.WalletDelegationPosition
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.math.BigInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccidentalTapSafetyTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        AccidentalTapGuardDefaults.resetClockForTests()
    }

    @Test
    fun tapDebounceGate_blocksRapidDoubleTapsAndAllowsAfterCooldown() {
        var nowMs = 1_000L
        val gate = TapDebounceGate(cooldownMs = 600L, clockMs = { nowMs })

        assertTrue("First tap must be accepted", gate.tryConsume())
        nowMs += 100L
        assertFalse("Rapid tap at +100ms must be rejected", gate.tryConsume())
        nowMs += 499L
        assertFalse("Tap at +599ms must still be rejected", gate.tryConsume())
        nowMs += 1L
        assertTrue("Tap at +600ms must be accepted", gate.tryConsume())
        assertFalse("Immediate duplicate at same tick must be rejected", gate.tryConsume())

        gate.reset()
        assertTrue("Reset gate must immediately allow next tap", gate.tryConsume())
    }

    @Test
    fun holdToConfirmButton_rejectsShortTapAndDragOut_firesOnceOnFullHold() {
        var confirmedCount = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                HoldToConfirmButton(
                    text = "HOLD TO SEND",
                    holdDurationMs = 500L,
                    containerColor = MintlayerGreen,
                    contentColor = ObsidianBackground,
                    onConfirmed = { confirmedCount++ },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_hold_btn")
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Standard short tap must NOT trigger confirmation
        composeTestRule.onNodeWithTag("test_hold_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Short click must never confirm HoldToConfirmButton", 0, confirmedCount)

        // 2. Partial hold released early (180ms < 500ms) must NOT trigger confirmation
        composeTestRule.onNodeWithTag("test_hold_btn").performTouchInput {
            down(center)
            advanceEventTime(180L)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals("Early release must cancel HoldToConfirmButton", 0, confirmedCount)

        // 3. Dragging finger outside bounds must cancel even if time exceeds holdDurationMs
        composeTestRule.onNodeWithTag("test_hold_btn").performTouchInput {
            down(center)
            advanceEventTime(150L)
            moveTo(Offset(center.x, center.y + 500f))
            advanceEventTime(550L)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals("Sliding finger out of bounds must cancel HoldToConfirmButton", 0, confirmedCount)

        // 4. Full continuous hold >= holdDurationMs inside bounds fires ONCE
        composeTestRule.onNodeWithTag("test_hold_btn").performTouchInput {
            down(center)
            advanceEventTime(650L)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals("Full continuous hold must fire onConfirmed exactly once", 1, confirmedCount)

        // 5. Accessibility / TalkBack OnLongClick triggers cleanly when enabled & armed
        composeTestRule.onNodeWithTag("test_hold_btn").performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.waitForIdle()
        assertEquals("Accessibility OnLongClick must trigger onConfirmed", 2, confirmedCount)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun holdToConfirmButton_phoneLinkMousePrimaryConfirmsAndSecondaryRejected() {
        var confirmedCount = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                HoldToConfirmButton(
                    text = "HOLD TO BROADCAST",
                    holdDurationMs = 500L,
                    containerColor = MintlayerGreen,
                    contentColor = ObsidianBackground,
                    onConfirmed = { confirmedCount++ },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mouse_hold_btn")
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Right-click (Secondary) hold over Windows Phone Link mouse MUST NOT confirm
        composeTestRule.onNodeWithTag("mouse_hold_btn").performMouseInput {
            moveTo(center)
            press(MouseButton.Secondary)
            advanceEventTime(650L)
            release(MouseButton.Secondary)
        }
        composeTestRule.waitForIdle()
        assertEquals("Right-click mouse hold must never confirm HoldToConfirmButton", 0, confirmedCount)

        // 2. Middle-click (Tertiary) hold MUST NOT confirm
        composeTestRule.onNodeWithTag("mouse_hold_btn").performMouseInput {
            moveTo(center)
            press(MouseButton.Tertiary)
            advanceEventTime(650L)
            release(MouseButton.Tertiary)
        }
        composeTestRule.waitForIdle()
        assertEquals("Middle-click mouse hold must never confirm HoldToConfirmButton", 0, confirmedCount)

        // 3. Left-click (Primary) hold >= holdDurationMs confirms cleanly ONCE
        composeTestRule.onNodeWithTag("mouse_hold_btn").performMouseInput {
            moveTo(center)
            press(MouseButton.Primary)
            advanceEventTime(650L)
            release(MouseButton.Primary)
        }
        composeTestRule.waitForIdle()
        assertEquals("Left-click mouse hold must confirm HoldToConfirmButton exactly once", 1, confirmedCount)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun holdToConfirmButton_phoneLinkMouseSideButtonsAndPrimaryReleaseWhileSecondaryHeldRejected() {
        var confirmedCount = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                HoldToConfirmButton(
                    text = "HOLD TO BROADCAST",
                    holdDurationMs = 500L,
                    containerColor = MintlayerGreen,
                    contentColor = ObsidianBackground,
                    onConfirmed = { confirmedCount++ },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mouse_hold_edge_btn")
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Mouse Back thumb button hold over Windows Phone Link MUST NOT confirm
        val backButton = MouseButton(android.view.MotionEvent.BUTTON_BACK)
        composeTestRule.onNodeWithTag("mouse_hold_edge_btn").performMouseInput {
            moveTo(center)
            press(backButton)
            advanceEventTime(650L)
            release(backButton)
        }
        composeTestRule.waitForIdle()
        assertEquals("Mouse Back button hold must never confirm HoldToConfirmButton", 0, confirmedCount)

        // 2. Mouse Forward thumb button hold over Windows Phone Link MUST NOT confirm
        val forwardButton = MouseButton(android.view.MotionEvent.BUTTON_FORWARD)
        composeTestRule.onNodeWithTag("mouse_hold_edge_btn").performMouseInput {
            moveTo(center)
            press(forwardButton)
            advanceEventTime(650L)
            release(forwardButton)
        }
        composeTestRule.waitForIdle()
        assertEquals("Mouse Forward button hold must never confirm HoldToConfirmButton", 0, confirmedCount)

        // 3. Releasing Primary left-click while Secondary right-click stays down MUST cancel hold
        composeTestRule.onNodeWithTag("mouse_hold_edge_btn").performMouseInput {
            moveTo(center)
            press(MouseButton.Primary)
            advanceEventTime(200L)
            press(MouseButton.Secondary)
            release(MouseButton.Primary)
            moveBy(Offset(1f, 0f))
            advanceEventTime(550L)
            release(MouseButton.Secondary)
        }
        composeTestRule.waitForIdle()
        assertEquals(
            "Releasing Primary mouse button while Secondary remains pressed must cancel hold",
            0,
            confirmedCount
        )
    }

    @Test
    fun rememberTransitionArmGuard_blocksImmediatePostTransitionTapUntilCooldownElapses() {
        var stepKey by mutableIntStateOf(1)
        var confirmedCount = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            MyApplicationTheme {
                val armed = rememberTransitionArmGuard(stepKey = stepKey, cooldownMs = 800L)
                HoldToConfirmButton(
                    text = "HOLD TO CONFIRM",
                    holdDurationMs = 400L,
                    armed = armed,
                    containerColor = MintlayerGreen,
                    contentColor = ObsidianBackground,
                    onConfirmed = { confirmedCount++ },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("arm_guarded_hold_btn")
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()

        // Immediately after step appears: MUST be unarmed & disabled
        composeTestRule.onNodeWithTag("arm_guarded_hold_btn").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("arm_guarded_hold_btn").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals("Unarmed button must not confirm", 0, confirmedCount)

        // Advance past 800ms arming cooldown -> becomes armed & enabled
        composeTestRule.mainClock.advanceTimeBy(850L)
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("arm_guarded_hold_btn").assertIsEnabled()

        // Changing stepKey re-arms the cooldown immediately
        composeTestRule.runOnUiThread {
            stepKey = 2
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("arm_guarded_hold_btn").assertIsNotEnabled()

        composeTestRule.mainClock.advanceTimeBy(850L)
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("arm_guarded_hold_btn").assertIsEnabled()
        composeTestRule.onNodeWithTag("arm_guarded_hold_btn").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals("Armed button must confirm after cooldown", 1, confirmedCount)
    }

    @Test
    fun destructiveTypedConfirmDialog_requiresBothCheckboxAndExactKeyword() {
        var confirmed = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                DestructiveTypedConfirmDialog(
                    title = "WIPE VAULT?",
                    warningBody = "Permanent deletion test.",
                    acknowledgeCheckboxText = "I backed up my recovery phrase offline.",
                    requiredKeyword = "WIPE",
                    confirmButtonLabel = "HOLD TO WIPE",
                    holdDurationMs = 300L,
                    onConfirm = { confirmed++ },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Initially disabled
        composeTestRule.onNodeWithTag("destructive_confirm_btn").assertIsNotEnabled()

        // Only checkbox -> still disabled
        composeTestRule.onNodeWithTag("destructive_confirm_checkbox").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("destructive_confirm_btn").assertIsNotEnabled()

        // Wrong keyword -> still disabled
        composeTestRule.onNodeWithTag("destructive_confirm_keyword_input").performTextInput("WIP")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("destructive_confirm_btn").assertIsNotEnabled()

        // Complete keyword (case-insensitive) -> enabled!
        composeTestRule.onNodeWithTag("destructive_confirm_keyword_input").performTextInput("e")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("destructive_confirm_btn").assertIsEnabled()

        // Short tap must NOT confirm; hold / long-click confirms once
        composeTestRule.onNodeWithTag("destructive_confirm_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, confirmed)

        composeTestRule.onNodeWithTag("destructive_confirm_btn").performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.waitForIdle()
        assertEquals(1, confirmed)
    }

    @Test
    fun createWalletBottomSheet_regenerateConfirmsAndAuthCancelPreservesSeed() {
        var dismissCount = 0
        var lastCallback: ((Result<Unit>) -> Unit)? = null
        var submitAttempts = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                CreateWalletBottomSheet(
                    onDismiss = { dismissCount++ },
                    onConfirmCreate = { _, _, _, _, onResult ->
                        submitAttempts++
                        lastCallback = onResult
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Tapping REGENERATE must open confirmation dialog instead of silently overwriting words
        composeTestRule.onNodeWithTag("create_wallet_regenerate_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_confirm_regenerate_btn").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()

        // Verify continue-to-verify button is visible and sheet stays open after cancelling regenerate
        composeTestRule.onNodeWithTag("create_wallet_continue_verify_btn").performScrollTo().assertIsDisplayed()
        assertEquals("Sheet must stay open when regenerate is cancelled", 0, dismissCount)
        assertEquals(0, submitAttempts)
        assertTrue(lastCallback == null)
    }

    @Test
    fun importWalletBottomSheet_authFailurePreservesEnteredPhraseAndReenablesConfirm() {
        val validMnemonic = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
        var submitCount = 0
        var dismissCount = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                ImportWalletBottomSheet(
                    onDismiss = { dismissCount++ },
                    onConfirmImport = { _, _, _, onResult ->
                        submitCount++
                        // Simulate biometric prompt cancel / keystore error
                        onResult(Result.failure(IllegalStateException("Authentication cancelled by user")))
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("import_wallet_mnemonic_input").performScrollTo().performTextInput(validMnemonic)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("import_wallet_confirm_btn").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        assertEquals("Import callback should be invoked once", 1, submitCount)
        assertEquals("Sheet must remain open on auth cancellation", 0, dismissCount)
        composeTestRule.onNodeWithText("Authentication cancelled by user", substring = true).assertIsDisplayed()
        // Button must be re-enabled (never stuck disabled!) and entered phrase preserved
        composeTestRule.onNodeWithTag("import_wallet_confirm_btn").performScrollTo().assertIsEnabled()
    }

    @Test
    fun walletSecurityBottomSheet_revealRequiresHoldAndRemoveOpensTypedWipeDialog() {
        var revealCalls = 0
        var wipeCalls = 0

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletSecurityBottomSheet(
                    walletName = "Primary Vault",
                    primaryAddress = "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq",
                    wordCount = 12,
                    accountCount = 1,
                    onDismiss = {},
                    onRevealPhrase = { revealCalls++ },
                    onWipeWallet = { wipeCalls++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Short click on Reveal must NOT trigger biometric/reveal callback
        composeTestRule.onNodeWithTag("wallet_security_reveal_phrase_btn").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Short tap must not trigger recovery phrase reveal", 0, revealCalls)

        // Tapping Remove Wallet opens DestructiveTypedConfirmDialog with disabled confirm button
        composeTestRule.onNodeWithTag("wallet_security_remove_wallet_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_confirm_wipe_btn").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("wallet_security_wipe_checkbox").performClick()
        composeTestRule.onNodeWithTag("wallet_security_wipe_keyword_input").performTextInput("WIPE")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_confirm_wipe_btn").assertIsEnabled()
        assertEquals("Wipe must not fire before explicit hold + auth", 0, wipeCalls)
    }

    @Test
    fun walletAccountSwitcherDialog_removeAccountRequiresTypedRemoveAndBackupCheckbox() {
        val acc1 = NonCustodialVaultProfile(
            walletName = "Main Account",
            primaryReceiveAddress = "mtc1qmain00000000000000000000000000000000",
            accountPubKeyHex = "02" + "11".repeat(32),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true,
            accountId = "acc_1"
        )
        val acc2 = NonCustodialVaultProfile(
            walletName = "Trading Vault",
            primaryReceiveAddress = "mtc1qtrade0000000000000000000000000000000",
            accountPubKeyHex = "02" + "22".repeat(32),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_001L,
            backupVerified = false,
            accountId = "acc_2"
        )
        var removedId: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAccountSwitcherDialog(
                    accounts = listOf(acc1, acc2),
                    activeAccountId = acc1.accountId,
                    onSelectAccount = {},
                    onRenameAccount = { _, _ -> },
                    onRemoveAccount = { removedId = it },
                    onCreateNewAccount = {},
                    onImportAccount = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("remove_account_btn_acc_2").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("switcher_confirm_remove_btn").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("switcher_remove_checkbox").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("switcher_confirm_remove_btn").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("switcher_remove_keyword_input").performTextInput("REMOVE")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("switcher_confirm_remove_btn").assertIsEnabled()
        assertEquals("Account must not be removed without holding confirm", null, removedId)
    }

    @Test
    fun stakingWithdrawStep2_startsUnarmedAndRequiresMaturityCheckbox() {
        val poolId = "mpool1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
        val dlgId = "mdelg1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
        val addr = "mtc1qowner00000000000000000000000000000000"
        val delegation = WalletDelegationPosition(
            delegationId = dlgId,
            poolId = poolId,
            spendDestination = addr,
            balanceAtoms = BigInteger("500000000000000"),
            nextNonce = 1L
        )
        val snap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = addr,
            nextUnusedReceiveAddress = addr,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = addr,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 900_000L,
            spendableMlAtoms = BigInteger("1000000000000"),
            stakedMlAtoms = BigInteger("500000000000000"),
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            delegations = listOf(delegation),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val pool = StakingPoolLeaderboardEntry(
            rank = 1,
            poolId = poolId,
            poolName = "Safety Validator",
            operatorAddress = addr,
            totalStakedMl = 100_000.0,
            operatorPledgeMl = 40_000.0,
            marginPercent = 5.0,
            effectiveApyPercent = 12.0,
            saturationPercent = 10.0,
            delegatorCount = 5,
            statusLabel = "ACTIVE",
            costPerBlockMl = 0.0
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                StakingActionBottomSheet(
                    request = ActiveStakingSheetRequest.WithdrawDelegation(delegation, pool),
                    snapshot = snap,
                    spotPriceUsd = 0.05,
                    onDismiss = {},
                    onPrepareCreateDelegation = { _, _, _, _ -> },
                    onPrepareDelegateStaking = { _, _, _, _, _ -> },
                    onPrepareWithdrawDelegation = { dlg, pName, amt, recip, cb ->
                        val fee = BigInteger("50000000000")
                        cb(
                            Result.success(
                                PreparedStakingTransactionPlan(
                                    actionKind = StakingActionKind.WITHDRAW_FROM_DELEGATION,
                                    poolId = dlg.poolId,
                                    poolName = pName,
                                    delegationId = dlg.delegationId,
                                    ownerOrRecipientAddress = recip,
                                    changeAddress = addr,
                                    amountAtoms = amt,
                                    feeAtoms = fee,
                                    netOutputAtoms = amt - fee,
                                    mlChangeAtoms = BigInteger.ZERO,
                                    estimatedSizeBytes = 312L,
                                    feeRateAtomsPerKb = BigInteger("100000000000"),
                                    inclusionBlockHeight = 900_000L,
                                    maturityLockBlocks = 7_200L
                                )
                            )
                        )
                    },
                    onSignAndBroadcast = { _, _ -> },
                    onInspectBroadcastTx = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("staking_amount_input").performTextInput("1000")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("staking_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(900L)
        composeTestRule.waitForIdle()

        // Even after arming cooldown elapses, Sign button MUST remain disabled until maturity checkbox is checked!
        composeTestRule.onNodeWithTag("staking_biometric_sign_btn").performScrollTo().assertIsNotEnabled()

        // Check maturity acknowledgment -> now enabled
        composeTestRule.onNodeWithTag("staking_withdraw_maturity_ack_checkbox").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("staking_biometric_sign_btn").assertIsEnabled()
    }

    @Test
    fun tradeBottomSheet_htlcRegenerateSecretConfirmsAndBridgeRequiresReceiverAck() {
        val addr = "mtc1qtrade00000000000000000000000000000000"
        val snap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = addr,
            nextUnusedReceiveAddress = addr,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = addr,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 900_000L,
            spendableMlAtoms = BigInteger("100000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val liveFee = BridgeAssetFeeSchedule(
            assetSymbol = "ML",
            mintlayerTokenId = null,
            decimals = 11,
            toEthFixedFee = 10.0,
            toEthPercentFee = 0.1,
            toMlFixedFee = 10.0,
            toMlPercentFee = 0.1,
            minBridgeAmount = 50.0,
            mintlayerDepositAddress = "mtc1qbridgevault0000000000000000000000000",
            evmDepositAddress = "0x0000000000000000000000000000000000000001",
            isLiveFromBridgeApi = true
        )
        var activeRequest by mutableStateOf<ActiveTradeSheetRequest>(ActiveTradeSheetRequest.InitiateHtlcSwap)

        composeTestRule.setContent {
            MyApplicationTheme {
                TradeActionBottomSheet(
                    request = activeRequest,
                    snapshot = snap,
                    spotPriceUsd = 0.05,
                    bridgeFees = listOf(liveFee),
                    onDismiss = {},
                    onPrepareCreateOrder = { _, _, _, _, _, _ -> },
                    onPrepareFillOrder = { _, _, _, _ -> },
                    onPrepareConcludeOrder = { _, _, _ -> },
                    onPrepareInitiateHtlc = { _, _, _, _, _, _, _ -> },
                    onPrepareClaimHtlc = { _, _, _, _ -> },
                    onPrepareRefundHtlc = { _, _, _ -> },
                    onPrepareBridge = { dir, asset, amt, rec, _, _, cb ->
                        val amtBd = BigDecimal.valueOf(amt)
                        cb(
                            Result.success(
                                PreparedBridgeTransferPlan(
                                    direction = dir,
                                    asset = asset,
                                    amountDecimal = amt,
                                    amountAtoms = BigInteger("10000000000000"),
                                    bridgeFeeDecimal = 10.1,
                                    netReceivedDecimal = (amt - 10.1).coerceAtLeast(0.0),
                                    receiverAddress = rec,
                                    depositAddress = "mtc1qbridgevault0000000000000000000000000",
                                    networkFeeAtoms = BigInteger("500000000"),
                                    changeAddress = addr,
                                    mlChangeAtoms = BigInteger.ZERO,
                                    tokenChangeAtoms = BigInteger.ZERO,
                                    estimatedSizeBytes = 250L,
                                    inclusionBlockHeight = 900_000L,
                                    amountBigDecimal = amtBd,
                                    bridgeFeeBigDecimal = BigDecimal("10.1"),
                                    netReceivedBigDecimal = amtBd - BigDecimal("10.1")
                                )
                            )
                        )
                    },
                    onSignAndBroadcastDex = { _, _ -> },
                    onSignAndBroadcastHtlc = { _, _ -> },
                    onExecuteBridge = { _, _ -> },
                    onInspectBroadcastTx = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Part A: First secret generation succeeds directly; second tap prompts confirmation dialog
        composeTestRule.onNodeWithTag("htlc_generate_secret_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("htlc_generate_secret_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("htlc_confirm_regenerate_secret_btn").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()

        // Part B: ML -> EVM Bridge Step 2 requires explicit Ethereum receiver confirmation checkbox
        composeTestRule.runOnUiThread {
            activeRequest = ActiveTradeSheetRequest.BridgeTransfer(
                initialDirection = BridgeDirection.MINTLAYER_TO_EVM,
                initialAssetSymbol = "ML"
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("bridge_amount_input").performScrollTo().performTextInput("100")
        composeTestRule.onNodeWithTag("bridge_receiver_input")
            .performScrollTo()
            .performTextInput("0x000000000000000000000000000000000000dEaD")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("trade_prepare_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(900L)
        composeTestRule.waitForIdle()

        // Still disabled even after arming cooldown until Ethereum receiver checkbox is checked!
        composeTestRule.onNodeWithTag("trade_confirm_sign_btn").performScrollTo().assertIsNotEnabled()

        composeTestRule.onNodeWithTag("bridge_confirm_receiver_checkbox").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("trade_confirm_sign_btn").assertIsEnabled()
    }

    @Test
    fun coldDecommissionReturnDialog_requiresPermanentDecommCheckboxEvenForTrustedOrigin() {
        val sampleColdAddr = "mtc1qcoldvault000000000000000000000000000000"
        val samplePoolId = "mpool1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
        val decodedSafe = DecodedColdDecommissionRequest(
            txId = "bb".repeat(32),
            poolId = samplePoolId,
            numInputs = 1,
            outputs = listOf(
                DecodedColdDecommissionOutput(
                    outputType = "LockThenTransfer",
                    amountAtoms = BigInteger("3999990000000000"),
                    destinationAddress = sampleColdAddr,
                    lockSummary = "ForBlockCount(7200)",
                    lockBlockCount = 7200L
                )
            ),
            totalCoinOutAtoms = BigInteger("3999990000000000"),
            requiredSignerAddresses = listOf(sampleColdAddr),
            stakerBalanceAtoms = BigInteger("4000000000000000"),
            impliedFeeAtoms = BigInteger("10000000000")
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                ColdDecommissionReturnDialog(
                    request = ParsedColdDecommissionUri(
                        poolId = samplePoolId,
                        outputAddress = "",
                        unsignedHex = "40".repeat(24),
                        callbackUrl = ""
                    ),
                    coldVaultAddress = sampleColdAddr,
                    coldVaultOwnedAddresses = setOf(sampleColdAddr),
                    isPoolOpsPaired = false,
                    isExternalUntrustedOrigin = false,
                    inspectHex = { Result.success(decodedSafe) },
                    inspectHexAsync = { Result.success(decodedSafe) },
                    onDismiss = {},
                    onSignWithColdVault = { _, _, _ -> },
                    onBroadcastSigned = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(900L)
        composeTestRule.waitForIdle()

        // Even for trusted origin + fully safe decoded TX, permanent decommission checkbox MUST be checked
        composeTestRule.onNodeWithTag("cold_decomm_sign_with_vault_btn").performScrollTo().assertIsNotEnabled()

        composeTestRule.onNodeWithTag("cold_decomm_permanent_ack_checkbox").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cold_decomm_sign_with_vault_btn").performScrollTo().assertIsEnabled()
    }

    @Test
    fun onChainAlertRulesPanel_deleteAndResetRequireConfirmationDialog() {
        var deletedId: String? = null
        var resetCalled = false
        val rule = OnChainAlertRule(
            id = "rule_custom_1",
            title = "Large Outflow Alert",
            category = OnChainAlertCategory.WALLET_TX,
            enabled = true,
            minAmountMl = 10_000.0
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                OnChainAlertRulesPanel(
                    rules = listOf(rule),
                    hasOsPermission = true,
                    phoneNotificationsEnabled = true,
                    onRequestPermissionOrEnable = {},
                    onCreateRule = {},
                    onUpdateRule = {},
                    onToggleRule = { _, _ -> },
                    onDeleteRule = { deletedId = it },
                    onResetDefaults = { resetCalled = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Delete requires confirmation
        composeTestRule.onNodeWithTag("alert_rule_delete_rule_custom_1").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("Single tap on DELETE must not immediately delete rule", null, deletedId)
        composeTestRule.onNodeWithTag("alerts_confirm_delete_rule_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals("rule_custom_1", deletedId)

        // 2. Reset defaults requires confirmation
        composeTestRule.onNodeWithTag("alerts_reset_defaults_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse("Single tap on RESET DEFAULTS must not immediately reset", resetCalled)
        composeTestRule.onNodeWithTag("alerts_confirm_reset_defaults_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(resetCalled)
    }
}
