package com.example.ui.dialogs

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AtomicSwapOrder
import com.example.ui.components.AccidentalTapGuardDefaults
import com.example.ui.components.HoldToConfirmButton
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.SecretInputSecurityScope
import com.example.ui.components.SecretScreenLifecycleEffect
import com.example.ui.components.SimpleConfirmDialog
import com.example.ui.components.rememberTapDebounceGate
import com.example.ui.components.rememberTransitionArmGuard
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.BridgeAssetFeeSchedule
import com.example.wallet.BridgeDirection
import com.example.wallet.BridgeSubmissionOutcome
import com.example.wallet.DexAssetDescriptor
import com.example.wallet.DexOrderActionKind
import com.example.wallet.EvmAddressChecksumStatus
import com.example.wallet.HtlcSecretPair
import com.example.wallet.HtlcSwapActionKind
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerBridgeOrchestrator
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PreparedBridgeTransferPlan
import com.example.wallet.PreparedDexTransactionPlan
import com.example.wallet.PreparedHtlcTransactionPlan
import com.example.wallet.PreparedVaultDecryptCipher
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.WalletAssetHolding
import com.example.wallet.WalletDexLockedOrder
import com.example.wallet.WalletHtlcPosition
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Locale
import javax.crypto.Cipher

/**
 * Formats EVM Bridge BigDecimal values cleanly with full precision up to [maxDecimals] (never
 * truncating to `%.4f` or emitting scientific notation) (P2-12).
 */
internal fun formatExactBridgeDecimal(value: BigDecimal, maxDecimals: Int = 11): String {
    if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
    val clampedScale = maxDecimals.coerceIn(0, 11)
    return value.setScale(clampedScale, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
}

sealed class ActiveTradeSheetRequest {
    data object CreateDexOrder : ActiveTradeSheetRequest()
    data class FillDexOrder(val order: AtomicSwapOrder) : ActiveTradeSheetRequest()
    data class ConcludeDexOrder(val ownOrder: WalletDexLockedOrder) : ActiveTradeSheetRequest()
    data object InitiateHtlcSwap : ActiveTradeSheetRequest()
    data class ClaimHtlcSwap(val htlc: WalletHtlcPosition) : ActiveTradeSheetRequest()
    data class RefundHtlcSwap(val htlc: WalletHtlcPosition) : ActiveTradeSheetRequest()
    data class BridgeTransfer(
        val initialDirection: BridgeDirection = BridgeDirection.MINTLAYER_TO_EVM,
        val initialAssetSymbol: String = "ML"
    ) : ActiveTradeSheetRequest()
}

private sealed class PreparedTradeUnion {
    data class Dex(val plan: PreparedDexTransactionPlan) : PreparedTradeUnion()
    data class Htlc(val plan: PreparedHtlcTransactionPlan) : PreparedTradeUnion()
    data class Bridge(val plan: PreparedBridgeTransferPlan) : PreparedTradeUnion()
}

/**
 * Unified Phase 4 Pre-Sign Safety & Biometric Execution Bottom Sheet covering:
 *  - Native DEX `mordr1`: `CreateOrder`, `FillOrder`, `ConcludeOrder`
 *  - Native BTC-ML HTLC: `Initiate`, `Claim (Reveal Secret)`, `Refund (After Timelock)`
 *  - Permanent EVM Bridge (`docs.mintlayer.org/docs/build/bridge/`): `ML → EVM` & `EVM → ML`
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TradeActionBottomSheet(
    request: ActiveTradeSheetRequest,
    snapshot: NonCustodialWalletSnapshot?,
    bridgeFees: List<BridgeAssetFeeSchedule>,
    spotPriceUsd: Double,
    onDismiss: () -> Unit,
    onPrepareCreateOrder: (
        giveAsset: DexAssetDescriptor,
        giveAtoms: BigInteger,
        askAsset: DexAssetDescriptor,
        askAtoms: BigInteger,
        concludeAddress: String,
        onResult: (Result<PreparedDexTransactionPlan>) -> Unit
    ) -> Unit,
    onPrepareFillOrder: (
        order: AtomicSwapOrder,
        fillAskAtoms: BigInteger,
        receiveAddress: String,
        onResult: (Result<PreparedDexTransactionPlan>) -> Unit
    ) -> Unit,
    onPrepareConcludeOrder: (
        ownOrder: WalletDexLockedOrder,
        reclaimAddress: String,
        onResult: (Result<PreparedDexTransactionPlan>) -> Unit
    ) -> Unit,
    onSignAndBroadcastDex: (
        plan: PreparedDexTransactionPlan,
        onResult: (Result<TransactionDetailRecord>) -> Unit
    ) -> Unit,
    onPrepareInitiateHtlc: (
        amountAtoms: BigInteger,
        secretHashHex: String,
        spendAddress: String,
        refundAddress: String,
        timelockBlocks: Long,
        generatedSecretHex: String?,
        onResult: (Result<PreparedHtlcTransactionPlan>) -> Unit
    ) -> Unit,
    onPrepareClaimHtlc: (
        htlc: WalletHtlcPosition,
        secretPreimageHex: String,
        claimDest: String,
        onResult: (Result<PreparedHtlcTransactionPlan>) -> Unit
    ) -> Unit,
    onPrepareRefundHtlc: (
        htlc: WalletHtlcPosition,
        refundDest: String,
        onResult: (Result<PreparedHtlcTransactionPlan>) -> Unit
    ) -> Unit,
    onSignAndBroadcastHtlc: (
        plan: PreparedHtlcTransactionPlan,
        onResult: (Result<TransactionDetailRecord>) -> Unit
    ) -> Unit,
    onPrepareBridge: (
        direction: BridgeDirection,
        asset: BridgeAssetFeeSchedule,
        amountDecimal: Double,
        receiverAddress: String,
        depositAddressOverride: String,
        evmTxHash: String,
        onResult: (Result<PreparedBridgeTransferPlan>) -> Unit
    ) -> Unit,
    onExecuteBridge: (
        plan: PreparedBridgeTransferPlan,
        onResult: (Result<BridgeSubmissionOutcome>) -> Unit
    ) -> Unit,
    onInspectBroadcastTx: (TransactionDetailRecord) -> Unit,
    onPrepareCreateOrderDecimal: (
        (
            giveAsset: DexAssetDescriptor,
            giveAtoms: BigInteger,
            askTokenId: String?,
            askSymbol: String,
            askAmountDecimalText: String,
            concludeAddress: String,
            onResult: (Result<PreparedDexTransactionPlan>) -> Unit
        ) -> Unit
    )? = null,
    onPrepareInitiateHtlcWithTimelock: (
        (
            amountAtoms: BigInteger,
            secretHashHex: String,
            spendAddress: String,
            refundAddress: String,
            timelockBlocks: Long,
            generatedSecretHex: String?,
            btcCounterpartyTimelockBlocks: Int,
            swapRole: HtlcSwapRole,
            onResult: (Result<PreparedHtlcTransactionPlan>) -> Unit
        ) -> Unit
    )? = null,
    onPrepareBridgeDecimal: (
        (
            direction: BridgeDirection,
            asset: BridgeAssetFeeSchedule,
            amountDecimal: BigDecimal,
            receiverAddress: String,
            depositAddressOverride: String,
            evmTxHash: String,
            onResult: (Result<PreparedBridgeTransferPlan>) -> Unit
        ) -> Unit
    )? = null,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onSignAndBroadcastDexWithCipher: (
        (
            plan: PreparedDexTransactionPlan,
            unlockedCipher: Cipher?,
            onResult: (Result<TransactionDetailRecord>) -> Unit
        ) -> Unit
    )? = null,
    onSignAndBroadcastHtlcWithCipher: (
        (
            plan: PreparedHtlcTransactionPlan,
            unlockedCipher: Cipher?,
            onResult: (Result<TransactionDetailRecord>) -> Unit
        ) -> Unit
    )? = null,
    onExecuteBridgeWithCipher: (
        (
            plan: PreparedBridgeTransferPlan,
            unlockedCipher: Cipher?,
            onResult: (Result<BridgeSubmissionOutcome>) -> Unit
        ) -> Unit
    )? = null
) {
    val context = LocalContext.current
    val defaultReceiveAddr = snapshot?.nextUnusedReceiveAddress?.ifBlank { snapshot.primaryReceiveAddress }
        ?: snapshot?.primaryReceiveAddress.orEmpty()

    // Shared form state keyed on request so switching actions resets progress/errors cleanly
    var isWorking by remember(request) { mutableStateOf(false) }
    var errorMsg by remember(request) { mutableStateOf<String?>(null) }
    var prepared by remember(request) { mutableStateOf<PreparedTradeUnion?>(null) }
    var broadcastRecord by remember(request) { mutableStateOf<TransactionDetailRecord?>(null) }
    var submittedBridgeOutcome by remember(request) { mutableStateOf<BridgeSubmissionOutcome?>(null) }

    BackHandler { if (!isWorking) onDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !isWorking || target != SheetValue.Hidden }
    )

    // DEX Create Order state
    val tokenHoldings = snapshot?.tokenHoldings?.filter { !it.isNft }.orEmpty()
    val selectableDexAssets = remember(tokenHoldings) {
        buildList {
            add(DexAssetDescriptor(tokenId = null, symbol = "ML", decimals = 11))
            tokenHoldings.forEach { h ->
                add(DexAssetDescriptor(tokenId = h.tokenId, symbol = h.symbol.ifBlank { h.tokenId.take(8) }, decimals = h.decimals))
            }
        }
    }
    var giveAssetKey by remember(request) { mutableStateOf("ML") }
    var giveAmountInput by remember(request) { mutableStateOf("") }
    var askSymbolInput by remember(request) { mutableStateOf("GOLD") }
    var askTokenIdInput by remember(request) { mutableStateOf("") }
    var askAmountInput by remember(request) { mutableStateOf("") }
    var destinationInput by remember(request) { mutableStateOf(defaultReceiveAddr) }

    // DEX Fill Order state
    var fillAskInput by remember(request) { mutableStateOf("") }

    // HTLC Swap state
    var generatedPair by remember(request) { mutableStateOf<HtlcSecretPair?>(null) }
    var showRegenerateSecretConfirm by remember(request) { mutableStateOf(false) }
    var htlcSecretClearedOnBackground by remember(request) { mutableStateOf(false) }
    var htlcAmountInput by remember(request) { mutableStateOf("") }
    var htlcSecretHashInput by remember(request) { mutableStateOf("") }
    var htlcPreimageInput by remember(request) { mutableStateOf("") }
    var htlcSpendAddrInput by remember(request) { mutableStateOf("") }
    var htlcTimelockInput by remember(request) { mutableStateOf(MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS.toString()) }
    var htlcCompanionBtcCsvInput by remember(request) { mutableStateOf(MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS.toString()) }
    var htlcSwapRole by remember(request) { mutableStateOf(HtlcSwapRole.RESPONDER) }

    // EVM Bridge state
    val effectiveFees = bridgeFees.ifEmpty { MintlayerBridgeApiClient.DEFAULT_BRIDGE_FEE_SCHEDULES }
    var bridgeDirection by remember(request) {
        mutableStateOf((request as? ActiveTradeSheetRequest.BridgeTransfer)?.initialDirection ?: BridgeDirection.MINTLAYER_TO_EVM)
    }
    var selectedBridgeAssetSymbol by remember(request) {
        val initSym = ((request as? ActiveTradeSheetRequest.BridgeTransfer)?.initialAssetSymbol ?: "ML")
            .trim()
            .uppercase(Locale.US)
        mutableStateOf(initSym)
    }
    var bridgeAmountInput by remember(request) { mutableStateOf("") }
    var bridgeReceiverInput by remember(request, bridgeDirection) {
        mutableStateOf(if (bridgeDirection == BridgeDirection.EVM_TO_MINTLAYER) defaultReceiveAddr else "")
    }
    var bridgeEvmTxHashInput by remember(request) { mutableStateOf("") }

    LaunchedEffect(defaultReceiveAddr, bridgeDirection) {
        if (defaultReceiveAddr.isNotBlank()) {
            if (destinationInput.isBlank()) {
                destinationInput = defaultReceiveAddr
            }
            if (bridgeDirection == BridgeDirection.EVM_TO_MINTLAYER && bridgeReceiverInput.isBlank()) {
                bridgeReceiverInput = defaultReceiveAddr
            }
        }
    }

    val accentColor = when (request) {
        is ActiveTradeSheetRequest.CreateDexOrder,
        is ActiveTradeSheetRequest.FillDexOrder,
        is ActiveTradeSheetRequest.ConcludeDexOrder -> MintlayerGreen
        is ActiveTradeSheetRequest.InitiateHtlcSwap,
        is ActiveTradeSheetRequest.ClaimHtlcSwap,
        is ActiveTradeSheetRequest.RefundHtlcSwap -> WhaleGold
        is ActiveTradeSheetRequest.BridgeTransfer -> NeonCyan
    }

    val headerTitle = when (request) {
        is ActiveTradeSheetRequest.CreateDexOrder -> "CREATE NATIVE DEX ORDER (mordr1)"
        is ActiveTradeSheetRequest.FillDexOrder -> "FILL NATIVE DEX ORDER (mordr1)"
        is ActiveTradeSheetRequest.ConcludeDexOrder -> "CONCLUDE / CANCEL ORDER"
        is ActiveTradeSheetRequest.InitiateHtlcSwap -> "INITIATE BTC-ML HTLC SWAP"
        is ActiveTradeSheetRequest.ClaimHtlcSwap -> "CLAIM HTLC (REVEAL SECRET)"
        is ActiveTradeSheetRequest.RefundHtlcSwap -> "REFUND EXPIRED HTLC"
        is ActiveTradeSheetRequest.BridgeTransfer -> "PERMANENT EVM BRIDGE (/api/v1)"
    }

    var pendingClearIfAuthFails by remember(request) { mutableStateOf(false) }
    var screenOffDuringAuth by remember(request) { mutableStateOf(false) }

    fun clearHtlcSecrets() {
        val prevGenerated = generatedPair
        if (prevGenerated != null) {
            // P0-11: Never leave an orphaned secret hash populated after wiping its generated preimage!
            if (htlcSecretHashInput.trim().equals(prevGenerated.sha256HashHex, ignoreCase = true)) {
                htlcSecretHashInput = ""
            }
            generatedPair = null
            htlcSecretClearedOnBackground = true
        }
        htlcPreimageInput = ""
        if (prepared is PreparedTradeUnion.Htlc) {
            prepared = null
        }
    }

    LaunchedEffect(isWorking, screenOffDuringAuth) {
        if (!isWorking && screenOffDuringAuth) {
            screenOffDuringAuth = false
            pendingClearIfAuthFails = false
            clearHtlcSecrets()
        }
    }

    SecretScreenLifecycleEffect(
        onPause = {
            if (!isWorking && !InAppAuthPromptGuard.isPromptActive()) {
                clearHtlcSecrets()
            }
        },
        onStop = {
            if (isWorking || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearIfAuthFails = true
            } else {
                clearHtlcSecrets()
            }
        },
        onScreenOff = {
            if (isWorking || InAppAuthPromptGuard.isPromptActive()) {
                screenOffDuringAuth = true
            } else {
                clearHtlcSecrets()
            }
        }
    )
    DisposableEffect(Unit) {
        onDispose {
            generatedPair = null
            htlcPreimageInput = ""
            if (prepared is PreparedTradeUnion.Htlc) {
                prepared = null
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isWorking) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !isWorking
        ),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("trade_action_bottom_sheet")
    ) {
        SecretInputSecurityScope {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = when (request) {
                            is ActiveTradeSheetRequest.BridgeTransfer -> Icons.Default.Public
                            is ActiveTradeSheetRequest.InitiateHtlcSwap,
                            is ActiveTradeSheetRequest.ClaimHtlcSwap,
                            is ActiveTradeSheetRequest.RefundHtlcSwap -> Icons.Default.LockClock
                            else -> Icons.Default.SwapHoriz
                        },
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = headerTitle,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp
                    )
                }
                IconButton(enabled = !isWorking, onClick = { if (!isWorking) onDismiss() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            // =========================================================================
            // STEP 3: POST-BROADCAST / SUBMITTED STATE
            // =========================================================================
            if (broadcastRecord != null || submittedBridgeOutcome != null) {
                val txRec = broadcastRecord ?: submittedBridgeOutcome?.optimisticWalletRecord
                Surface(
                    color = ObsidianBackground,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MintlayerGreen),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trade_broadcast_success_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = MintlayerGreen, modifier = Modifier.size(22.dp))
                            Text(
                                text = if (submittedBridgeOutcome != null) "BRIDGE REQUEST SUBMITTED" else "BROADCAST TO MAINNET MEMPOOL",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                        }
                        submittedBridgeOutcome?.transfer?.let { tr ->
                            Text(
                                text = "Bridge UUID: ${tr.requestUuid}",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Stage: ${tr.stage.label} (${tr.rawApiState}) • Net: ${formatExactBridgeDecimal(tr.amountAfterFeesBigDecimal, maxDecimals = 11)} ${tr.assetSymbol}",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        txRec?.let { rec ->
                            Text(
                                text = "TX ID: ${rec.txId}",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "Logged in Wallet Activity with live MEMPOOL → CONFIRMED tracking.",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                            Button(
                                onClick = { onInspectBroadcastTx(rec) },
                                colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("trade_inspect_broadcast_tx_btn")
                            ) {
                                Text("VIEW TX DETAILS", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                            }
                        }
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                        ) {
                            Text("DONE", fontFamily = RobotoMonoFontFamily, color = TextPrimary)
                        }
                    }
                }
            }
            // =========================================================================
            // STEP 2: HUMAN-READABLE PRE-SIGN SAFETY CONFIRMATION SHEET
            // =========================================================================
            else if (prepared != null) {
                val activePlan = prepared!!
                val isSignArmed = rememberTransitionArmGuard(
                    stepKey = activePlan,
                    cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
                )
                val needsBridgeDestAck = activePlan is PreparedTradeUnion.Bridge &&
                    activePlan.plan.direction == BridgeDirection.MINTLAYER_TO_EVM
                var bridgeDestConfirmed by remember(activePlan) { mutableStateOf(false) }
                Surface(
                    color = ObsidianBackground,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.75f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trade_presign_safety_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "PRE-SIGN SAFETY CONFIRMATION",
                            color = accentColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )

                        when (activePlan) {
                            is PreparedTradeUnion.Dex -> {
                                val p = activePlan.plan
                                SafetyKvRow("Action", p.actionKind.title, accentColor)
                                if (p.orderId.isNotBlank()) SafetyKvRow("Order ID (mordr1)", p.orderId, NeonCyan)
                                SafetyKvRow(
                                    if (p.actionKind == DexOrderActionKind.FILL_ORDER) "You Pay (Ask)" else "Give Amount",
                                    if (p.actionKind == DexOrderActionKind.FILL_ORDER) "${p.askFormatted} ${p.askAsset.symbol}" else "${p.giveFormatted} ${p.giveAsset.symbol}",
                                    TextPrimary
                                )
                                if (!p.giveAsset.tokenId.isNullOrBlank()) {
                                    SafetyKvRow("Give Token ID (mmltk1)", p.giveAsset.tokenId, NeonCyan)
                                }
                                SafetyKvRow(
                                    if (p.actionKind == DexOrderActionKind.CREATE_ORDER) "Target Ask" else "You Receive",
                                    "${p.receiveFormatted} ${if (p.actionKind == DexOrderActionKind.CREATE_ORDER) p.askAsset.symbol else p.giveAsset.symbol}",
                                    MintlayerGreen
                                )
                                if (!p.askAsset.tokenId.isNullOrBlank()) {
                                    SafetyKvRow("Ask Token ID (mmltk1)", p.askAsset.tokenId, NeonCyan)
                                }
                                SafetyKvRow("Exchange Rate", p.exchangeRateLabel, WhaleGold)
                                SafetyKvRow("Destination", p.destinationAddress, TextSecondary)
                                SafetyKvRow(
                                    "Network Fee",
                                    "${String.format(Locale.US, "%.6f", p.feeMl)} ML (~${p.estimatedSizeBytes} B)",
                                    WhaleGold
                                )
                                TradeSafetyWarningBanner(
                                    text = when (p.actionKind) {
                                        DexOrderActionKind.CREATE_ORDER ->
                                            "Order Lock Notice: ${p.giveFormatted} ${p.giveAsset.symbol} will remain reserved in this open limit order until filled or canceled by your wallet."
                                        DexOrderActionKind.FILL_ORDER ->
                                            "Instant Settlement: Filling this order settles directly on-chain at the exact rate shown."
                                        DexOrderActionKind.CONCLUDE_ORDER ->
                                            "Cancel Order: Canceling returns any unfilled balance directly to your wallet address."
                                    }
                                )
                            }

                            is PreparedTradeUnion.Htlc -> {
                                val p = activePlan.plan
                                val lockMetadataValid = p.refundTimelockBlocks > 0L
                                val timelockDisplay = p.formattedTimelockLabel
                                SafetyKvRow("HTLC Action", p.actionKind.title, WhaleGold)
                                SafetyKvRow("Amount", "${p.amountFormatted} ${p.assetSymbol}", TextPrimary)
                                if (!p.tokenId.isNullOrBlank()) {
                                    SafetyKvRow("Token ID (mmltk1)", p.tokenId, NeonCyan)
                                }
                                if (p.actionKind != HtlcSwapActionKind.INITIATE_HTLC) {
                                    SafetyKvRow("Net Received", "${p.netOutputFormatted} ${p.assetSymbol}", MintlayerGreen)
                                }
                                SafetyKvRow("Secret Hash (SHA-256)", p.secretHashHex, NeonCyan)
                                SafetyKvRow("Spend Address", p.spendAddress, TextSecondary)
                                SafetyKvRow("Refund Address", p.refundAddress, TextSecondary)
                                SafetyKvRow(
                                    "Refund Timelock",
                                    timelockDisplay,
                                    if (lockMetadataValid) WhaleGold else FieryRed
                                )
                                p.btcCounterpartyTimelockBlocks?.let { btcBlks ->
                                    val roleDesc = if (p.swapRole == HtlcSwapRole.RESPONDER) "ML Initiates (ML > BTC)" else "ML Responds (BTC > ML)"
                                    SafetyKvRow(
                                        "Companion BTC Leg",
                                        "$btcBlks BTC blocks (~${String.format(Locale.US, "%.1f", (btcBlks * 10.0) / 60.0)}h) • $roleDesc",
                                        MintlayerGreen
                                    )
                                }
                                SafetyKvRow("Network Fee", "${String.format(Locale.US, "%.6f", p.feeMl)} ML", WhaleGold)
                                if (!lockMetadataValid) {
                                    Text(
                                        text = "⚠ SAFETY BLOCK: Missing or invalid HTLC timelock metadata — signing disabled (fail closed).",
                                        color = FieryRed,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp
                                    )
                                }
                                TradeSafetyWarningBanner(
                                    text = when (p.actionKind) {
                                        HtlcSwapActionKind.INITIATE_HTLC ->
                                            "Timelock & Vault Persistence: Your swap secret & contract metadata will be encrypted and saved to the Recovery Vault BEFORE broadcast, and retained until confirmed claim or refund after $timelockDisplay."
                                        HtlcSwapActionKind.CLAIM_HTLC ->
                                            "Secret Reveal Notice: Broadcasting this Claim tx publishes your 32-byte secret preimage on-chain, enabling your counterparty to settle the Bitcoin leg."
                                        HtlcSwapActionKind.REFUND_HTLC ->
                                            "Timelock Verification: Consensus will only accept this Refund tx after the $timelockDisplay timelock has fully matured."
                                    }
                                )
                            }

                            is PreparedTradeUnion.Bridge -> {
                                val p = activePlan.plan
                                val maxDec = p.asset.decimals.coerceIn(0, 11)
                                val amtText = formatExactBridgeDecimal(p.amountBigDecimal, maxDecimals = maxDec)
                                val feeText = formatExactBridgeDecimal(p.bridgeFeeBigDecimal, maxDecimals = maxDec)
                                val netText = formatExactBridgeDecimal(p.netReceivedBigDecimal, maxDecimals = maxDec)
                                SafetyKvRow("Bridge Route", p.direction.displayLabel, NeonCyan)
                                SafetyKvRow("Asset & Amount", "$amtText ${p.asset.assetSymbol}", TextPrimary)
                                SafetyKvRow("Bridge Fee (Sequential)", "$feeText ${p.asset.assetSymbol}", WhaleGold)
                                SafetyKvRow("Est. Net Received", "$netText ${p.asset.assetSymbol}", MintlayerGreen)
                                SafetyKvRow("Receiver Address", p.receiverAddress, NeonCyan)
                                if (p.depositAddress.isNotBlank()) SafetyKvRow("Official Bridge Vault Addr", p.depositAddress, TextSecondary)
                                if (p.direction == BridgeDirection.MINTLAYER_TO_EVM) {
                                    SafetyKvRow("Mintlayer Tx Fee", "${String.format(Locale.US, "%.6f", p.networkFeeMl)} ML", WhaleGold)
                                }
                                TradeSafetyWarningBanner(
                                    text = if (p.direction == BridgeDirection.MINTLAYER_TO_EVM) {
                                        "Cross-Chain Intent Signature: Your wallet will sign BOTH the Mintlayer deposit transaction AND a cryptographic deposit intent binding release strictly to ${p.receiverAddress} on Ethereum."
                                    } else {
                                        "Cross-Chain Deposit Verification: The Mintlayer Bridge will monitor Ethereum confirmations before releasing $netText ${p.asset.assetSymbol} to ${p.receiverAddress}."
                                    }
                                )
                            }
                        }
                    }
                }

                if (needsBridgeDestAck) {
                    val destAddr = (activePlan as PreparedTradeUnion.Bridge).plan.receiverAddress
                    val shortDest = if (destAddr.length > 18) "${destAddr.take(12)}…${destAddr.takeLast(6)}" else destAddr
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(
                                1.dp,
                                if (bridgeDestConfirmed) NeonCyan else BorderSubtle,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable(enabled = !isWorking) { bridgeDestConfirmed = !bridgeDestConfirmed }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Checkbox(
                            checked = bridgeDestConfirmed,
                            onCheckedChange = { if (!isWorking) bridgeDestConfirmed = it },
                            enabled = !isWorking,
                            colors = CheckboxDefaults.colors(
                                checkedColor = NeonCyan,
                                uncheckedColor = TextSecondary,
                                checkmarkColor = ObsidianBackground
                            ),
                            modifier = Modifier.testTag("bridge_confirm_receiver_checkbox")
                        )
                        Text(
                            text = "I verified the Ethereum receiver address ($shortDest) — cross-chain bridge deposits are irreversible.",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                }

                errorMsg?.let { err ->
                    Text(err, color = FieryRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !isWorking,
                        onClick = {
                            prepared = null
                            errorMsg = null
                        },
                        modifier = Modifier.weight(0.9f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("EDIT", fontFamily = RobotoMonoFontFamily, color = TextPrimary)
                    }
                    val htlcTimelockBlocked = activePlan is PreparedTradeUnion.Htlc && activePlan.plan.refundTimelockBlocks <= 0L
                    val isEvmToMlBridge = activePlan is PreparedTradeUnion.Bridge && activePlan.plan.direction == BridgeDirection.EVM_TO_MINTLAYER
                    val holdDuration = if (activePlan is PreparedTradeUnion.Dex) {
                        AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS
                    } else {
                        AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS
                    }
                    HoldToConfirmButton(
                        text = if (isEvmToMlBridge) "HOLD TO SUBMIT BRIDGE" else "HOLD TO SIGN & BROADCAST",
                        holdingText = if (isEvmToMlBridge) "KEEP HOLDING TO SUBMIT…" else "KEEP HOLDING TO SIGN…",
                        armingText = "REVIEW TRADE DETAILS…",
                        busyText = "WORKING…",
                        holdDurationMs = holdDuration,
                        enabled = !isWorking && !htlcTimelockBlocked && (!needsBridgeDestAck || bridgeDestConfirmed),
                        armed = isSignArmed,
                        isBusy = isWorking,
                        containerColor = accentColor,
                        contentColor = when (accentColor) {
                            MintlayerGreen -> OnAccentSecondary
                            WhaleGold -> OnAccentWarning
                            else -> OnAccentPrimary
                        },
                        leadingIcon = Icons.Default.Fingerprint,
                        modifier = Modifier.weight(1.7f).testTag("trade_confirm_sign_btn"),
                        onConfirmed = {
                            if (isWorking || htlcTimelockBlocked || (needsBridgeDestAck && !bridgeDestConfirmed)) {
                                return@HoldToConfirmButton
                            }
                            // P1-20: Lock button BEFORE launching biometric/PIN prompt to block double-tap race.
                            isWorking = true
                            pendingClearIfAuthFails = false
                            screenOffDuringAuth = false
                            errorMsg = null
                            val needsBiometric = when (activePlan) {
                                is PreparedTradeUnion.Bridge -> activePlan.plan.direction == BridgeDirection.MINTLAYER_TO_EVM
                                else -> true
                            }
                            val executeAction: (Cipher?) -> Unit = { unlockedCipher ->
                                when (activePlan) {
                                    is PreparedTradeUnion.Dex -> {
                                        val handleDex: (Result<TransactionDetailRecord>) -> Unit = { res ->
                                            isWorking = false
                                            res.onSuccess { broadcastRecord = it }
                                                .onFailure { errorMsg = it.message ?: "DEX broadcast failed." }
                                        }
                                        if (onSignAndBroadcastDexWithCipher != null) {
                                            onSignAndBroadcastDexWithCipher(activePlan.plan, unlockedCipher, handleDex)
                                        } else {
                                            onSignAndBroadcastDex(activePlan.plan, handleDex)
                                        }
                                    }
                                    is PreparedTradeUnion.Htlc -> {
                                        val handleHtlc: (Result<TransactionDetailRecord>) -> Unit = { res ->
                                            isWorking = false
                                            res.onSuccess { broadcastRecord = it }
                                                .onFailure { errorMsg = it.message ?: "HTLC broadcast failed." }
                                        }
                                        if (onSignAndBroadcastHtlcWithCipher != null) {
                                            onSignAndBroadcastHtlcWithCipher(activePlan.plan, unlockedCipher, handleHtlc)
                                        } else {
                                            onSignAndBroadcastHtlc(activePlan.plan, handleHtlc)
                                        }
                                    }
                                    is PreparedTradeUnion.Bridge -> {
                                        val handleBridge: (Result<BridgeSubmissionOutcome>) -> Unit = { res ->
                                            isWorking = false
                                            res.onSuccess { outcome ->
                                                submittedBridgeOutcome = outcome
                                                broadcastRecord = outcome.optimisticWalletRecord
                                            }.onFailure { errorMsg = it.message ?: "Bridge submission failed." }
                                        }
                                        if (onExecuteBridgeWithCipher != null) {
                                            onExecuteBridgeWithCipher(activePlan.plan, unlockedCipher, handleBridge)
                                        } else {
                                            onExecuteBridge(activePlan.plan, handleBridge)
                                        }
                                    }
                                }
                            }

                            if (!needsBiometric) {
                                executeAction(null)
                            } else {
                                InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                    context = context,
                                    title = "Authorize Mintlayer Signature",
                                    subtitle = headerTitle,
                                    requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                    prepareDecryptCipher = {
                                        onPrepareDecryptCipher?.invoke()
                                            ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                    },
                                    onSuccess = { unlockedCipher ->
                                        pendingClearIfAuthFails = false
                                        executeAction(unlockedCipher)
                                    },
                                    onError = { msg ->
                                        isWorking = false
                                        if (screenOffDuringAuth || pendingClearIfAuthFails) {
                                            screenOffDuringAuth = false
                                            pendingClearIfAuthFails = false
                                            clearHtlcSecrets()
                                        }
                                        errorMsg = msg
                                    }
                                )
                            }
                        }
                    )
                }
            }
            // =========================================================================
            // STEP 1: INTERACTIVE PARAMETER ENTRY FORM
            // =========================================================================
            else {
                when (request) {
                    is ActiveTradeSheetRequest.CreateDexOrder -> {
                        val giveAsset = selectableDexAssets.firstOrNull { (it.tokenId ?: "ML") == giveAssetKey }
                        val isGiveAssetMissing = giveAsset == null
                        Text("Select asset to lock (Give) and target currency (Ask):", color = TextSecondary, fontSize = 13.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            selectableDexAssets.forEach { asset ->
                                val assetKey = asset.tokenId ?: "ML"
                                val selected = assetKey == giveAssetKey
                                Surface(
                                    color = if (selected) MintlayerGreen.copy(alpha = 0.22f) else SurfaceElevated,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, if (selected) MintlayerGreen else BorderSubtle),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clickable(enabled = !isWorking) {
                                            giveAssetKey = assetKey
                                            errorMsg = null
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                        Text(
                                            text = "GIVE ${asset.symbol}",
                                            color = if (selected) MintlayerGreen else TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }

                        if (isGiveAssetMissing) {
                            Surface(
                                color = FieryRed.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, FieryRed),
                                modifier = Modifier.fillMaxWidth().testTag("dex_give_asset_missing_warning")
                            ) {
                                Text(
                                    text = "Selected Give token ($giveAssetKey) is no longer available in the latest wallet sync. Re-select an asset above before creating an order.",
                                    color = FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        TradeTextField(
                            value = giveAmountInput,
                            onValueChange = { giveAmountInput = it },
                            label = "Give Amount (${giveAsset?.symbol ?: "Unavailable"})",
                            tag = "dex_create_give_amount_input",
                            enabled = !isWorking && !isGiveAssetMissing
                        )
                        if (giveAsset != null && !giveAsset.tokenId.isNullOrBlank()) {
                            Text(
                                text = "Give Token ID: ${giveAsset.tokenId}",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.sp
                            )
                        }
                        TradeTextField(
                            value = askSymbolInput,
                            onValueChange = { askSymbolInput = it },
                            label = "Ask Symbol (e.g., GOLD or ML)",
                            tag = "dex_create_ask_symbol_input",
                            enabled = !isWorking
                        )
                        if (!askSymbolInput.trim().equals("ML", ignoreCase = true)) {
                            TradeTextField(
                                value = askTokenIdInput,
                                onValueChange = { askTokenIdInput = it },
                                label = "Ask Token ID (mmltk1...)",
                                tag = "dex_create_ask_token_input",
                                enabled = !isWorking
                            )
                        }
                        TradeTextField(
                            value = askAmountInput,
                            onValueChange = { askAmountInput = it },
                            label = "Ask Amount (${askSymbolInput.ifBlank { "TARGET" }})",
                            tag = "dex_create_ask_amount_input",
                            enabled = !isWorking
                        )
                        TradeTextField(
                            value = destinationInput,
                            onValueChange = { destinationInput = it },
                            label = "Conclude / Owner Address (mtc1...)",
                            tag = "dex_create_conclude_addr_input",
                            enabled = !isWorking
                        )
                    }

                    is ActiveTradeSheetRequest.FillDexOrder -> {
                        val ord = request.order
                        val askSym = ord.askAssetSymbol.ifBlank { "ML" }
                        val giveSym = ord.giveAssetSymbol.ifBlank { "MLS-01" }
                        val maxAsk = ord.askAmount.takeIf { it > 0.0 } ?: ord.askedMlAmount
                        val maxGive = ord.giveAmount.takeIf { it > 0.0 } ?: ord.lockedMlAmount

                        Surface(
                            color = ObsidianBackground,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Order: ${ord.orderIdBech32}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Available: ${String.format(Locale.US, "%,.4f", maxGive)} $giveSym  •  Asking: ${String.format(Locale.US, "%,.4f", maxAsk)} $askSym",
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 12.sp
                                )
                                if (ord.giveTokenId.isNotBlank()) {
                                    Text("Give Token ID: ${ord.giveTokenId}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                }
                                if (ord.askTokenId.isNotBlank()) {
                                    Text("Ask Token ID: ${ord.askTokenId}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                }
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val askFillScale = if (ord.askTokenId.isBlank()) 11 else ord.askTokenDecimals.coerceIn(0, 18)
                            listOf(
                                Triple("25%", 1L, 4L),
                                Triple("50%", 1L, 2L),
                                Triple("100%", 1L, 1L)
                            ).forEach { (lbl, num, den) ->
                                OutlinedButton(
                                    enabled = !isWorking,
                                    onClick = {
                                        val exactAskAtoms = ord.askBalanceAtoms?.takeIf { it > BigInteger.ZERO }
                                        if (exactAskAtoms != null) {
                                            val fillAtoms = exactAskAtoms
                                                .multiply(BigInteger.valueOf(num))
                                                .divide(BigInteger.valueOf(den))
                                            fillAskInput = BigDecimal(fillAtoms)
                                                .movePointLeft(askFillScale)
                                                .stripTrailingZeros()
                                                .toPlainString()
                                        } else if (maxAsk > 0.0 && maxAsk.isFinite()) {
                                            val safeMaxAsk = if (num == den) {
                                                // Avoid IEEE-754 upward rounding overshoot when exact atoms aren't cached
                                                val down = Math.nextDown(maxAsk).coerceAtLeast(0.0)
                                                BigDecimal.valueOf(down).setScale(askFillScale, RoundingMode.DOWN)
                                            } else {
                                                BigDecimal.valueOf(maxAsk)
                                                    .multiply(BigDecimal.valueOf(num))
                                                    .divide(BigDecimal.valueOf(den), askFillScale, RoundingMode.DOWN)
                                            }
                                            fillAskInput = safeMaxAsk.stripTrailingZeros().toPlainString()
                                        }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                                ) {
                                    Text(lbl, fontFamily = RobotoMonoFontFamily, color = MintlayerGreen, fontSize = 12.sp)
                                }
                            }
                        }

                        TradeTextField(
                            value = fillAskInput,
                            onValueChange = { fillAskInput = it },
                            label = "Fill Amount in Ask Currency ($askSym)",
                            tag = "dex_fill_amount_input",
                            enabled = !isWorking
                        )
                        TradeTextField(
                            value = destinationInput,
                            onValueChange = { destinationInput = it },
                            label = "Receive $giveSym Address (mtc1...)",
                            tag = "dex_fill_dest_input",
                            enabled = !isWorking
                        )
                    }

                    is ActiveTradeSheetRequest.ConcludeDexOrder -> {
                        val own = request.ownOrder
                        Surface(
                            color = ObsidianBackground,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Order ID: ${own.orderId}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                if (!own.giveTokenId.isNullOrBlank()) {
                                    Text("Token ID (mmltk1): ${own.giveTokenId}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                }
                                Text(
                                    text = "Remaining Locked: ${WalletAssetHolding.formatAtomsWithDecimals(own.remainingGiveAtoms, own.giveDecimals)} ${own.giveSymbol}",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Filled Progress: ${String.format(Locale.US, "%.1f%%", own.fillPercent)}",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        TradeTextField(
                            value = destinationInput,
                            onValueChange = { destinationInput = it },
                            label = "Reclaim Destination Address (mtc1...)",
                            tag = "dex_conclude_dest_input",
                            enabled = !isWorking
                        )
                    }

                    is ActiveTradeSheetRequest.InitiateHtlcSwap -> {
                        OutlinedButton(
                            enabled = !isWorking,
                            onClick = {
                                if (generatedPair != null) {
                                    showRegenerateSecretConfirm = true
                                } else {
                                    val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
                                    generatedPair = pair
                                    htlcSecretHashInput = pair.sha256HashHex
                                    htlcSecretClearedOnBackground = false
                                }
                            },
                            border = BorderStroke(1.dp, WhaleGold),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp)
                                .testTag("htlc_generate_secret_btn")
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("GENERATE 32-BYTE SECRET & HASH160", fontFamily = RobotoMonoFontFamily, color = WhaleGold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }

                        if (htlcSecretClearedOnBackground) {
                            Surface(
                                color = FieryRed.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, FieryRed),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("htlc_secret_cleared_warning")
                            ) {
                                Text(
                                    text = "Security notice: Your un-broadcast HTLC secret & hash were cleared when the app moved to the background. Tap GENERATE above for a fresh secret pair before locking funds.",
                                    color = FieryRed,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        generatedPair?.let { pair ->
                            Surface(
                                color = ObsidianBackground,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("SECRET PREIMAGE (KEEP PRIVATE!)", color = FieryRed, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 11.sp)
                                        IconButton(
                                            onClick = {
                                                com.example.ui.components.copySensitiveToClipboard(
                                                    context = context,
                                                    label = "HTLC Secret Preimage",
                                                    secret = pair.secretPreimageHex
                                                )
                                                Toast.makeText(context, "HTLC secret copied (auto-clears in 45s)", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Secret", tint = WhaleGold, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Text(pair.secretPreimageHex, color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                    Text(
                                        "Screen-capture notice: mirroring/recording protection is off for Phone Link convenience — avoid screen sharing while preimage is visible.",
                                        color = FieryRed.copy(alpha = 0.9f),
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp
                                    )
                                    Text("BTC P2WSH Template: ${pair.bitcoinHtlcScriptTemplate()}", color = TextMuted, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp)
                                }
                            }
                        }

                        TradeTextField(
                            value = htlcAmountInput,
                            onValueChange = { htlcAmountInput = it },
                            label = "ML Amount to Lock in HTLC",
                            tag = "htlc_amount_input",
                            enabled = !isWorking
                        )
                        TradeTextField(
                            value = htlcSecretHashInput,
                            onValueChange = {
                                htlcSecretHashInput = it
                                htlcSecretClearedOnBackground = false
                            },
                            label = "HASH160 Secret Hash (40 hex chars)",
                            tag = "htlc_secret_hash_input",
                            enabled = !isWorking
                        )
                        TradeTextField(
                            value = htlcSpendAddrInput,
                            onValueChange = { htlcSpendAddrInput = it },
                            label = "Counterparty Spend Address (mtc1...)",
                            tag = "htlc_spend_addr_input",
                            enabled = !isWorking
                        )
                        TradeTextField(
                            value = htlcTimelockInput,
                            onValueChange = { htlcTimelockInput = it },
                            label = "ML Refund Timelock (Blocks, e.g. 1440 ≈ 48h)",
                            tag = "htlc_timelock_input",
                            enabled = !isWorking
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                HtlcSwapRole.RESPONDER to "ML INITIATES (ML ≥ 2×BTC)",
                                HtlcSwapRole.INITIATOR to "ML RESPONDS (BTC ≥ 2×ML)"
                            ).forEach { (roleOpt, label) ->
                                val active = htlcSwapRole == roleOpt
                                Surface(
                                    color = if (active) WhaleGold.copy(alpha = 0.2f) else SurfaceElevated,
                                    shape = RoundedCornerShape(7.dp),
                                    border = BorderStroke(1.dp, if (active) WhaleGold else BorderSubtle),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 36.dp).clickable(enabled = !isWorking) {
                                        htlcSwapRole = roleOpt
                                        if (roleOpt == HtlcSwapRole.RESPONDER && htlcTimelockInput == "360" && htlcCompanionBtcCsvInput == "144") {
                                            htlcTimelockInput = MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS.toString()
                                            htlcCompanionBtcCsvInput = MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS.toString()
                                        } else if (roleOpt == HtlcSwapRole.INITIATOR &&
                                            htlcTimelockInput == MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS.toString() &&
                                            htlcCompanionBtcCsvInput == MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS.toString()
                                        ) {
                                            htlcTimelockInput = "360"
                                            htlcCompanionBtcCsvInput = "144"
                                        }
                                        errorMsg = null
                                    }
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                                        Text(label, color = if (active) WhaleGold else TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        TradeTextField(
                            value = htlcCompanionBtcCsvInput,
                            onValueChange = { htlcCompanionBtcCsvInput = it },
                            label = "Companion BTC CSV Blocks (Required, e.g. 72 ≈ 12h)",
                            tag = "htlc_companion_btc_csv_input",
                            enabled = !isWorking
                        )
                        val btcCsvPrev = htlcCompanionBtcCsvInput.trim().toIntOrNull() ?: 0
                        val mlBlkPrev = htlcTimelockInput.trim().toLongOrNull() ?: 0L
                        val asymRes = MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                            btcCsvBlocks = btcCsvPrev,
                            mlLockBlocks = mlBlkPrev,
                            role = htlcSwapRole
                        )
                        Text(
                            text = if (asymRes.isSuccess) {
                                val mlHrs = String.format(Locale.US, "%.1f", (mlBlkPrev * 2.0) / 60.0)
                                val btcHrs = String.format(Locale.US, "%.1f", (btcCsvPrev * 10.0) / 60.0)
                                "Asymmetric Timelock Valid ✓ (ML ~${mlHrs}h vs BTC ~${btcHrs}h, ≥ max(2×, +12h))"
                            } else {
                                asymRes.exceptionOrNull()?.message ?: "Companion BTC CSV timelock is required and must satisfy asymmetric safety margin."
                            },
                            color = if (asymRes.isSuccess) MintlayerGreen else FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.testTag("htlc_ml_asymmetric_timelock_banner")
                        )
                        TradeTextField(
                            value = destinationInput,
                            onValueChange = { destinationInput = it },
                            label = "Your Refund Address (mtc1...)",
                            tag = "htlc_refund_addr_input",
                            enabled = !isWorking
                        )
                    }

                    is ActiveTradeSheetRequest.ClaimHtlcSwap -> {
                        val htlc = request.htlc
                        val lockVal = htlc.refundTimelockBlocks
                        val lockMissing = lockVal == null || lockVal <= 0L
                        val lockLabel = MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(htlc.refundLockKind, lockVal)
                        Surface(color = ObsidianBackground, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, if (lockMissing) FieryRed else BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("HTLC UTXO: ${htlc.sourceTxId.take(16)}…:${htlc.outputIndex}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp)
                                Text("Locked Amount: ${WalletAssetHolding.formatAtomsWithDecimals(htlc.amountAtoms, htlc.decimals)} ${htlc.assetSymbol}", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                if (!htlc.tokenId.isNullOrBlank()) {
                                    Text("Token ID (mmltk1): ${htlc.tokenId}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                }
                                Text("Timelock: $lockLabel", color = if (lockMissing) FieryRed else TextSecondary, fontSize = 12.sp)
                                if (lockMissing) {
                                    Text("⚠ Missing HTLC timelock metadata — claiming blocked (fail closed) to prevent invalid V1 sighash.", color = FieryRed, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        TradeTextField(
                            value = htlcPreimageInput,
                            onValueChange = { htlcPreimageInput = it },
                            label = "32-Byte Secret Preimage (64 hex chars)",
                            tag = "htlc_claim_preimage_input",
                            isSensitive = true,
                            enabled = !isWorking && !lockMissing
                        )
                        TradeTextField(
                            value = destinationInput,
                            onValueChange = { destinationInput = it },
                            label = "Claim Destination Address (mtc1...)",
                            tag = "htlc_claim_dest_input",
                            enabled = !isWorking && !lockMissing
                        )
                    }

                    is ActiveTradeSheetRequest.RefundHtlcSwap -> {
                        val htlc = request.htlc
                        val lockVal = htlc.refundTimelockBlocks
                        val lockMissing = lockVal == null || lockVal <= 0L
                        val lockLabel = MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(htlc.refundLockKind, lockVal)
                        Surface(color = ObsidianBackground, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, if (lockMissing) FieryRed else WhaleGold.copy(alpha = 0.6f)), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("HTLC UTXO: ${htlc.sourceTxId.take(16)}…:${htlc.outputIndex}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp)
                                Text("Refund Amount: ${WalletAssetHolding.formatAtomsWithDecimals(htlc.amountAtoms, htlc.decimals)} ${htlc.assetSymbol}", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                if (!htlc.tokenId.isNullOrBlank()) {
                                    Text("Token ID (mmltk1): ${htlc.tokenId}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                }
                                Text("Timelock: $lockLabel", color = if (lockMissing) FieryRed else TextSecondary, fontSize = 12.sp)
                                if (lockMissing) {
                                    Text("⚠ Missing HTLC timelock metadata — refund blocked (fail closed) to prevent invalid V1 sighash.", color = FieryRed, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        TradeTextField(
                            value = destinationInput,
                            onValueChange = { destinationInput = it },
                            label = "Refund Destination Address (mtc1...)",
                            tag = "htlc_refund_dest_input",
                            enabled = !isWorking && !lockMissing
                        )
                    }

                    is ActiveTradeSheetRequest.BridgeTransfer -> {
                        val selectedAsset = effectiveFees.firstOrNull {
                            it.assetSymbol.equals(selectedBridgeAssetSymbol, ignoreCase = true)
                        }
                        val isBridgeAssetMissing = selectedAsset == null
                        // Direction Selector
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            BridgeDirection.entries.forEach { dir ->
                                val active = bridgeDirection == dir
                                Surface(
                                    color = if (active) NeonCyan.copy(alpha = 0.22f) else SurfaceElevated,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, if (active) NeonCyan else BorderSubtle),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clickable(enabled = !isWorking) {
                                            bridgeDirection = dir
                                            bridgeReceiverInput = if (dir == BridgeDirection.EVM_TO_MINTLAYER) defaultReceiveAddr else ""
                                        }
                                        .testTag("bridge_dir_${dir.name.lowercase()}")
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                                        Text(
                                            text = dir.shortBadge,
                                            color = if (active) NeonCyan else TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }

                        // Asset chips
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            effectiveFees.forEach { fee ->
                                val active = fee.assetSymbol.equals(selectedBridgeAssetSymbol, ignoreCase = true)
                                Surface(
                                    color = if (active) PurpleAccent.copy(alpha = 0.24f) else SurfaceElevated,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, if (active) PurpleAccent else BorderSubtle),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clickable(enabled = !isWorking) {
                                            selectedBridgeAssetSymbol = fee.assetSymbol.trim().uppercase(Locale.US)
                                            errorMsg = null
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                        Text(
                                            text = fee.assetSymbol,
                                            color = if (active) PurpleAccent else TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }

                        if (isBridgeAssetMissing) {
                            Surface(
                                color = FieryRed.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, FieryRed),
                                modifier = Modifier.fillMaxWidth().testTag("bridge_asset_missing_warning")
                            ) {
                                Text(
                                    text = "Selected bridge asset ($selectedBridgeAssetSymbol) is unavailable in the refreshed schedule. Re-select an asset above before submitting.",
                                    color = FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        // Live exact BigDecimal fee & minimum summary (no Double truncation)
                        val displayAsset = selectedAsset ?: effectiveFees.first()
                        val isLiveForDir = selectedAsset?.isLiveForDirection(bridgeDirection) == true
                        val amtBd = MintlayerTransactionBuilder.parseStrictDecimalInput(
                            raw = bridgeAmountInput,
                            maxDecimals = displayAsset.decimals
                        ).getOrNull()?.takeIf { it > BigDecimal.ZERO } ?: BigDecimal.ZERO
                        val estFeeBd = displayAsset.computeBridgeFeeDecimal(bridgeDirection, amtBd)
                        val estNetBd = displayAsset.computeNetReceivedDecimal(bridgeDirection, amtBd)
                        Surface(
                            color = ObsidianBackground,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (isLiveForDir) BorderSubtle else WhaleGold),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = if (isLiveForDir) {
                                        "LIVE BRIDGE API SCHEDULE ✓"
                                    } else {
                                        "OFFLINE FALLBACK SCHEDULE — TAP REFRESH IN BRIDGE TAB BEFORE SUBMITTING"
                                    },
                                    color = if (isLiveForDir) MintlayerGreen else FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                    modifier = Modifier.testTag("bridge_schedule_status_banner")
                                )
                                val bridgeMaxDec = displayAsset.decimals.coerceIn(0, 11)
                                Text(
                                    text = "Min: ${formatExactBridgeDecimal(displayAsset.minBridgeAmountDecimal, bridgeMaxDec)} ${displayAsset.assetSymbol} • Est. Bridge Fee: ${formatExactBridgeDecimal(estFeeBd, bridgeMaxDec)} ${displayAsset.assetSymbol}",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "Est. Net Received: ${formatExactBridgeDecimal(estNetBd, bridgeMaxDec)} ${displayAsset.assetSymbol}",
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                val officialDepositAddr = if (bridgeDirection == BridgeDirection.MINTLAYER_TO_EVM) {
                                    displayAsset.mintlayerDepositAddress
                                } else {
                                    displayAsset.evmDepositAddress
                                }
                                Text(
                                    text = if (officialDepositAddr.isNotBlank()) {
                                        "Official Bridge Vault: $officialDepositAddr"
                                    } else {
                                        "Official Bridge Vault: Not synced (Refresh bridge fees first)"
                                    },
                                    color = if (officialDepositAddr.isNotBlank()) TextSecondary else FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 11.sp,
                                    modifier = Modifier.testTag("bridge_official_deposit_addr_text")
                                )
                                if (displayAsset.evmTokenContract.isNotBlank()) {
                                    Text(
                                        text = "ERC-20 Contract: ${displayAsset.evmTokenContract}",
                                        color = TextMuted,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }

                        TradeTextField(
                            value = bridgeAmountInput,
                            onValueChange = { bridgeAmountInput = it },
                            label = "Amount (${selectedAsset?.assetSymbol ?: selectedBridgeAssetSymbol})",
                            tag = "bridge_amount_input",
                            enabled = !isWorking && !isBridgeAssetMissing
                        )
                        TradeTextField(
                            value = bridgeReceiverInput,
                            onValueChange = { bridgeReceiverInput = it },
                            label = if (bridgeDirection == BridgeDirection.MINTLAYER_TO_EVM) {
                                "Ethereum Receiver Address (0x... EIP-55)"
                            } else {
                                "Mintlayer Receiver Address (mtc1...)"
                            },
                            tag = "bridge_receiver_input",
                            enabled = !isWorking
                        )
                        if (bridgeDirection == BridgeDirection.MINTLAYER_TO_EVM && bridgeReceiverInput.trim().isNotEmpty()) {
                            val evmCheck = MintlayerBridgeOrchestrator.evaluateEvmAddress(bridgeReceiverInput)
                            val (statusText, statusColor) = when (evmCheck) {
                                EvmAddressChecksumStatus.VALID_CHECKSUM ->
                                    "EIP-55 Checksum Valid ✓" to MintlayerGreen
                                EvmAddressChecksumStatus.ALL_LOWERCASE_UNCHECKSUMMED,
                                EvmAddressChecksumStatus.ALL_UPPERCASE_UNCHECKSUMMED ->
                                    "Warning: Unchecksummed EVM address — verify carefully or tap Apply EIP-55." to WhaleGold
                                EvmAddressChecksumStatus.INVALID_CHECKSUM ->
                                    "Invalid EIP-55 mixed-case checksum — address has a typo and is blocked." to FieryRed
                                EvmAddressChecksumStatus.INVALID_FORMAT ->
                                    "Invalid EVM address format (expected 0x + 40 hex chars)." to FieryRed
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = statusText,
                                    color = statusColor,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f).testTag("bridge_evm_checksum_status")
                                )
                                if (evmCheck == EvmAddressChecksumStatus.ALL_LOWERCASE_UNCHECKSUMMED ||
                                    evmCheck == EvmAddressChecksumStatus.ALL_UPPERCASE_UNCHECKSUMMED
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            MintlayerBridgeOrchestrator.toEip55ChecksumAddress(bridgeReceiverInput)?.let {
                                                bridgeReceiverInput = it
                                            }
                                        },
                                        border = BorderStroke(1.dp, WhaleGold),
                                        modifier = Modifier.defaultMinSize(minHeight = 32.dp).testTag("bridge_apply_eip55_btn")
                                    ) {
                                        Text("APPLY EIP-55", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        if (bridgeDirection == BridgeDirection.EVM_TO_MINTLAYER) {
                            TradeTextField(
                                value = bridgeEvmTxHashInput,
                                onValueChange = { bridgeEvmTxHashInput = it },
                                label = "Ethereum Deposit Tx Hash (0x..., optional)",
                                tag = "bridge_evm_tx_hash_input",
                                enabled = !isWorking
                            )
                        }
                    }
                }

                errorMsg?.let { err ->
                    Text(err, color = FieryRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }

                val htlcInputLockMissing = when (request) {
                    is ActiveTradeSheetRequest.ClaimHtlcSwap -> {
                        val v = request.htlc.refundTimelockBlocks
                        v == null || v <= 0L
                    }
                    is ActiveTradeSheetRequest.RefundHtlcSwap -> {
                        val v = request.htlc.refundTimelockBlocks
                        v == null || v <= 0L
                    }
                    else -> false
                }

                val selectedAssetUnavailable = when (request) {
                    is ActiveTradeSheetRequest.CreateDexOrder ->
                        selectableDexAssets.none { (it.tokenId ?: "ML") == giveAssetKey }
                    is ActiveTradeSheetRequest.BridgeTransfer ->
                        effectiveFees.none { it.assetSymbol.equals(selectedBridgeAssetSymbol, ignoreCase = true) }
                    else -> false
                }

                val prepareDebounceGate = rememberTapDebounceGate()
                Button(
                    enabled = !isWorking && !htlcInputLockMissing && !selectedAssetUnavailable,
                    onClick = {
                        if (isWorking) return@Button
                        if (htlcInputLockMissing) {
                            errorMsg = "Missing HTLC timelock metadata from indexer; refusing to sign (fail closed)."
                            return@Button
                        }
                        errorMsg = null
                        when (request) {
                            is ActiveTradeSheetRequest.CreateDexOrder -> {
                                val giveAsset = selectableDexAssets.firstOrNull { (it.tokenId ?: "ML") == giveAssetKey }
                                if (giveAsset == null) {
                                    errorMsg = "Selected Give token ($giveAssetKey) is no longer available in the latest wallet sync. Re-select an asset."
                                    return@Button
                                }
                                val giveAtoms = MintlayerTransactionBuilder.parseStrictTokenToAtoms(
                                    raw = giveAmountInput,
                                    decimals = giveAsset.decimals
                                ).getOrElse { err ->
                                    errorMsg = err.message ?: "Enter a valid Give amount greater than 0."
                                    return@Button
                                }
                                val askSym = askSymbolInput.trim().uppercase(Locale.US).ifBlank { "GOLD" }
                                val askIsMl = askSym == "ML"
                                if (giveAtoms <= BigInteger.ZERO || askAmountInput.trim().isBlank()) {
                                    errorMsg = "Enter valid Give and Ask amounts greater than 0."
                                    return@Button
                                }
                                val decimalHandler = onPrepareCreateOrderDecimal
                                if (decimalHandler != null) {
                                    if (!prepareDebounceGate.tryConsume()) return@Button
                                    isWorking = true
                                    decimalHandler(
                                        giveAsset,
                                        giveAtoms,
                                        if (askIsMl) null else askTokenIdInput.trim(),
                                        askSym,
                                        askAmountInput,
                                        destinationInput
                                    ) { res ->
                                        isWorking = false
                                        res.onSuccess { prepared = PreparedTradeUnion.Dex(it) }
                                            .onFailure { errorMsg = it.message ?: "Failed to prepare CreateOrder." }
                                    }
                                } else {
                                    val heldToken = if (askIsMl) null else tokenHoldings.firstOrNull {
                                        it.tokenId.equals(askTokenIdInput.trim(), ignoreCase = true)
                                    }
                                    val askDec = when {
                                        askIsMl -> 11
                                        heldToken != null -> heldToken.decimals
                                        else -> 11
                                    }
                                    val askAsset = DexAssetDescriptor(
                                        tokenId = if (askIsMl) null else askTokenIdInput.trim(),
                                        symbol = heldToken?.symbol?.ifBlank { askSym } ?: askSym,
                                        decimals = askDec
                                    )
                                    val askAtoms = MintlayerTransactionBuilder.parseStrictTokenToAtoms(
                                        raw = askAmountInput,
                                        decimals = askDec
                                    ).getOrElse { err ->
                                        errorMsg = err.message ?: "Enter a valid Ask amount greater than 0."
                                        return@Button
                                    }
                                    if (askAtoms <= BigInteger.ZERO) {
                                        errorMsg = "Enter valid Give and Ask amounts greater than 0."
                                        return@Button
                                    }
                                    if (!prepareDebounceGate.tryConsume()) return@Button
                                    isWorking = true
                                    onPrepareCreateOrder(giveAsset, giveAtoms, askAsset, askAtoms, destinationInput) { res ->
                                        isWorking = false
                                        res.onSuccess { prepared = PreparedTradeUnion.Dex(it) }
                                            .onFailure { errorMsg = it.message ?: "Failed to prepare CreateOrder." }
                                    }
                                }
                            }

                            is ActiveTradeSheetRequest.FillDexOrder -> {
                                val askDec = if (request.order.askTokenId.isBlank()) 11 else request.order.askTokenDecimals.coerceIn(0, 18)
                                val fillAtoms = MintlayerTransactionBuilder.parseStrictTokenToAtoms(
                                    raw = fillAskInput,
                                    decimals = askDec
                                ).getOrElse { err ->
                                    errorMsg = err.message ?: "Enter a valid fill amount greater than 0."
                                    return@Button
                                }
                                if (fillAtoms <= BigInteger.ZERO) {
                                    errorMsg = "Enter a valid fill amount greater than 0."
                                    return@Button
                                }
                                if (!prepareDebounceGate.tryConsume()) return@Button
                                isWorking = true
                                onPrepareFillOrder(request.order, fillAtoms, destinationInput) { res ->
                                    isWorking = false
                                    res.onSuccess { prepared = PreparedTradeUnion.Dex(it) }
                                        .onFailure { errorMsg = it.message ?: "Failed to prepare FillOrder." }
                                }
                            }

                            is ActiveTradeSheetRequest.ConcludeDexOrder -> {
                                if (!prepareDebounceGate.tryConsume()) return@Button
                                isWorking = true
                                onPrepareConcludeOrder(request.ownOrder, destinationInput) { res ->
                                    isWorking = false
                                    res.onSuccess { prepared = PreparedTradeUnion.Dex(it) }
                                        .onFailure { errorMsg = it.message ?: "Failed to prepare ConcludeOrder." }
                                }
                            }

                            is ActiveTradeSheetRequest.InitiateHtlcSwap -> {
                                val atoms = MintlayerTransactionBuilder.parseStrictMlToAtoms(htlcAmountInput).getOrElse { err ->
                                    errorMsg = err.message ?: "Enter a valid ML amount to lock in the HTLC."
                                    return@Button
                                }
                                val timelock = htlcTimelockInput.trim().toLongOrNull()
                                if (timelock == null || timelock <= 0L) {
                                    errorMsg = "Enter a valid positive ML refund timelock in blocks."
                                    return@Button
                                }
                                // P0-3: Companion BTC CSV timelock + swap role are MANDATORY before locking HTLC funds.
                                val btcCsv = htlcCompanionBtcCsvInput.trim().toIntOrNull()
                                if (btcCsv == null || btcCsv !in 6..65_535) {
                                    errorMsg = "Companion BTC CSV timelock is required (6–65,535 BTC blocks) to enforce asymmetric swap safety."
                                    return@Button
                                }
                                MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                                    btcCsvBlocks = btcCsv,
                                    mlLockBlocks = timelock,
                                    role = htlcSwapRole
                                ).onFailure { err ->
                                    errorMsg = err.message ?: "Asymmetric timelock check failed."
                                    return@Button
                                }
                                if (atoms <= BigInteger.ZERO) {
                                    errorMsg = "Enter a valid ML amount to lock in the HTLC."
                                    return@Button
                                }
                                if (!prepareDebounceGate.tryConsume()) return@Button
                                isWorking = true
                                val withTimelockHandler = onPrepareInitiateHtlcWithTimelock
                                if (withTimelockHandler != null) {
                                    withTimelockHandler(
                                        atoms,
                                        htlcSecretHashInput,
                                        htlcSpendAddrInput,
                                        destinationInput,
                                        timelock,
                                        generatedPair?.secretPreimageHex,
                                        btcCsv,
                                        htlcSwapRole
                                    ) { res ->
                                        isWorking = false
                                        res.onSuccess { prepared = PreparedTradeUnion.Htlc(it) }
                                            .onFailure { errorMsg = it.message ?: "Failed to prepare HTLC initiation." }
                                    }
                                } else {
                                    onPrepareInitiateHtlc(
                                        atoms,
                                        htlcSecretHashInput,
                                        htlcSpendAddrInput,
                                        destinationInput,
                                        timelock,
                                        generatedPair?.secretPreimageHex
                                    ) { res ->
                                        isWorking = false
                                        res.onSuccess { prepared = PreparedTradeUnion.Htlc(it) }
                                            .onFailure { errorMsg = it.message ?: "Failed to prepare HTLC initiation." }
                                    }
                                }
                            }

                            is ActiveTradeSheetRequest.ClaimHtlcSwap -> {
                                if (!prepareDebounceGate.tryConsume()) return@Button
                                isWorking = true
                                onPrepareClaimHtlc(request.htlc, htlcPreimageInput, destinationInput) { res ->
                                    isWorking = false
                                    res.onSuccess { prepared = PreparedTradeUnion.Htlc(it) }
                                        .onFailure { errorMsg = it.message ?: "Failed to prepare HTLC claim." }
                                }
                            }

                            is ActiveTradeSheetRequest.RefundHtlcSwap -> {
                                if (!prepareDebounceGate.tryConsume()) return@Button
                                isWorking = true
                                onPrepareRefundHtlc(request.htlc, destinationInput) { res ->
                                    isWorking = false
                                    res.onSuccess { prepared = PreparedTradeUnion.Htlc(it) }
                                        .onFailure { errorMsg = it.message ?: "Failed to prepare HTLC refund." }
                                }
                            }

                            is ActiveTradeSheetRequest.BridgeTransfer -> {
                                val selectedAsset = effectiveFees.firstOrNull {
                                    it.assetSymbol.equals(selectedBridgeAssetSymbol, ignoreCase = true)
                                }
                                if (selectedAsset == null) {
                                    errorMsg = "Selected bridge asset ($selectedBridgeAssetSymbol) is unavailable in the refreshed schedule. Re-select an asset."
                                    return@Button
                                }
                                if (!selectedAsset.isLiveForDirection(bridgeDirection)) {
                                    errorMsg = "Live Bridge API fees for ${bridgeDirection.shortBadge} have not been synced. Tap Refresh in the Bridge tab before submitting."
                                    return@Button
                                }
                                if (bridgeDirection == BridgeDirection.MINTLAYER_TO_EVM) {
                                    val evmCheck = MintlayerBridgeOrchestrator.evaluateEvmAddress(bridgeReceiverInput)
                                    if (evmCheck == EvmAddressChecksumStatus.INVALID_CHECKSUM) {
                                        errorMsg = "Ethereum receiver address failed EIP-55 checksum verification. Correct any typos before bridging."
                                        return@Button
                                    }
                                    if (evmCheck == EvmAddressChecksumStatus.INVALID_FORMAT) {
                                        errorMsg = "Enter a valid Ethereum/EVM receiver address (0x followed by 40 hex chars)."
                                        return@Button
                                    }
                                }
                                val amtDec = MintlayerTransactionBuilder.parseStrictDecimalInput(
                                    raw = bridgeAmountInput,
                                    maxDecimals = selectedAsset.decimals
                                ).getOrElse { err ->
                                    errorMsg = err.message ?: "Enter a valid bridge amount greater than 0."
                                    return@Button
                                }
                                if (amtDec <= BigDecimal.ZERO) {
                                    errorMsg = "Enter a valid bridge amount greater than 0."
                                    return@Button
                                }
                                val decimalHandler = onPrepareBridgeDecimal
                                if (decimalHandler != null) {
                                    if (!prepareDebounceGate.tryConsume()) return@Button
                                    isWorking = true
                                    decimalHandler(
                                        bridgeDirection,
                                        selectedAsset,
                                        amtDec,
                                        bridgeReceiverInput,
                                        "", // Never allow arbitrary unverified manual deposit overrides
                                        bridgeEvmTxHashInput
                                    ) { res ->
                                        isWorking = false
                                        res.onSuccess { prepared = PreparedTradeUnion.Bridge(it) }
                                            .onFailure { errorMsg = it.message ?: "Failed to prepare Bridge transfer." }
                                    }
                                } else {
                                    val amt = amtDec.toDouble()
                                    if (!amt.isFinite() || amt <= 0.0) {
                                        errorMsg = "Enter a valid bridge amount greater than 0."
                                        return@Button
                                    }
                                    if (!prepareDebounceGate.tryConsume()) return@Button
                                    isWorking = true
                                    onPrepareBridge(
                                        bridgeDirection,
                                        selectedAsset,
                                        amt,
                                        bridgeReceiverInput,
                                        "",
                                        bridgeEvmTxHashInput
                                    ) { res ->
                                        isWorking = false
                                        res.onSuccess { prepared = PreparedTradeUnion.Bridge(it) }
                                            .onFailure { errorMsg = it.message ?: "Failed to prepare Bridge transfer." }
                                    }
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = when (accentColor) {
                            MintlayerGreen -> OnAccentSecondary
                            WhaleGold -> OnAccentWarning
                            else -> OnAccentPrimary
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("trade_prepare_btn")
                ) {
                    if (isWorking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = when (accentColor) {
                                MintlayerGreen -> OnAccentSecondary
                                WhaleGold -> OnAccentWarning
                                else -> OnAccentPrimary
                            },
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("REVIEW & CONFIRM", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    }
                }
            }
        }
        }
    }

    if (showRegenerateSecretConfirm) {
        SimpleConfirmDialog(
            title = "REPLACE GENERATED SWAP SECRET?",
            body = "You already generated a 32-byte HTLC secret and SHA-256 hash. Generating a new one will permanently overwrite the current un-broadcast secret — if you already shared its hash with a counterparty, they will not match.",
            confirmLabel = "Replace Secret",
            accentColor = WhaleGold,
            confirmContentColor = OnAccentWarning,
            confirmTestTag = "htlc_confirm_regenerate_secret_btn",
            onConfirm = {
                showRegenerateSecretConfirm = false
                val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
                generatedPair = pair
                htlcSecretHashInput = pair.sha256HashHex
                htlcSecretClearedOnBackground = false
            },
            onDismiss = { showRegenerateSecretConfirm = false }
        )
    }
}

@Composable
private fun TradeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    isSensitive: Boolean = false,
    enabled: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        label = { Text(label, color = TextSecondary, fontSize = 12.sp) },
        singleLine = true,
        keyboardOptions = if (isSensitive) {
            KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password)
        } else {
            KeyboardOptions.Default
        },
        textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = NeonCyan,
            unfocusedBorderColor = BorderSubtle,
            focusedContainerColor = ObsidianBackground,
            unfocusedContainerColor = ObsidianBackground
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSensitive) Modifier.semantics { password() } else Modifier)
            .testTag(tag)
    )
}

@Composable
private fun SafetyKvRow(label: String, value: String, valueColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = TextMuted, fontSize = 11.sp, fontFamily = RobotoMonoFontFamily)
        Text(value, color = valueColor, fontSize = 13.sp, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TradeSafetyWarningBanner(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(WhaleGold.copy(alpha = 0.14f))
            .border(1.dp, WhaleGold.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(10.dp)
            .testTag("trade_presign_warning_box"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(18.dp))
        Text(text = text, color = TextPrimary, fontSize = 12.sp, lineHeight = 16.sp)
    }
}
