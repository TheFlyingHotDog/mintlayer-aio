package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.remote.MintlayerLockType
import com.example.ui.components.ActiveStakingPositionsCard
import com.example.ui.components.StakingPoolStatusExplorerCard
import com.example.ui.components.isResidualOrHiddenDelegation
import com.example.ui.dialogs.ActiveStakingSheetRequest
import com.example.ui.dialogs.StakingActionBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.wallet.DelegationWithdrawInputSpec
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerStakingTransactionBuilder
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PreparedStakingTransactionPlan
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.StakingActionKind
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletDelegationPosition
import com.example.wallet.WalletUnbondingLockPosition
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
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
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class StakingDelegationLifecycleTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 29 + i * 13) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 31 + index * 17 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private val receiveAddr0 = deterministicMtc(0, 0)
    private val receiveAddr1 = deterministicMtc(0, 1)
    private val changeAddr0 = deterministicMtc(1, 0)
    private val poolIdActive = deterministicBech32m("mpool", 7)
    private val poolIdDecomm = deterministicBech32m("mpool", 99)
    private val delegationIdExisting = deterministicBech32m("mdelg", 42)
    private val delegationIdPredicted = deterministicBech32m("mdelg", 77)

    private val fakeCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(32) { 1 }, ByteArray(33) { 2 }, receiveAddr0)

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun stakingMaturityBlockCount(blockHeight: Long): Long = 7_200L

        override fun predictDelegationId(inputs: List<SpendableUtxoInputSpec>): String = delegationIdPredicted

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 220L + inputs.size * 110L + outputs.size * 48L

        override fun estimateStakingWithdrawSizeBytes(
            withdrawInput: DelegationWithdrawInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 260L + extraCoinInputs.size * 110L + outputs.size * 52L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "11".repeat(32),
            signedTxHex = "cafe".repeat(32),
            estimatedSizeBytes = estimateTransferSizeBytes(inputs, outputs),
            predictedDelegationId = delegationIdPredicted
        )

        override fun buildAndSignDelegationWithdraw(
            mnemonic: String,
            passphrase: String?,
            withdrawInput: DelegationWithdrawInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "22".repeat(32),
            signedTxHex = "beef".repeat(32),
            estimatedSizeBytes = estimateStakingWithdrawSizeBytes(withdrawInput, extraCoinInputs, outputs)
        )
    }

    private fun buildSnapshot(
        spendableMlAtoms: BigInteger = BigInteger("100000000000000"), // 1,000 ML
        delegatedMlAtoms: BigInteger = BigInteger("2500000000000000") // 25,000 ML
    ): NonCustodialWalletSnapshot {
        val utxo = SpendableUtxoInputSpec(
            sourceIdHex = "aa".repeat(32),
            outputIndex = 0,
            isBlockReward = false,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = spendableMlAtoms
        )
        return NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr1,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = changeAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 450_000L,
            spendableMlAtoms = spendableMlAtoms,
            stakedMlAtoms = delegatedMlAtoms,
            unbondingLockedMlAtoms = BigInteger("50000000000000"), // 500 ML unbonding
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(
                DerivedHdAddressState(
                    address = receiveAddr0,
                    chainType = HdChainType.EXTERNAL,
                    index = 0,
                    liquidAtoms = spendableMlAtoms,
                    txHistoryIds = listOf("aa".repeat(32))
                ),
                DerivedHdAddressState(address = receiveAddr1, chainType = HdChainType.EXTERNAL, index = 1),
                DerivedHdAddressState(address = changeAddr0, chainType = HdChainType.CHANGE, index = 0)
            ),
            spendableUtxos = if (spendableMlAtoms > BigInteger.ZERO) listOf(utxo) else emptyList(),
            delegations = listOf(
                WalletDelegationPosition(
                    delegationId = delegationIdExisting,
                    poolId = poolIdActive,
                    spendDestination = receiveAddr0,
                    balanceAtoms = delegatedMlAtoms,
                    nextNonce = 4L,
                    creationBlockHeight = 410_000L
                )
            ),
            unbondingLocks = listOf(
                WalletUnbondingLockPosition(
                    sourceTxId = "cc".repeat(32),
                    outputIndex = 0,
                    destinationAddress = receiveAddr0,
                    amountAtoms = BigInteger("50000000000000"),
                    lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                    lockValue = 7_200L,
                    remainingBlocksEstimate = 3_600L
                )
            ),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf("aa".repeat(32))
        )
    }

    private fun buildSamplePool(
        poolId: String = poolIdActive,
        poolName: String = "Mintlayer Validator Alpha",
        isDecommissioned: Boolean = false
    ) = StakingPoolLeaderboardEntry(
        rank = 1,
        poolId = poolId,
        poolName = poolName,
        operatorAddress = receiveAddr0,
        totalStakedMl = 2_400_000.0,
        operatorPledgeMl = 120_000.0,
        delegatedBalanceMl = 2_280_000.0,
        marginPercent = 5.0,
        costPerBlockMl = 10.0,
        effectiveApyPercent = if (isDecommissioned) 0.0 else 14.25,
        decommissionDestination = receiveAddr0,
        saturationPercent = 42.0,
        statusLabel = if (isDecommissioned) "DECOMMISSIONED" else "OPTIMAL YIELD",
        isDecommissioned = isDecommissioned,
        delegatorCount = 48
    )

    @Test
    fun `prepareCreateDelegation predicts deterministic mdelg1 and accounts exact fee and change`() = runTest {
        val builder = MintlayerStakingTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = null)
        val snap = buildSnapshot(spendableMlAtoms = BigInteger("10000000000000")) // 100 ML

        val res = builder.prepareCreateDelegation(
            snapshot = snap,
            poolId = poolIdActive,
            poolName = "Mintlayer Validator Alpha",
            ownerAddress = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000") // 1 ML/KB
        )

        assertTrue("CreateDelegation plan should succeed: ${res.exceptionOrNull()}", res.isSuccess)
        val plan = res.getOrThrow()
        assertEquals(StakingActionKind.CREATE_DELEGATION, plan.actionKind)
        assertEquals(delegationIdPredicted, plan.delegationId)
        assertEquals(poolIdActive, plan.poolId)
        assertTrue(plan.feeAtoms > BigInteger.ZERO)
        assertEquals(snap.spendableMlAtoms - plan.feeAtoms, plan.mlChangeAtoms)
        assertTrue(plan.outputs.any { it is TransferOutputSpec.CreateDelegation && it.poolId == poolIdActive && it.ownerAddress == receiveAddr1 })
    }

    @Test
    fun `prepareDelegateStaking enforces spendable ML fee headroom and builds DelegateStaking output`() = runTest {
        val builder = MintlayerStakingTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = null)
        val snap = buildSnapshot(spendableMlAtoms = BigInteger("10000000000000")) // 100 ML

        // Attempting to delegate full 100 ML leaves 0 for network fee -> must fail cleanly
        val failRes = builder.prepareDelegateStaking(
            snapshot = snap,
            delegationId = delegationIdExisting,
            poolId = poolIdActive,
            poolName = "Mintlayer Validator Alpha",
            stakeAmountAtoms = BigInteger("10000000000000"),
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Full balance delegation without fee headroom must fail", failRes.isFailure)
        assertTrue(failRes.exceptionOrNull()?.message?.contains("Insufficient spendable ML") == true)

        // Delegating 90 ML leaves 10 ML headroom -> must succeed with exact change
        val okRes = builder.prepareDelegateStaking(
            snapshot = snap,
            delegationId = delegationIdExisting,
            poolId = poolIdActive,
            poolName = "Mintlayer Validator Alpha",
            stakeAmountAtoms = BigInteger("9000000000000"),
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("90 ML delegation with 100 ML spendable should succeed: ${okRes.exceptionOrNull()}", okRes.isSuccess)
        val plan = okRes.getOrThrow()
        assertEquals(StakingActionKind.DELEGATE_STAKING, plan.actionKind)
        assertEquals(BigInteger("9000000000000"), plan.amountAtoms)
        assertEquals(snap.spendableMlAtoms - plan.amountAtoms - plan.feeAtoms, plan.mlChangeAtoms)
        assertTrue(plan.outputs.any { it is TransferOutputSpec.DelegateStaking && it.delegationId == delegationIdExisting })
    }

    @Test
    fun `prepareWithdrawFromDelegation applies consensus maturity lock and computes net LockThenTransfer`() = runTest {
        val builder = MintlayerStakingTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = null)
        val snap = buildSnapshot(delegatedMlAtoms = BigInteger("2500000000000000")) // 25,000 ML
        val delegation = snap.delegations.first()

        // Over-balance withdrawal must fail
        val overRes = builder.prepareWithdrawFromDelegation(
            snapshot = snap,
            delegation = delegation,
            poolName = "Mintlayer Validator Alpha",
            withdrawAmountAtoms = BigInteger("3000000000000000"),
            recipientAddress = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Over-balance withdrawal must fail", overRes.isFailure)

        // Valid 5,000 ML withdrawal must produce a 7,200-block LockThenTransfer output
        val withdrawAtoms = BigInteger("500000000000000")
        val okRes = builder.prepareWithdrawFromDelegation(
            snapshot = snap,
            delegation = delegation,
            poolName = "Mintlayer Validator Alpha",
            withdrawAmountAtoms = withdrawAtoms,
            recipientAddress = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Valid withdrawal should succeed: ${okRes.exceptionOrNull()}", okRes.isSuccess)
        val plan = okRes.getOrThrow()
        assertEquals(StakingActionKind.WITHDRAW_FROM_DELEGATION, plan.actionKind)
        assertEquals(7_200L, plan.maturityLockBlocks)
        assertEquals(withdrawAtoms - plan.feeAtoms, plan.netOutputAtoms)
        assertNotNull(plan.withdrawInput)
        assertEquals(4L, plan.withdrawInput!!.nonce)
        val lockOut = plan.outputs.filterIsInstance<TransferOutputSpec.LockThenTransferCoins>().firstOrNull()
        assertNotNull("Withdrawal must emit LockThenTransferCoins output", lockOut)
        assertEquals(7_200L, lockOut!!.lockBlockCount)
        assertEquals(plan.netOutputAtoms, lockOut.amountAtoms)
        assertEquals(receiveAddr1, lockOut.destinationAddress)
    }

    @Test
    fun `WalletUnbondingLockPosition formats live maturity countdown badges accurately`() {
        val lock5Days = WalletUnbondingLockPosition(
            sourceTxId = "ab".repeat(32),
            outputIndex = 0,
            destinationAddress = receiveAddr0,
            amountAtoms = BigInteger("50000000000000"),
            lockType = MintlayerLockType.FOR_BLOCK_COUNT,
            lockValue = 7_200L,
            remainingBlocksEstimate = 3_600L
        )
        assertTrue(lock5Days.countdownLabel().contains("3,600 blocks"))
        assertTrue(lock5Days.countdownLabel().contains("5.0d"))

        val lockShort = lock5Days.copy(remainingBlocksEstimate = 150L)
        assertTrue(lockShort.countdownLabel().contains("150 blocks"))
        assertTrue(lockShort.countdownLabel().contains("5.0h"))
    }

    @Test
    fun `ActiveStakingPositionsCard renders staked total, delegation actions, and maturity countdown badge`() {
        val snap = buildSnapshot()
        val pool = buildSamplePool()
        val profile = NonCustodialVaultProfile(
            walletName = "Primary Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        var stakedClicked = false
        var withdrawClicked = false

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ActiveStakingPositionsCard(
                        profile = profile,
                        snapshot = snap,
                        pools = listOf(pool),
                        spotPriceUsd = 0.05,
                        onStakeTopUp = { _, _ -> stakedClicked = true },
                        onWithdrawDelegation = { _, _ -> withdrawClicked = true }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("active_staking_positions_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("staking_dashboard_total_staked").assertIsDisplayed()
        composeTestRule.onNodeWithTag("unbonding_lock_countdown_badge_${"cc".repeat(32)}_0")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("stake_topup_btn_$delegationIdExisting")
            .performScrollTo()
            .performClick()
        assertTrue("STAKE / TOP-UP button should trigger callback", stakedClicked)

        composeTestRule.onNodeWithTag("withdraw_dlg_btn_$delegationIdExisting")
            .performScrollTo()
            .performClick()
        assertTrue("UNBOND / WITHDRAW button should trigger callback", withdrawClicked)
    }

    @Test
    fun `StakingActionBottomSheet shows Pre-Sign Safety Confirmation and Maturity-Lock warning on withdraw`() {
        val snap = buildSnapshot()
        val pool = buildSamplePool()
        val delegation = snap.delegations.first()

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
                        val feeAtoms = BigInteger("50000000000") // 0.5 ML
                        cb(
                            Result.success(
                                PreparedStakingTransactionPlan(
                                    actionKind = StakingActionKind.WITHDRAW_FROM_DELEGATION,
                                    poolId = dlg.poolId,
                                    poolName = pName,
                                    delegationId = dlg.delegationId,
                                    ownerOrRecipientAddress = recip,
                                    changeAddress = snap.nextUnusedChangeAddress,
                                    amountAtoms = amt,
                                    feeAtoms = feeAtoms,
                                    netOutputAtoms = amt - feeAtoms,
                                    mlChangeAtoms = BigInteger.ZERO,
                                    estimatedSizeBytes = 312L,
                                    feeRateAtomsPerKb = BigInteger("100000000000"),
                                    inclusionBlockHeight = snap.chainTipHeight,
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

        // Enter withdrawal amount & tap REVIEW & SIGN
        composeTestRule.onNodeWithTag("staking_amount_input").performTextInput("1000")
        composeTestRule.onNodeWithTag("staking_prepare_btn").performScrollTo().performClick()

        // Verify Pre-Sign Safety Card & mandatory maturity lock warning appear
        composeTestRule.onNodeWithTag("staking_presign_safety_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("staking_withdraw_maturity_warning").performScrollTo().assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("7,200", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(
            composeTestRule.onAllNodesWithText("10.0 days", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun `StakingPoolStatusExplorerCard exposes CREATE DELEGATION only for active pools`() {
        val activePool = buildSamplePool(poolId = poolIdActive, poolName = "Active Validator", isDecommissioned = false)
        val decommPool = buildSamplePool(poolId = poolIdDecomm, poolName = "Retired Validator", isDecommissioned = true)
        var createdForPoolId: String? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    StakingPoolStatusExplorerCard(
                        pools = listOf(activePool, decommPool),
                        spotPriceUsd = 0.05,
                        onInspectPool = {},
                        onTrackOperatorWallet = {},
                        onCreateDelegation = { createdForPoolId = it.poolId }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("create_delegation_btn_$poolIdActive")
            .performScrollTo()
            .performClick()
        assertEquals(poolIdActive, createdForPoolId)

        // Decommissioned pools must NOT render a CREATE DELEGATION button
        assertTrue(
            composeTestRule.onAllNodesWithText("CREATE DELEGATION").fetchSemanticsNodes().size == 1
        )
    }

    @Test
    fun `isResidualOrHiddenDelegation and ActiveStakingPositionsCard filter residual pools while keeping fresh zero delegations`() {
        val activeDlg = WalletDelegationPosition(
            delegationId = delegationIdExisting,
            poolId = poolIdActive,
            spendDestination = receiveAddr0,
            balanceAtoms = BigInteger("250000000000000"), // 2,500 ML
            nextNonce = 2L
        )
        val residualDlgId = MintlayerBech32mCodec.encode("mdelg", ByteArray(32) { 0x61 })
        val residualDlg = WalletDelegationPosition(
            delegationId = residualDlgId,
            poolId = poolIdDecomm,
            spendDestination = receiveAddr0,
            balanceAtoms = BigInteger("35000000000"), // 0.35 ML residual dust
            nextNonce = 5L
        )
        val withdrawnZeroDlgId = MintlayerBech32mCodec.encode("mdelg", ByteArray(32) { 0x62 })
        val withdrawnZeroDlg = WalletDelegationPosition(
            delegationId = withdrawnZeroDlgId,
            poolId = poolIdActive,
            spendDestination = receiveAddr0,
            balanceAtoms = BigInteger.ZERO,
            nextNonce = 3L // Previously withdrawn -> inactive
        )
        val freshZeroDlgId = MintlayerBech32mCodec.encode("mdelg", ByteArray(32) { 0x63 })
        val freshZeroDlg = WalletDelegationPosition(
            delegationId = freshZeroDlgId,
            poolId = poolIdActive,
            spendDestination = receiveAddr0,
            balanceAtoms = BigInteger.ZERO,
            nextNonce = 0L // Brand-new delegation awaiting first stake -> keep visible
        )

        assertFalse(isResidualOrHiddenDelegation(activeDlg, isDecommissioned = false, residualThresholdMl = 1.0, hiddenDelegationIdsLower = emptySet()))
        assertTrue(isResidualOrHiddenDelegation(residualDlg, isDecommissioned = true, residualThresholdMl = 1.0, hiddenDelegationIdsLower = emptySet()))
        assertTrue(isResidualOrHiddenDelegation(withdrawnZeroDlg, isDecommissioned = false, residualThresholdMl = 1.0, hiddenDelegationIdsLower = emptySet()))
        assertFalse(isResidualOrHiddenDelegation(freshZeroDlg, isDecommissioned = false, residualThresholdMl = 1.0, hiddenDelegationIdsLower = emptySet()))
        assertTrue(
            isResidualOrHiddenDelegation(
                activeDlg,
                isDecommissioned = false,
                residualThresholdMl = 1.0,
                hiddenDelegationIdsLower = setOf(delegationIdExisting.lowercase())
            )
        )

        val snap = buildSnapshot().copy(
            delegations = listOf(activeDlg, residualDlg, withdrawnZeroDlg, freshZeroDlg)
        )
        val profile = NonCustodialVaultProfile(
            walletName = "Primary Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        var hideResidual by mutableStateOf(true)
        var thresholdMl by mutableStateOf(1.0)
        var hiddenIds by mutableStateOf(emptySet<String>())

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ActiveStakingPositionsCard(
                        profile = profile,
                        snapshot = snap,
                        pools = listOf(buildSamplePool(poolIdActive, "Active Pool", false), buildSamplePool(poolIdDecomm, "Old Pool", true)),
                        spotPriceUsd = 0.05,
                        hideResidualPositions = hideResidual,
                        residualThresholdMl = thresholdMl,
                        hiddenDelegationIds = hiddenIds,
                        onToggleHideResidual = { hideResidual = it },
                        onSelectResidualThreshold = { thresholdMl = it },
                        onToggleHideDelegation = { id ->
                            val low = id.lowercase()
                            hiddenIds = if (low in hiddenIds) hiddenIds - low else hiddenIds + low
                        },
                        onStakeTopUp = { _, _ -> },
                        onWithdrawDelegation = { _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // In ACTIVE mode: activeDlg + freshZeroDlg shown; residualDlg + withdrawnZeroDlg hidden
        composeTestRule.onNodeWithTag("active_delegation_row_$delegationIdExisting").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("active_delegation_row_$freshZeroDlgId").performScrollTo().assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithTag("active_delegation_row_$residualDlgId").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("active_delegation_row_$withdrawnZeroDlgId").fetchSemanticsNodes().isEmpty())
        composeTestRule.onNodeWithTag("staking_positions_hidden_summary").performScrollTo().assertIsDisplayed()

        // Switching to ALL reveals residual & withdrawn positions
        composeTestRule.onNodeWithTag("staking_positions_filter_all").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("active_delegation_row_$residualDlgId").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("active_delegation_row_$withdrawnZeroDlgId").performScrollTo().assertIsDisplayed()

        // Manual hide toggle works and hides the position once back in ACTIVE mode
        composeTestRule.onNodeWithTag("toggle_hide_dlg_btn_$delegationIdExisting").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("staking_positions_filter_active").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithTag("active_delegation_row_$delegationIdExisting").fetchSemanticsNodes().isEmpty())
    }
}
