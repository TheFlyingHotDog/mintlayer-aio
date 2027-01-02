package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.MintlayerBech32mCodec
import com.example.ui.components.NativeDexOrderBookSection
import com.example.ui.components.TradeDexHtlcBridgeCard
import com.example.ui.dialogs.ActiveTradeSheetRequest
import com.example.ui.dialogs.TradeActionBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.wallet.BridgeAssetFeeSchedule
import com.example.wallet.BridgeDirection
import com.example.wallet.BridgeSettlementStage
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.DexAssetDescriptor
import com.example.wallet.DexOrderActionKind
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.HtlcSwapActionKind
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerBridgeOrchestrator
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerDexTransactionBuilder
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.OrderActionInputSpec
import com.example.wallet.PreparedBridgeTransferPlan
import com.example.wallet.SignedBridgeDepositResult
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TrackedBridgeTransfer
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletDexLockedOrder
import com.example.wallet.WalletHtlcPosition
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class DexHtlcBridgePhase4Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 31 + i * 17) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 29 + index * 19 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private val receiveAddr0 = deterministicMtc(0, 0)
    private val receiveAddr1 = deterministicMtc(0, 1)
    private val counterpartyAddr = deterministicMtc(0, 99)
    private val bridgeVaultAddr = deterministicMtc(0, 88)
    private val changeAddr0 = deterministicMtc(1, 0)
    private val goldTokenId = deterministicBech32m("mmltk", 12)
    private val orderIdLive = deterministicBech32m("mordr", 33)
    private val orderIdPredicted = deterministicBech32m("mordr", 55)
    private val evmReceiver = "0x6CFF507AeA2FE77a508E13DD4C2dF495780871D5"

    private val fakeCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial =
            DerivedAccountKeyMaterial(ByteArray(32) { 1 }, ByteArray(33) { 2 }, receiveAddr0)

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun predictOrderId(inputs: List<SpendableUtxoInputSpec>): String = orderIdPredicted

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 240L + inputs.size * 110L + outputs.size * 52L

        override fun estimateOrderActionSizeBytes(
            orderInput: OrderActionInputSpec,
            utxoInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): Long = 280L + utxoInputs.size * 110L + outputs.size * 52L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "ab".repeat(32),
            signedTxHex = "cafe".repeat(32),
            estimatedSizeBytes = 320L,
            predictedOrderId = orderIdPredicted
        )

        override fun buildAndSignOrderAction(
            mnemonic: String,
            passphrase: String?,
            orderInput: OrderActionInputSpec,
            utxoInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "cd".repeat(32),
            signedTxHex = "beef".repeat(32),
            estimatedSizeBytes = 340L
        )

        override fun buildAndSignHtlcSpend(
            mnemonic: String,
            passphrase: String?,
            htlcInput: HtlcSpendInputSpec,
            extraCoinInputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "ef".repeat(32),
            signedTxHex = "f00d".repeat(32),
            estimatedSizeBytes = 350L
        )

        override fun buildAndSignBridgeDepositWithIntent(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            intentMessage: String,
            inclusionBlockHeight: Long
        ): SignedBridgeDepositResult = SignedBridgeDepositResult(
            txId = "99".repeat(32),
            signedTxHex = "1234".repeat(32),
            signedIntentHex = "5678".repeat(32),
            estimatedSizeBytes = 360L
        )
    }

    private fun buildSnapshot(
        spendableMlAtoms: BigInteger = BigInteger("500000000000000"), // 5,000 ML
        spendableGoldAtoms: BigInteger = BigInteger("1000000000") // 10 GOLD (8 decimals)
    ): NonCustodialWalletSnapshot {
        val mlUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "aa".repeat(32),
            outputIndex = 0,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = spendableMlAtoms
        )
        val goldUtxo = SpendableUtxoInputSpec(
            sourceIdHex = "bb".repeat(32),
            outputIndex = 1,
            ownerAddress = receiveAddr0,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            tokenId = goldTokenId,
            tokenAtoms = spendableGoldAtoms
        )
        val secretPair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        return NonCustodialWalletSnapshot(
            primaryReceiveAddress = receiveAddr0,
            nextUnusedReceiveAddress = receiveAddr1,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = changeAddr0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 460_000L,
            spendableMlAtoms = spendableMlAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger("200000000000000"), // 2,000 ML in own order
            derivedAddresses = listOf(
                DerivedHdAddressState(receiveAddr0, HdChainType.EXTERNAL, 0, liquidAtoms = spendableMlAtoms, txHistoryIds = listOf("aa".repeat(32))),
                DerivedHdAddressState(receiveAddr1, HdChainType.EXTERNAL, 1),
                DerivedHdAddressState(changeAddr0, HdChainType.CHANGE, 0)
            ),
            spendableUtxos = listOf(mlUtxo, goldUtxo),
            delegations = emptyList(),
            unbondingLocks = emptyList(),
            dexLockedOrders = listOf(
                WalletDexLockedOrder(
                    orderId = orderIdLive,
                    concludeDestination = receiveAddr0,
                    lockedMlAtoms = BigInteger("200000000000000"),
                    giveSymbol = "ML",
                    askSymbol = "GOLD",
                    giveTokenId = null,
                    askTokenId = goldTokenId,
                    giveDecimals = 11,
                    askDecimals = 8,
                    initiallyGivenAtoms = BigInteger("200000000000000"),
                    initiallyAskedAtoms = BigInteger("400000000"),
                    remainingGiveAtoms = BigInteger("200000000000000"),
                    remainingAskAtoms = BigInteger("400000000"),
                    nextNonce = 2L
                )
            ),
            htlcPositions = listOf(
                WalletHtlcPosition(
                    sourceTxId = "cc".repeat(32),
                    outputIndex = 0,
                    amountAtoms = BigInteger("100000000000000"), // 1,000 ML
                    assetSymbol = "ML",
                    secretHashHex = secretPair.sha256HashHex,
                    spendAddress = receiveAddr0,
                    refundAddress = receiveAddr0,
                    refundTimelockBlocks = 720L,
                    canUserClaim = true,
                    canUserRefund = true
                )
            ),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf("aa".repeat(32))
        )
    }

    @Test
    fun `DEX CreateOrder, FillOrder, and ConcludeOrder plans compute exact UTXO outputs and fees`() = runTest {
        val builder = MintlayerDexTransactionBuilder(cryptoEngine = fakeCryptoEngine, apiClient = null)
        val snap = buildSnapshot()
        val mlAsset = DexAssetDescriptor(null, "ML", 11)
        val goldAsset = DexAssetDescriptor(goldTokenId, "GOLD", 8)

        // 1. CreateOrder: Give 1,000 ML for 2 GOLD
        val createRes = builder.prepareCreateOrder(
            snapshot = snap,
            giveAsset = mlAsset,
            giveAmountAtoms = BigInteger("100000000000000"),
            askAsset = goldAsset,
            askAmountAtoms = BigInteger("200000000"),
            concludeAddress = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("CreateOrder should succeed: ${createRes.exceptionOrNull()}", createRes.isSuccess)
        val createPlan = createRes.getOrThrow()
        assertEquals(DexOrderActionKind.CREATE_ORDER, createPlan.actionKind)
        assertEquals(orderIdPredicted, createPlan.orderId)
        assertTrue(createPlan.outputs.any { it is TransferOutputSpec.CreateOrder })

        // 2. FillOrder: Partial 50% fill of resting order (give 2000 ML, ask 4 GOLD -> pay 2 GOLD, receive 1000 ML)
        val restingOrder = AtomicSwapOrder(
            id = orderIdLive,
            orderIdBech32 = orderIdLive,
            direction = "ML → GOLD",
            mlAmount = 2_000.0,
            htlcState = "OPEN",
            makerWallet = counterpartyAddr,
            giveAssetSymbol = "ML",
            giveTokenId = "",
            giveAmount = 2_000.0,
            initiallyGivenAmount = 2_000.0,
            askAssetSymbol = "GOLD",
            askTokenId = goldTokenId,
            askAmount = 4.0,
            initiallyAskedAmount = 4.0,
            lockedMlAmount = 2_000.0,
            counterTokenSymbol = "GOLD",
            counterTokenId = goldTokenId,
            counterTokenDecimals = 8
        )
        val fillRes = builder.prepareFillOrder(
            snapshot = snap,
            order = restingOrder,
            fillAmountInAskAtoms = BigInteger("200000000"), // 2 GOLD
            receiveDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("FillOrder should succeed: ${fillRes.exceptionOrNull()}", fillRes.isSuccess)
        val fillPlan = fillRes.getOrThrow()
        assertEquals(DexOrderActionKind.FILL_ORDER, fillPlan.actionKind)
        assertEquals(BigInteger("100000000000000"), fillPlan.receiveAmountAtoms) // 1,000 ML received
        assertTrue(fillPlan.orderInput is OrderActionInputSpec.FillOrder)

        // 3. ConcludeOrder: Reclaim remaining 2,000 ML minus fee
        val concludeRes = builder.prepareConcludeOrder(
            snapshot = snap,
            ownOrder = snap.dexLockedOrders.first(),
            reclaimDestination = receiveAddr1,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("ConcludeOrder should succeed: ${concludeRes.exceptionOrNull()}", concludeRes.isSuccess)
        val concludePlan = concludeRes.getOrThrow()
        assertEquals(DexOrderActionKind.CONCLUDE_ORDER, concludePlan.actionKind)
        assertEquals(BigInteger("200000000000000") - concludePlan.feeAtoms, concludePlan.receiveAmountAtoms)
        assertTrue(concludePlan.orderInput is OrderActionInputSpec.ConcludeOrder)
    }

    @Test
    fun `HTLC Swap Engine generates valid SHA-256 secret pair and enforces preimage verification on Claim`() = runTest {
        val engine = MintlayerHtlcSwapEngine(cryptoEngine = fakeCryptoEngine, apiClient = null)
        val snap = buildSnapshot()
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        assertEquals(64, pair.secretPreimageHex.length)
        assertEquals(40, pair.sha256HashHex.length)
        assertTrue(pair.bitcoinHtlcScriptTemplate().contains("OP_HASH160"))
        assertTrue(pair.bitcoinHtlcScriptTemplate().contains(pair.sha256HashHex))

        // Initiate HTLC locking 500 ML
        val initRes = engine.prepareInitiateHtlc(
            snapshot = snap,
            amountAtoms = BigInteger("50000000000000"),
            secretHashHex = pair.sha256HashHex,
            spendAddress = counterpartyAddr,
            refundAddress = receiveAddr0,
            refundTimelockBlocks = 720L,
            generatedSecretPreimageHex = pair.secretPreimageHex,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Initiate HTLC should succeed: ${initRes.exceptionOrNull()}", initRes.isSuccess)
        val initPlan = initRes.getOrThrow()
        assertEquals(HtlcSwapActionKind.INITIATE_HTLC, initPlan.actionKind)
        assertTrue(initPlan.outputs.any { it is TransferOutputSpec.HtlcLock && it.secretHashHex == pair.sha256HashHex })

        val htlcPos = WalletHtlcPosition(
            sourceTxId = "dd".repeat(32),
            outputIndex = 0,
            amountAtoms = BigInteger("50000000000000"),
            assetSymbol = "ML",
            secretHashHex = pair.sha256HashHex,
            spendAddress = receiveAddr0,
            refundAddress = receiveAddr0,
            refundTimelockBlocks = 720L
        )

        // Wrong secret preimage MUST fail Claim
        val wrongClaim = engine.prepareClaimHtlc(snap, htlcPos, "00".repeat(32), receiveAddr1)
        assertTrue("Claim with wrong secret preimage must fail", wrongClaim.isFailure)

        // Matching secret preimage succeeds Claim
        val okClaim = engine.prepareClaimHtlc(snap, htlcPos, pair.secretPreimageHex, receiveAddr1, BigInteger("100000000000"))
        assertTrue("Claim with matching preimage should succeed: ${okClaim.exceptionOrNull()}", okClaim.isSuccess)
        assertEquals(pair.secretPreimageHex, okClaim.getOrThrow().htlcSpendInput?.secretPreimageHex)

        // Refund succeeds with null preimage
        val okRefund = engine.prepareRefundHtlc(snap, htlcPos, receiveAddr1, BigInteger("100000000000"))
        assertTrue("Refund should succeed: ${okRefund.exceptionOrNull()}", okRefund.isSuccess)
        assertEquals(null, okRefund.getOrThrow().htlcSpendInput?.secretPreimageHex)
    }

    @Test
    fun `Permanent EVM Bridge validates fees, minimums, addresses, and parses bridge api v1 responses`() = runTest {
        val bridgeApi = MintlayerBridgeApiClient()
        val feesJson = """
            {
              "fees": {
                "ML": {
                  "decimals": 11,
                  "min_amount": "100.0",
                  "to_eth": { "fixed": "25.0", "percentage": "0.1" },
                  "to_ml": { "fixed": "5.0", "percentage": "0.1" },
                  "mintlayer_deposit_address": "$bridgeVaultAddr"
                }
              }
            }
        """.trimIndent()
        val parsedFees = bridgeApi.parseFeesJson(feesJson)
        assertEquals(1, parsedFees.size)
        val mlFee = parsedFees.first()
        assertEquals("ML", mlFee.assetSymbol)
        // Exact Mintlayer Bridge v1 sequential formula: (1000 - 25) * (1 - 0.001) = 974.025, fee = 25.975
        assertEquals(25.975, mlFee.computeBridgeFee(BridgeDirection.MINTLAYER_TO_EVM, 1_000.0), 0.0001)
        assertEquals(974.025, mlFee.computeNetReceived(BridgeDirection.MINTLAYER_TO_EVM, 1_000.0), 0.0001)

        // Verify settlement stage mapping
        assertEquals(BridgeSettlementStage.PENDING_DEPOSIT, BridgeSettlementStage.fromRawApiState("PendingDeposit"))
        assertEquals(BridgeSettlementStage.CONFIRMING, BridgeSettlementStage.fromRawApiState("Confirming"))
        assertEquals(BridgeSettlementStage.COMPLETED, BridgeSettlementStage.fromRawApiState("Completed"))

        val orchestrator = MintlayerBridgeOrchestrator(bridgeApi, fakeCryptoEngine, null)
        val snap = buildSnapshot()

        // Below minimum must fail
        val tooSmall = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = mlFee,
            amountDecimal = 50.0,
            receiverAddress = evmReceiver,
            snapshot = snap
        )
        assertTrue("Below-minimum bridge transfer must fail", tooSmall.isFailure)

        // Valid ML -> EVM prepares deposit tx targeting bridgeVaultAddr
        val okPlan = orchestrator.prepareBridgeTransfer(
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            asset = mlFee,
            amountDecimal = 1_000.0,
            receiverAddress = evmReceiver,
            snapshot = snap,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Valid ML -> EVM plan should succeed: ${okPlan.exceptionOrNull()}", okPlan.isSuccess)
        assertEquals(bridgeVaultAddr, okPlan.getOrThrow().depositAddress)
        assertEquals(974.025, okPlan.getOrThrow().netReceivedDecimal, 0.0001)
    }

    @Test
    fun `TradeDexHtlcBridgeCard and NativeDexOrderBookSection expose interactive DEX, HTLC, and Bridge controls`() {
        val snap = buildSnapshot()
        val profile = NonCustodialVaultProfile(
            walletName = "Primary Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        val trackedBridge = TrackedBridgeTransfer(
            requestUuid = "req-bridge-001",
            direction = BridgeDirection.MINTLAYER_TO_EVM,
            assetSymbol = "ML",
            amountDecimal = 1_000.0,
            amountAfterFeesDecimal = 974.0,
            receiverAddress = evmReceiver,
            depositAddress = bridgeVaultAddr,
            stage = BridgeSettlementStage.CONFIRMING,
            rawApiState = "Confirming"
        )
        val restingOrder = AtomicSwapOrder(
            id = orderIdLive,
            orderIdBech32 = orderIdLive,
            direction = "ML → GOLD",
            mlAmount = 2_000.0,
            htlcState = "OPEN",
            makerWallet = counterpartyAddr,
            giveAssetSymbol = "ML",
            askAssetSymbol = "GOLD",
            lockedMlAmount = 2_000.0
        )
        var createClicked = false
        var concludeClicked = false
        var fillClicked = false

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TradeDexHtlcBridgeCard(
                        profile = profile,
                        snapshot = snap,
                        bridgeFees = MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES,
                        trackedBridgeTransfers = listOf(trackedBridge),
                        isSyncingBridgeFees = false,
                        onCreateDexOrder = { createClicked = true },
                        onConcludeDexOrder = { concludeClicked = true },
                        onInitiateHtlc = {},
                        onClaimHtlc = {},
                        onRefundHtlc = {},
                        onStartBridge = {},
                        onRefreshBridgeFees = {},
                        onRefreshBridgeTransfer = {}
                    )
                    NativeDexOrderBookSection(
                        dexOrders = listOf(restingOrder),
                        dexOrderBook = null,
                        spotPriceUsd = 0.05,
                        onFillOrder = { fillClicked = true }
                    )
                }
            }
        }

        // Tab 0 (DEX): Create & Conclude & Resting Order FILL
        composeTestRule.onNodeWithTag("dex_create_order_btn").performScrollTo().performClick()
        assertTrue(createClicked)
        composeTestRule.onNodeWithTag("dex_conclude_order_btn_$orderIdLive").performScrollTo().performClick()
        assertTrue(concludeClicked)
        composeTestRule.onNodeWithTag("dex_fill_order_btn_$orderIdLive").performScrollTo().performClick()
        assertTrue(fillClicked)

        // Tab 1 (BTC-ML HTLC)
        composeTestRule.onNodeWithTag("trade_desk_tab_1").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("htlc_initiate_btn").performScrollTo().assertIsDisplayed()

        // Tab 2 (EVM Bridge + Settlement Tracker)
        composeTestRule.onNodeWithTag("trade_desk_tab_2").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("evm_bridge_ml_to_evm_btn").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("bridge_tracker_item_req-bridge-001").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `TradeActionBottomSheet renders human-readable Pre-Sign Safety Confirmation for EVM Bridge`() {
        val snap = buildSnapshot()
        val mlFee = MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES.first().copy(
            mintlayerDepositAddress = bridgeVaultAddr,
            isLiveFromBridgeApi = true
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                TradeActionBottomSheet(
                    request = ActiveTradeSheetRequest.BridgeTransfer(BridgeDirection.MINTLAYER_TO_EVM, "ML"),
                    snapshot = snap,
                    bridgeFees = listOf(mlFee),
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
                    onPrepareBridge = { dir, asset, amt, recv, dep, _, cb ->
                        cb(
                            Result.success(
                                PreparedBridgeTransferPlan(
                                    direction = dir,
                                    asset = asset,
                                    amountDecimal = amt,
                                    amountAtoms = BigInteger("100000000000000"),
                                    bridgeFeeDecimal = 25.975,
                                    netReceivedDecimal = 974.025,
                                    receiverAddress = recv,
                                    depositAddress = dep.ifBlank { bridgeVaultAddr },
                                    networkFeeAtoms = BigInteger("50000000000"),
                                    changeAddress = changeAddr0,
                                    mlChangeAtoms = BigInteger.ZERO,
                                    tokenChangeAtoms = BigInteger.ZERO,
                                    estimatedSizeBytes = 340L,
                                    inclusionBlockHeight = 460_001L
                                )
                            )
                        )
                    },
                    onExecuteBridge = { _, _ -> },
                    onInspectBroadcastTx = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("bridge_amount_input").performTextInput("1000")
        composeTestRule.onNodeWithTag("bridge_receiver_input").performTextInput(evmReceiver)
        composeTestRule.onNodeWithTag("trade_prepare_btn").performScrollTo().performClick()

        composeTestRule.onNodeWithTag("trade_presign_safety_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("trade_presign_warning_box").performScrollTo().assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("974.025 ML", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun `Core v1_5_3 frozen, filled-unconcluded, and zero-ask orders hide FILL button and show FROZEN owner badge`() {
        val frozenOwnId = deterministicBech32m("mordr", 61)
        val filledResidualId = deterministicBech32m("mordr", 62)
        val cancelledId = deterministicBech32m("mordr", 63)
        val activeOpenId = deterministicBech32m("mordr", 64)

        val profile = NonCustodialVaultProfile(
            walletName = "Primary Vault",
            primaryReceiveAddress = receiveAddr0,
            accountPubKeyHex = "02".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true
        )
        val snap = buildSnapshot().copy(
            dexLockedOrders = listOf(
                WalletDexLockedOrder(
                    orderId = frozenOwnId,
                    concludeDestination = receiveAddr0,
                    lockedMlAtoms = BigInteger("50000000000000"),
                    giveSymbol = "ML",
                    askSymbol = "GOLD",
                    askTokenId = goldTokenId,
                    askDecimals = 6,
                    initiallyGivenAtoms = BigInteger("50000000000000"),
                    initiallyAskedAtoms = BigInteger("100000000"),
                    remainingGiveAtoms = BigInteger("50000000000000"),
                    remainingAskAtoms = BigInteger("100000000"),
                    isFrozen = true
                )
            )
        )
        val orders = listOf(
            AtomicSwapOrder(
                id = "api_order_$frozenOwnId",
                orderIdBech32 = frozenOwnId,
                direction = "ML → GOLD",
                mlAmount = 500.0,
                htlcState = "FROZEN",
                makerWallet = counterpartyAddr,
                giveAssetSymbol = "ML",
                askAssetSymbol = "GOLD",
                giveAmount = 500.0,
                askAmount = 100.0,
                lockedMlAmount = 500.0
            ),
            AtomicSwapOrder(
                id = "api_order_$filledResidualId",
                orderIdBech32 = filledResidualId,
                direction = "ML → GOLD",
                mlAmount = 0.0002,
                htlcState = "OPEN ON-CHAIN ORDER",
                makerWallet = counterpartyAddr,
                giveAssetSymbol = "ML",
                askAssetSymbol = "GOLD",
                giveAmount = 0.0002,
                askAmount = 0.0,
                initiallyAskedAmount = 100.0,
                askBalanceAtoms = BigInteger.ZERO,
                lockedMlAmount = 0.0002
            ),
            AtomicSwapOrder(
                id = "api_order_$cancelledId",
                orderIdBech32 = cancelledId,
                direction = "ML → GOLD",
                mlAmount = 0.0,
                htlcState = "CONCLUDED / CANCELLED",
                makerWallet = counterpartyAddr,
                giveAssetSymbol = "ML",
                askAssetSymbol = "GOLD",
                lockedMlAmount = 0.0
            ),
            AtomicSwapOrder(
                id = "api_order_$activeOpenId",
                orderIdBech32 = activeOpenId,
                direction = "ML → GOLD",
                mlAmount = 250.0,
                htlcState = "OPEN ON-CHAIN ORDER",
                makerWallet = counterpartyAddr,
                giveAssetSymbol = "ML",
                askAssetSymbol = "GOLD",
                giveAmount = 250.0,
                askAmount = 50.0,
                initiallyAskedAmount = 50.0,
                askBalanceAtoms = BigInteger("50000000"),
                lockedMlAmount = 250.0
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    TradeDexHtlcBridgeCard(
                        profile = profile,
                        snapshot = snap,
                        bridgeFees = MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES,
                        trackedBridgeTransfers = emptyList(),
                        isSyncingBridgeFees = false,
                        onCreateDexOrder = {},
                        onConcludeDexOrder = {},
                        onInitiateHtlc = {},
                        onClaimHtlc = {},
                        onRefundHtlc = {},
                        onStartBridge = {},
                        onRefreshBridgeFees = {},
                        onRefreshBridgeTransfer = {}
                    )
                    NativeDexOrderBookSection(
                        dexOrders = orders,
                        dexOrderBook = null,
                        spotPriceUsd = 0.05,
                        onFillOrder = {}
                    )
                }
            }
        }

        assertTrue(
            "Frozen owner order card must surface FROZEN status text",
            composeTestRule.onAllNodesWithText("Order is frozen on-chain", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
        composeTestRule.onNodeWithTag("dex_conclude_order_btn_$frozenOwnId").performScrollTo().assertIsDisplayed()
        assertTrue(
            "FROZEN order must hide FILL button",
            composeTestRule.onAllNodesWithTag("dex_fill_order_btn_$frozenOwnId").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "Zero-ask residual order must hide FILL button",
            composeTestRule.onAllNodesWithTag("dex_fill_order_btn_$filledResidualId").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "CONCLUDED / CANCELLED order must be excluded from order book",
            composeTestRule.onAllNodesWithTag("dex_fill_order_btn_$cancelledId").fetchSemanticsNodes().isEmpty()
        )
        composeTestRule.onNodeWithTag("dex_fill_order_btn_$activeOpenId").performScrollTo().assertIsDisplayed()
    }
}
