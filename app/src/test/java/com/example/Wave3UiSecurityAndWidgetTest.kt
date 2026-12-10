package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AlertTransactionType
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.NetworkType
import com.example.data.model.SurveillanceAlert
import com.example.data.model.WalletLabelType
import com.example.poolops.ParsedColdDecommissionUri
import com.example.ui.components.ColdDecommissionReturnDialog
import com.example.ui.components.DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
import com.example.ui.components.PoolOpsPairingDialog
import com.example.ui.components.SensitiveClipboardGuard
import com.example.ui.components.WindowSecurityGuard
import com.example.ui.components.computeExchangeHourlyVelocityMap
import com.example.ui.components.copySensitiveToClipboard
import com.example.ui.components.purgeTempQrCaptureFiles
import com.example.ui.dialogs.ActiveTradeSheetRequest
import com.example.ui.dialogs.TradeActionBottomSheet
import com.example.ui.dialogs.computeFeeSafeMlAmountText
import com.example.ui.dialogs.formatExactBridgeDecimal
import com.example.ui.screens.NATIVE_ONCHAIN_ALERT_FILTER_TYPES
import com.example.ui.screens.isNativeOnChainAlertVisible
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.DecodedColdDecommissionOutput
import com.example.wallet.DecodedColdDecommissionRequest
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.SpendableLockEncodingKind
import com.example.wallet.WalletAssetHolding
import com.example.wallet.WalletHtlcPosition
import com.example.widget.MintlayerAioWidgetProvider
import com.example.widget.MintlayerPoolOpsWidgetProvider
import com.example.widget.MintlayerWidgetRefreshReceiver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Wave3UiSecurityAndWidgetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        WindowSecurityGuard.resetForTests()
        SensitiveClipboardGuard.resetForTests()
        MintlayerAioWidgetProvider.resetRefreshThrottleForTests()
    }

    @Test
    fun p2_1_windowSecurityGuard_preservesPreExistingFlagSecureOnFinalRelease() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).create().get()
        val window = activity.window

        // Simulate App Lock or DialogProperties(SecureOn) setting FLAG_SECURE before acquire()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        assertTrue((window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)

        WindowSecurityGuard.acquire(window)
        WindowSecurityGuard.acquire(window)
        WindowSecurityGuard.release(window)
        assertTrue((window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)

        // Final release hits refCount == 0: MUST NOT strip pre-existing FLAG_SECURE
        WindowSecurityGuard.release(window)
        assertTrue(
            "Pre-existing FLAG_SECURE must never be stripped when WindowSecurityGuard refCount reaches 0",
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        // Unmatched release on an untracked window also never strips FLAG_SECURE
        WindowSecurityGuard.release(window)
        assertTrue((window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
    }

    @Test
    fun p2_2_copySensitiveToClipboard_autoClearsMatchingSecretAndPreservesLaterUnrelatedCopy() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        var fakeClockMs = 10_000L
        var lastDelayMs = -1L
        var scheduledTask: Runnable? = null

        SensitiveClipboardGuard.elapsedClockMs = { fakeClockMs }
        SensitiveClipboardGuard.scheduleDelayed = { delay, task ->
            lastDelayMs = delay
            scheduledTask = task
        }
        SensitiveClipboardGuard.cancelScheduled = { task ->
            if (scheduledTask === task) scheduledTask = null
        }

        val secret = "ab".repeat(32)
        copySensitiveToClipboard(ctx, "HTLC Secret Preimage", secret)

        assertTrue(
            "Auto-clear TTL must be within 30–45 seconds",
            lastDelayMs in 30_000L..45_000L && lastDelayMs == DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
        )
        assertEquals(secret, cm.primaryClip?.getItemAt(0)?.text?.toString())
        assertNotNull(scheduledTask)

        // 1. Timer fires while clipboard still holds the secret -> must clear clipboard
        fakeClockMs += lastDelayMs
        scheduledTask!!.run()
        val afterClear = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("Matching sensitive secret should be cleared after TTL", afterClear.isEmpty())

        // 2. Copy a second secret, then user copies unrelated content before TTL -> must NOT wipe unrelated copy
        val secret2 = "cd".repeat(32)
        copySensitiveToClipboard(ctx, "HTLC Secret Preimage", secret2)
        val task2 = scheduledTask!!
        cm.setPrimaryClip(ClipData.newPlainText("User Note", "keep-my-later-copy"))
        fakeClockMs += lastDelayMs
        task2.run()
        assertEquals(
            "Unrelated later user copy must not be wiped by sensitive clipboard auto-clear",
            "keep-my-later-copy",
            cm.primaryClip?.getItemAt(0)?.text?.toString()
        )
    }

    @Test
    fun p2_9_privilegedDeepLinkGuard_blocksBrowsableAndStripsUntrustedOverrides() {
        val browsableIntent = Intent(Intent.ACTION_VIEW, Uri.parse("mintlayeraio://pair-poolops?v=1")).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        assertTrue(PrivilegedDeepLinkGuard.isRejectedBrowsableIntent(browsableIntent))

        val normalIntent = Intent(Intent.ACTION_VIEW, Uri.parse("mintlayeraio://pair-poolops?v=1"))
        assertFalse(PrivilegedDeepLinkGuard.isRejectedBrowsableIntent(normalIntent))

        val maliciousColdUri = Uri.parse(
            "mintlayeraio://sign-cold-decommission?v=1&pool_id=mpool1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq&" +
                "output_address=mtc1qattackeraddress000000000000000000000000&" +
                "callback_url=https://evil.example/api/poolops/v1/cold-decommission/broadcast&" +
                "unsigned_hex=400102030405060708090a0b0c0d0e0f10&nonce=0123456789abcdef"
        )
        val sanitized = PrivilegedDeepLinkGuard.sanitizeExternalColdDecommissionUri(maliciousColdUri)
        val parsedSanitized = Uri.parse(sanitized)
        assertNull("Untrusted output_address override must be stripped", parsedSanitized.getQueryParameter("output_address"))
        assertNull("Untrusted callback_url override must be stripped", parsedSanitized.getQueryParameter("callback_url"))
        assertEquals("mpool1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq", parsedSanitized.getQueryParameter("pool_id"))
        assertEquals("400102030405060708090a0b0c0d0e0f10", parsedSanitized.getQueryParameter("unsigned_hex"))
        assertEquals("0123456789abcdef", parsedSanitized.getQueryParameter("nonce"))

        // Verify ViewModel defense-in-depth flags external origin and strips overrides
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            vm.receivePoolOpsColdDecommissionDeepLink(maliciousColdUri.toString(), fromExternalOrigin = true)
            assertTrue(vm.pendingColdDecommFromExternalOrigin.value)
            val pending = vm.pendingColdDecommission.value
            assertNotNull(pending)
            assertEquals("", pending!!.outputAddress)
            assertEquals("", pending.callbackUrl)

            vm.clearPendingColdDecommission()
            assertFalse(vm.pendingColdDecommFromExternalOrigin.value)

            vm.receivePoolOpsPairingDeepLink("mintlayeraio://pair-poolops?v=1&base_url=https://node.ts.net&token=abc&node_id=n1", fromExternalOrigin = true)
            assertTrue(vm.pendingPoolOpsPairFromExternalOrigin.value)
            vm.clearPendingPoolOpsPairUri()
            assertFalse(vm.pendingPoolOpsPairFromExternalOrigin.value)
        } finally {
            vm.closeForTest()
        }
    }

    @Test
    fun p2_9_externalOriginModalsRequireExplicitConfirmationBeforeAction() {
        val sampleColdAddr = "mtc1qcoldvault000000000000000000000000000000"
        val samplePoolId = "mpool1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
        val decodedSafe = DecodedColdDecommissionRequest(
            txId = "aa".repeat(32),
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
                    isExternalUntrustedOrigin = true,
                    inspectHex = { Result.success(decodedSafe) },
                    onDismiss = {},
                    onSignWithColdVault = { _, _, _ -> },
                    onBroadcastSigned = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cold_decomm_external_origin_warning").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cold_decomm_sign_with_vault_btn").assertIsNotEnabled()
    }

    @Test
    fun p2_9_pairingDialogExternalOriginRequiresExplicitConfirmation() {
        composeTestRule.setContent {
            MyApplicationTheme {
                PoolOpsPairingDialog(
                    initialPairingUri = "mintlayeraio://pair-poolops?v=1&base_url=https://staker.tailnet.ts.net&token=mlpo_live_1234567890&node_id=home-01&label=Home",
                    isExternalUntrustedOrigin = true,
                    onDismiss = {},
                    onConfirmPair = { _, _, _, _, _, _ -> },
                    onConfirmCodePair = { _, _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("poolops_external_origin_warning").assertIsDisplayed()
        composeTestRule.onNodeWithTag("poolops_confirm_pair_btn").assertIsNotEnabled()
    }

    @Test
    fun p2_10_widgetRefreshReceiverIsInternalNonExportedAndRateLimited() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val pm = ctx.packageManager

        val refreshInfo = pm.getReceiverInfo(ComponentName(ctx, MintlayerWidgetRefreshReceiver::class.java), 0)
        assertFalse("MintlayerWidgetRefreshReceiver MUST be exported=false", refreshInfo.exported)

        // Exported AppWidgetProviders must ignore spoofed custom refresh broadcasts
        MintlayerAioWidgetProvider.resetRefreshThrottleForTests()
        val spoofIntent = Intent(MintlayerAioWidgetProvider.ACTION_REFRESH_WIDGET)
        MintlayerAioWidgetProvider().onReceive(ctx, spoofIntent)
        MintlayerPoolOpsWidgetProvider().onReceive(ctx, spoofIntent)

        // Throttle must still be fresh (providers ignored spoofIntent)
        assertTrue(MintlayerAioWidgetProvider.shouldAcceptRefreshBroadcast(nowMs = 100_000L))
        // Immediate burst within 20s cooldown must be rejected
        assertFalse(MintlayerAioWidgetProvider.shouldAcceptRefreshBroadcast(nowMs = 105_000L))
        assertFalse(MintlayerAioWidgetProvider.shouldAcceptRefreshBroadcast(nowMs = 119_999L))
        // After cooldown elapses, refresh is accepted again
        assertTrue(MintlayerAioWidgetProvider.shouldAcceptRefreshBroadcast(nowMs = 120_000L))
    }

    @Test
    fun p2_12_p2_14_stakingFeeSafeMaxAndBridgePrecisionAndBtcHtlcEstimator() {
        // P2-14: Exact BigInteger RoundingMode.DOWN — NEVER rounds up past (spendable - dynamicFee)
        val spendableAtoms = BigInteger("1000009999999") // 10.00009999999 ML
        val maxSingleUtxoText = computeFeeSafeMlAmountText(
            spendableMlAtoms = spendableAtoms,
            spendableCoinUtxoCount = 1,
            fractionNumerator = 1L,
            fractionDenominator = 1L
        )
        val parsedAtoms = MintlayerTransactionBuilder.parseStrictMlToAtoms(maxSingleUtxoText).getOrThrow()
        val expectedFeeSingle = MintlayerTransactionBuilder.computeFeeAtoms(
            estimatedBytes = 220L + 115L + 96L,
            feeRateAtomsPerKb = BigInteger("100000000000")
        )
        assertEquals(spendableAtoms - expectedFeeSingle, parsedAtoms)
        assertTrue(parsedAtoms + expectedFeeSingle <= spendableAtoms)

        // Multi-UTXO dynamic fee reserve scales above 1.0 ML automatically (12 UTXOs -> 1,696 B -> 2 KB -> 2.0 ML fee)
        val maxMultiUtxoText = computeFeeSafeMlAmountText(
            spendableMlAtoms = spendableAtoms,
            spendableCoinUtxoCount = 12,
            fractionNumerator = 1L,
            fractionDenominator = 1L
        )
        val parsedMultiAtoms = MintlayerTransactionBuilder.parseStrictMlToAtoms(maxMultiUtxoText).getOrThrow()
        val expectedFeeMulti = MintlayerTransactionBuilder.computeFeeAtoms(
            estimatedBytes = 220L + 12L * 115L + 96L,
            feeRateAtomsPerKb = BigInteger("100000000000")
        )
        assertEquals(BigInteger("200000000000"), expectedFeeMulti)
        assertEquals(spendableAtoms - expectedFeeMulti, parsedMultiAtoms)

        // P2-12: EVM Bridge exact decimal formatting (never truncates to %.4f)
        assertEquals("12.34567890123", formatExactBridgeDecimal(BigDecimal("12.34567890123"), 11))
        assertEquals("0.00001234", formatExactBridgeDecimal(BigDecimal("0.00001234"), 8))
        assertEquals("100", formatExactBridgeDecimal(BigDecimal("100.00000000"), 8))
        assertEquals("0", formatExactBridgeDecimal(BigDecimal.ZERO, 11))

        // P2-12: Unified BTC HTLC Claim/Refund estimator constants
        assertEquals(180, BitcoinWalletSyncAndTxEngine.HTLC_CLAIM_ESTIMATED_VBYTES)
        assertEquals(170, BitcoinWalletSyncAndTxEngine.HTLC_REFUND_ESTIMATED_VBYTES)
        assertEquals(250L, BitcoinWalletSyncAndTxEngine.HTLC_MIN_FEE_SATS)
        assertEquals(250L, BitcoinWalletSyncAndTxEngine.estimateHtlcSpendFeeSats(isRefund = false, feeRateSatPerVb = 1.0))
        assertEquals(1800L, BitcoinWalletSyncAndTxEngine.estimateHtlcSpendFeeSats(isRefund = false, feeRateSatPerVb = 10.0))
        assertEquals(1700L, BitcoinWalletSyncAndTxEngine.estimateHtlcSpendFeeSats(isRefund = true, feeRateSatPerVb = 10.0))
    }

    @Test
    fun p2_15_htlcSheetFailsClosedOnNullLockValueAndFormatsNonBlockCountLocks() {
        val untilHeightLabel = MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(
            lockKind = SpendableLockEncodingKind.UNTIL_HEIGHT,
            lockValue = 800_000L
        )
        assertFalse("UNTIL_HEIGHT must not format as ForBlockCount hours", untilHeightLabel.contains("~"))
        assertTrue(untilHeightLabel.contains("800,000") || untilHeightLabel.contains("800000"))

        val nullLabel = MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(
            lockKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT,
            lockValue = null
        )
        assertFalse("Null lockValue must never fabricate 720 blocks", nullLabel.contains("720"))

        val brokenHtlc = WalletHtlcPosition(
            sourceTxId = "b".repeat(64),
            outputIndex = 0,
            amountAtoms = BigInteger("5000000000000"),
            refundTimelockBlocks = null,
            refundLockKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                TradeActionBottomSheet(
                    request = ActiveTradeSheetRequest.RefundHtlcSwap(brokenHtlc),
                    snapshot = null,
                    bridgeFees = emptyList(),
                    spotPriceUsd = 0.05,
                    onDismiss = {},
                    onPrepareCreateOrder = { _, _, _, _, _, _ -> },
                    onPrepareFillOrder = { _, _, _, _ -> },
                    onPrepareConcludeOrder = { _, _, _ -> },
                    onSignAndBroadcastDex = { _, _ -> },
                    onPrepareInitiateHtlc = { _, _, _, _, _, _, _ -> },
                    onPrepareClaimHtlc = { _, _, _, _ -> },
                    onPrepareRefundHtlc = { _, _, _ -> },
                    onSignAndBroadcastHtlc = { _, _ -> },
                    onPrepareBridge = { _, _, _, _, _, _, _ -> },
                    onExecuteBridge = { _, _ -> },
                    onInspectBroadcastTx = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("trade_prepare_btn").assertIsNotEnabled()
    }

    @Test
    fun p2_4_partialSyncNeverRegressesIndicesOrClobbersVerifiedTokenHoldings() {
        val primaryAddr = "mtc1qprimarywallet00000000000000000000000000"
        val verifiedToken = WalletAssetHolding(
            tokenId = "mmltk1goldtoken000000000000000000000000000000",
            symbol = "GOLD",
            decimals = 8,
            spendableAtoms = BigInteger("50000000000")
        )
        val previousVerified = NonCustodialWalletSnapshot(
            primaryReceiveAddress = primaryAddr,
            nextUnusedReceiveAddress = "mtc1qrecv12",
            nextUnusedChangeAddress = "mtc1qchg08",
            nextUnusedReceiveIndex = 12,
            nextUnusedChangeIndex = 8,
            spendableMlAtoms = BigInteger("10000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = listOf(verifiedToken),
            mergedTransactionIds = emptyList(),
            chainTipHeight = 750_000L,
            isCompleteGapVerified = true
        )
        // Partial HTTP-429 truncated sync: slightly higher ML on addr 0, but missed addr 3 (tokens) and regressed indices!
        val partialTruncated = NonCustodialWalletSnapshot(
            primaryReceiveAddress = primaryAddr,
            nextUnusedReceiveAddress = "mtc1qrecv02",
            nextUnusedChangeAddress = "mtc1qchg01",
            nextUnusedReceiveIndex = 2,
            nextUnusedChangeIndex = 1,
            spendableMlAtoms = BigInteger("11000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList(),
            chainTipHeight = 750_005L,
            isCompleteGapVerified = false
        )

        // Indices must NEVER update on partial sync
        assertNull(
            MintlayerSurveillanceViewModel.computeNonRegressingAddressIndices(
                existingReceiveIndex = 12,
                existingChangeIndex = 8,
                incoming = partialTruncated
            )
        )
        // Even on complete sync, indices must be monotonic non-regressing
        val completeWithLower = partialTruncated.copy(isCompleteGapVerified = true)
        assertEquals(
            12 to 8,
            MintlayerSurveillanceViewModel.computeNonRegressingAddressIndices(
                existingReceiveIndex = 12,
                existingChangeIndex = 8,
                incoming = completeWithLower
            )
        )

        // Reconciled partial snapshot preserves verified MLS-01 tokens & monotonic indices
        val reconciled = MintlayerSurveillanceViewModel.reconcilePartialWalletSnapshot(
            previous = previousVerified,
            incoming = partialTruncated
        )
        assertEquals(1, reconciled.tokenHoldings.size)
        assertEquals(verifiedToken.tokenId, reconciled.tokenHoldings.first().tokenId)
        assertEquals(verifiedToken.spendableAtoms, reconciled.tokenHoldings.first().spendableAtoms)
        assertEquals(12, reconciled.nextUnusedReceiveIndex)
        assertEquals(8, reconciled.nextUnusedChangeIndex)
        assertEquals("mtc1qrecv12", reconciled.nextUnusedReceiveAddress)
        assertEquals("mtc1qchg08", reconciled.nextUnusedChangeAddress)
        assertFalse(reconciled.isCompleteGapVerified)
    }

    @Test
    fun p3_4_accountSwitchAndRemovalBlockedWhileTxExecutionMutexIsLocked() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MintlayerSurveillanceViewModel(app, autoStartNetworkSync = false)
        try {
            assertTrue(vm.tryAcquireTxExecutionLockForTest())
            assertTrue(vm.isTxExecutionLocked())

            vm.switchWalletAccount("some-other-account")
            assertTrue(
                vm.nonCustodialStatusMessage.value.orEmpty().contains("broadcast is in progress", ignoreCase = true)
            )

            vm.removeWalletAccount("some-other-account")
            assertTrue(
                vm.nonCustodialStatusMessage.value.orEmpty().contains("broadcast is in progress", ignoreCase = true)
            )
        } finally {
            vm.releaseTxExecutionLockForTest()
            vm.closeForTest()
        }
    }

    @Test
    fun p3_6_purgeTempQrCaptureFilesDeletesImmediately() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val exportsDir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val tempQr = File(exportsDir, "qr_capture_${System.currentTimeMillis()}.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        }
        assertTrue(tempQr.exists())

        val deleted = purgeTempQrCaptureFiles(ctx, tempQr.absolutePath)
        assertTrue(deleted >= 1)
        assertFalse("Temp QR capture photo must be deleted immediately", tempQr.exists())
    }

    @Test
    fun p2_17_deprecatedCexAlertsFilteredOutWhileNativeDexAndOnChainRemainIntact() {
        assertFalse(
            "Deprecated SENDING_TO_EXCHANGE CEX filter must be removed from AlertsScreen",
            AlertTransactionType.SENDING_TO_EXCHANGE in NATIVE_ONCHAIN_ALERT_FILTER_TYPES
        )
        assertTrue(AlertTransactionType.STAKING_OR_DELEGATION in NATIVE_ONCHAIN_ALERT_FILTER_TYPES)
        assertTrue(AlertTransactionType.HTLC_ATOMIC_SWAP in NATIVE_ONCHAIN_ALERT_FILTER_TYPES)
        assertTrue(AlertTransactionType.BUYING_COINS in NATIVE_ONCHAIN_ALERT_FILTER_TYPES)

        val cexGateAlert = SurveillanceAlert(
            id = "cex_1",
            timestamp = 1_760_000_000_000L,
            title = "Gate Deposit",
            message = "Legacy CEX alert",
            walletAddress = "mtc1qtest",
            walletLabel = WalletLabelType.RETAIL,
            transactionType = AlertTransactionType.SENDING_TO_EXCHANGE,
            amountMl = 5_000.0,
            exchange = ExchangeType.GATE_IO,
            isWithdrawal = false
        )
        val nativeDexAlert = cexGateAlert.copy(
            id = "dex_1",
            title = "DEX Fill",
            transactionType = AlertTransactionType.BUYING_COINS,
            exchange = ExchangeType.MINTLAYER_DEX
        )
        val nativeStakingAlert = cexGateAlert.copy(
            id = "stk_1",
            title = "Delegation",
            transactionType = AlertTransactionType.STAKING_OR_DELEGATION,
            exchange = null
        )

        assertFalse(isNativeOnChainAlertVisible(cexGateAlert))
        assertTrue(isNativeOnChainAlertVisible(nativeDexAlert))
        assertTrue(isNativeOnChainAlertVisible(nativeStakingAlert))

        // Native MINTLAYER_DEX flows must be bucketed by computeExchangeHourlyVelocityMap
        val nowMs = 1_760_500_000_000L
        val dexFlows = listOf(
            ExchangeFlow(
                id = "dex_flow_1",
                timestamp = nowMs - 2 * 60_000L,
                flowType = FlowType.WITHDRAWAL,
                exchange = ExchangeType.MINTLAYER_DEX,
                sourceAddress = "mtc1qsrc",
                sourceWalletLabel = WalletLabelType.RETAIL,
                destinationAddress = "mtc1qdst",
                destinationWalletLabel = WalletLabelType.RETAIL,
                amount = 1_500.0,
                totalUsd = 60.0,
                txHash = "a".repeat(64),
                network = NetworkType.MAINNET
            )
        )
        val velMap = computeExchangeHourlyVelocityMap(trades = emptyList(), flows = dexFlows, nowTimestampMs = nowMs)
        val dexSnap = velMap.getValue(ExchangeType.MINTLAYER_DEX)
        assertEquals(1_500.0, dexSnap.totalOutflow1hMl, 0.01)
        assertTrue(dexSnap.hasActivity1h)
    }
}
