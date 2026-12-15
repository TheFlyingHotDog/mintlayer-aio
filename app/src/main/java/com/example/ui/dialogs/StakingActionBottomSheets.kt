package com.example.ui.dialogs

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Savings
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.ui.components.AccidentalTapGuardDefaults
import com.example.ui.components.HoldToConfirmButton
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.SecureScreenEffect
import com.example.ui.components.rememberSensitiveDialogSecurePolicy
import com.example.ui.components.rememberDebouncedAction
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
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PreparedStakingTransactionPlan
import com.example.wallet.PreparedVaultDecryptCipher
import com.example.wallet.StakingActionKind
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.WalletDelegationPosition
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.util.Locale
import javax.crypto.Cipher

private val DEFAULT_ML_FEE_RATE_ATOMS_PER_KB = BigInteger("100000000000")
private val ML_ATOMS_SCALE_BD = BigDecimal.TEN.pow(11)

/**
 * Exact BigInteger fee-safe ML amount calculation (P2-14): computes a dynamic UTXO-count-aware
 * fee reserve in atoms, subtracts from [spendableMlAtoms], applies the exact rational fraction
 * (`fractionNumerator / fractionDenominator`), and formats with `RoundingMode.DOWN` so the
 * resulting decimal string NEVER rounds up above spendable balance minus fee.
 */
internal fun computeFeeSafeMlAmountText(
    spendableMlAtoms: BigInteger,
    spendableCoinUtxoCount: Int,
    fractionNumerator: Long = 1L,
    fractionDenominator: Long = 1L,
    feeRateAtomsPerKb: BigInteger = DEFAULT_ML_FEE_RATE_ATOMS_PER_KB
): String {
    if (spendableMlAtoms <= BigInteger.ZERO || fractionNumerator <= 0L || fractionDenominator <= 0L) {
        return "0"
    }
    val utxoCount = spendableCoinUtxoCount.coerceAtLeast(1)
    val estBytes = 220L + utxoCount.toLong() * 115L + 96L
    val feeReserveAtoms = MintlayerTransactionBuilder.computeFeeAtoms(
        estimatedBytes = estBytes,
        feeRateAtomsPerKb = feeRateAtomsPerKb
    )
    val safeSpendableAtoms = (spendableMlAtoms - feeReserveAtoms).max(BigInteger.ZERO)
    if (safeSpendableAtoms <= BigInteger.ZERO) return "0"
    val targetAtoms = safeSpendableAtoms
        .multiply(BigInteger.valueOf(fractionNumerator))
        .divide(BigInteger.valueOf(fractionDenominator))
    if (targetAtoms <= BigInteger.ZERO) return "0"
    return BigDecimal(targetAtoms)
        .divide(ML_ATOMS_SCALE_BD, 11, RoundingMode.DOWN)
        .stripTrailingZeros()
        .toPlainString()
}

sealed class ActiveStakingSheetRequest {
    data class CreateDelegation(val pool: StakingPoolLeaderboardEntry) : ActiveStakingSheetRequest()
    data class DelegateStake(
        val delegation: WalletDelegationPosition,
        val pool: StakingPoolLeaderboardEntry?
    ) : ActiveStakingSheetRequest()
    data class WithdrawDelegation(
        val delegation: WalletDelegationPosition,
        val pool: StakingPoolLeaderboardEntry?
    ) : ActiveStakingSheetRequest()
}

/**
 * Unified, mobile-first Staking Action & Pre-Sign Safety Bottom Sheet supporting all 3
 * Mintlayer delegation lifecycle flows (`CreateDelegation`, `DelegateStaking`, `WithdrawFromDelegation`)
 * with human-readable confirmation, maturity-lock warning, and BiometricPrompt signing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StakingActionBottomSheet(
    request: ActiveStakingSheetRequest,
    snapshot: NonCustodialWalletSnapshot,
    spotPriceUsd: Double,
    hideBalances: Boolean = false,
    onDismiss: () -> Unit,
    onPrepareCreateDelegation: (
        poolId: String,
        poolName: String,
        ownerAddress: String,
        onResult: (Result<PreparedStakingTransactionPlan>) -> Unit
    ) -> Unit,
    onPrepareDelegateStaking: (
        delegationId: String,
        poolId: String,
        poolName: String,
        amountAtoms: BigInteger,
        onResult: (Result<PreparedStakingTransactionPlan>) -> Unit
    ) -> Unit,
    onPrepareWithdrawDelegation: (
        delegation: WalletDelegationPosition,
        poolName: String,
        amountAtoms: BigInteger,
        recipientAddress: String,
        onResult: (Result<PreparedStakingTransactionPlan>) -> Unit
    ) -> Unit,
    onSignAndBroadcast: (
        plan: PreparedStakingTransactionPlan,
        onResult: (Result<TransactionDetailRecord>) -> Unit
    ) -> Unit,
    onInspectBroadcastTx: (TransactionDetailRecord) -> Unit,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onSignAndBroadcastWithCipher: (
        (
            plan: PreparedStakingTransactionPlan,
            unlockedCipher: Cipher?,
            onResult: (Result<TransactionDetailRecord>) -> Unit
        ) -> Unit
    )? = null
) {
    val context = LocalContext.current

    val defaultReceiveAddr = snapshot.nextUnusedReceiveAddress.ifBlank { snapshot.primaryReceiveAddress }
    var ownerOrRecipientInput by remember(request) { mutableStateOf(defaultReceiveAddr) }
    var amountInput by remember(request) { mutableStateOf("") }
    var isWorking by remember(request) { mutableStateOf(false) }
    var errorMsg by remember(request) { mutableStateOf<String?>(null) }
    var preparedPlan by remember(request) { mutableStateOf<PreparedStakingTransactionPlan?>(null) }
    var broadcastRecord by remember(request) { mutableStateOf<TransactionDetailRecord?>(null) }

    BackHandler { if (!isWorking) onDismiss() }
    SecureScreenEffect(enabled = true)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !isWorking || target != SheetValue.Hidden }
    )

    LaunchedEffect(defaultReceiveAddr) {
        if (defaultReceiveAddr.isNotBlank() && ownerOrRecipientInput.isBlank()) {
            ownerOrRecipientInput = defaultReceiveAddr
        }
    }

    val accentColor = when (request) {
        is ActiveStakingSheetRequest.CreateDelegation -> NeonCyan
        is ActiveStakingSheetRequest.DelegateStake -> MintlayerGreen
        is ActiveStakingSheetRequest.WithdrawDelegation -> WhaleGold
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isWorking) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            securePolicy = rememberSensitiveDialogSecurePolicy(),
            shouldDismissOnBackPress = !isWorking
        ),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("staking_action_bottom_sheet")
    ) {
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = if (request is ActiveStakingSheetRequest.WithdrawDelegation) Icons.Default.LockClock else Icons.Default.Savings,
                        contentDescription = null,
                        tint = accentColor
                    )
                    Text(
                        text = when {
                            broadcastRecord != null -> "STAKING TX BROADCAST"
                            preparedPlan != null -> "CONFIRM & SIGN STAKING TX"
                            request is ActiveStakingSheetRequest.CreateDelegation -> "CREATE DELEGATION (mdelg1)"
                            request is ActiveStakingSheetRequest.DelegateStake -> "STAKE / TOP-UP ML"
                            else -> "WITHDRAW / UNBOND ML"
                        },
                        color = accentColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp
                    )
                }
                IconButton(
                    enabled = !isWorking,
                    onClick = { if (!isWorking) onDismiss() },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            when {
                // Step 3: Broadcast complete
                broadcastRecord != null -> {
                    val rec = broadcastRecord!!
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MintlayerGreen.copy(alpha = 0.14f))
                            .border(1.dp, MintlayerGreen, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = MintlayerGreen)
                            Text("Accepted into Mintlayer Mempool", color = MintlayerGreen, fontWeight = FontWeight.Black, fontSize = 15.sp)
                        }
                        Text("TX ID: ${rec.txId}", color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp, softWrap = true)
                        rec.stakingMeta?.delegationId?.takeIf { it.isNotBlank() }?.let { dlgId ->
                            Text("Delegation ID: $dlgId", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp, softWrap = true)
                        }
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onInspectBroadcastTx(rec)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("VIEW IN TRANSACTION DETAIL", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                    }
                }

                // Step 2: Human-Readable Pre-Sign Safety Confirmation Sheet
                preparedPlan != null -> {
                    val plan = preparedPlan!!
                    val isSignArmed = rememberTransitionArmGuard(
                        stepKey = plan,
                        cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
                    )
                    val needsMaturityAck = plan.actionKind == StakingActionKind.WITHDRAW_FROM_DELEGATION &&
                        plan.maturityLockBlocks > 0L
                    var maturityAck by remember(plan) { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, accentColor.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .padding(12.dp)
                            .testTag("staking_presign_safety_card"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "PRE-SIGN SAFETY REVIEW • ${plan.actionKind.shortBadge}",
                            color = accentColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        StakingConfirmLine("ACTION", plan.actionKind.title, TextPrimary)
                        StakingConfirmLine("STAKING POOL", "${plan.poolName}\n${plan.poolId}", NeonCyan)
                        if (plan.delegationId.isNotBlank()) {
                            StakingConfirmLine(
                                label = if (plan.actionKind == StakingActionKind.CREATE_DELEGATION) "NEW DELEGATION ID" else "TARGET DELEGATION ID",
                                value = plan.delegationId,
                                color = MintlayerGreen
                            )
                        }
                        if (plan.amountAtoms > BigInteger.ZERO) {
                            val usd = plan.amountMl * spotPriceUsd.coerceAtLeast(0.0)
                            val usdPart = if (spotPriceUsd > 0.0) " (≈ $${String.format(Locale.US, "%,.2f", usd)})" else ""
                            StakingConfirmLine(
                                label = if (plan.actionKind == StakingActionKind.WITHDRAW_FROM_DELEGATION) "WITHDRAW AMOUNT" else "STAKE AMOUNT",
                                value = "${String.format(Locale.US, "%,.6f", plan.amountMl)} ML$usdPart",
                                color = MintlayerGreen
                            )
                        }
                        StakingConfirmLine(
                            label = "NETWORK FEE",
                            value = "${String.format(Locale.US, "%.6f", plan.feeMl)} ML (${plan.estimatedSizeBytes} B)",
                            color = WhaleGold
                        )
                        if (plan.actionKind == StakingActionKind.WITHDRAW_FROM_DELEGATION) {
                            StakingConfirmLine(
                                label = "NET RECEIVED (AFTER FEE)",
                                value = "${String.format(Locale.US, "%,.6f", plan.netOutputMl)} ML → ${plan.ownerOrRecipientAddress}",
                                color = TextPrimary
                            )
                        } else {
                            StakingConfirmLine(
                                label = if (plan.actionKind == StakingActionKind.CREATE_DELEGATION) "REWARD / WITHDRAW OWNER" else "ML CHANGE ADDRESS",
                                value = plan.ownerOrRecipientAddress,
                                color = TextSecondary
                            )
                        }
                    }

                    // Mandatory Maturity-Lock Warning Banner for Withdrawals
                    if (plan.actionKind == StakingActionKind.WITHDRAW_FROM_DELEGATION && plan.maturityLockBlocks > 0L) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(WhaleGold.copy(alpha = 0.16f))
                                .border(1.dp, WhaleGold, RoundedCornerShape(10.dp))
                                .padding(10.dp)
                                .testTag("staking_withdraw_maturity_warning")
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(20.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "LOCK PERIOD: ${String.format(Locale.US, "%,d", plan.maturityLockBlocks)} BLOCKS (~${String.format(Locale.US, "%.1f", plan.estimatedMaturityDays)} DAYS)",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "Withdrawn ML stays locked for ~${String.format(Locale.US, "%.0f", plan.estimatedMaturityHours)} hours (${String.format(Locale.US, "%.1f", plan.estimatedMaturityDays)} days) before becoming spendable automatically.",
                                    color = TextPrimary,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ObsidianBackground)
                                .border(
                                    1.dp,
                                    if (maturityAck) WhaleGold else BorderSubtle,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable(enabled = !isWorking) { maturityAck = !maturityAck }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Checkbox(
                                checked = maturityAck,
                                onCheckedChange = { if (!isWorking) maturityAck = it },
                                enabled = !isWorking,
                                colors = CheckboxDefaults.colors(
                                    checkedColor = WhaleGold,
                                    uncheckedColor = TextSecondary,
                                    checkmarkColor = ObsidianBackground
                                ),
                                modifier = Modifier.testTag("staking_withdraw_maturity_ack_checkbox")
                            )
                            Text(
                                text = "I understand withdrawn ML is locked for ~${String.format(Locale.US, "%.1f", plan.estimatedMaturityDays)} days (${String.format(Locale.US, "%,d", plan.maturityLockBlocks)} blocks).",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    errorMsg?.let { Text(it, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold) }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            enabled = !isWorking,
                            onClick = { preparedPlan = null; errorMsg = null },
                            modifier = Modifier.weight(0.9f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("BACK", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                        }
                        HoldToConfirmButton(
                            text = "HOLD TO SIGN & BROADCAST",
                            holdingText = "KEEP HOLDING TO SIGN…",
                            armingText = "REVIEW STAKING TX…",
                            busyText = "SIGNING STAKING TX…",
                            holdDurationMs = AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS,
                            enabled = !isWorking && (!needsMaturityAck || maturityAck),
                            armed = isSignArmed,
                            isBusy = isWorking,
                            containerColor = accentColor,
                            contentColor = when (accentColor) {
                                MintlayerGreen -> OnAccentSecondary
                                WhaleGold -> OnAccentWarning
                                else -> OnAccentPrimary
                            },
                            leadingIcon = Icons.Default.Fingerprint,
                            modifier = Modifier.weight(1.7f).testTag("staking_biometric_sign_btn"),
                            onConfirmed = {
                                if (isWorking || (needsMaturityAck && !maturityAck)) return@HoldToConfirmButton
                                // P1-20: Lock button BEFORE launching biometric/PIN prompt to prevent double-tap race.
                                isWorking = true
                                errorMsg = null
                                InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                    context = context,
                                    title = "Authorize ${plan.actionKind.shortBadge}",
                                    subtitle = "Sign Mintlayer staking tx (Fee ${String.format(Locale.US, "%.5f", plan.feeMl)} ML)",
                                    requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                    prepareDecryptCipher = {
                                        onPrepareDecryptCipher?.invoke()
                                            ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                    },
                                    onSuccess = { unlockedCipher ->
                                        val handleResult: (Result<TransactionDetailRecord>) -> Unit = { res ->
                                            isWorking = false
                                            res.onSuccess { rec -> broadcastRecord = rec }
                                                .onFailure { e -> errorMsg = e.message ?: "Staking broadcast failed." }
                                        }
                                        if (onSignAndBroadcastWithCipher != null) {
                                            onSignAndBroadcastWithCipher(plan, unlockedCipher, handleResult)
                                        } else {
                                            onSignAndBroadcast(plan, handleResult)
                                        }
                                    },
                                    onError = { err ->
                                        isWorking = false
                                        errorMsg = err
                                    }
                                )
                            }
                        )
                    }
                }

                // Step 1: Parameter Entry Form
                else -> {
                    when (request) {
                        is ActiveStakingSheetRequest.CreateDelegation -> {
                            val pool = request.pool
                            PoolTelemetryMiniCard(pool)
                            Text(
                                text = "Creating a delegation registers a new mdelg1... account linked to this pool and your derived mtc1... withdrawal key. Once confirmed in 1 block (~2 min), stake ML into it.",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                            OutlinedTextField(
                                value = ownerOrRecipientInput,
                                onValueChange = { ownerOrRecipientInput = it; errorMsg = null },
                                enabled = !isWorking,
                                label = { Text("Reward & Withdrawal Address (mtc1...)", color = TextSecondary) },
                                singleLine = true,
                                textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
                                colors = stakingFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("staking_owner_address_input")
                            )
                            errorMsg?.let { Text(it, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                            val debouncedPrepareCreate = rememberDebouncedAction {
                                if (isWorking) return@rememberDebouncedAction
                                errorMsg = null
                                isWorking = true
                                onPrepareCreateDelegation(pool.poolId, pool.poolName, ownerOrRecipientInput.trim()) { res ->
                                    isWorking = false
                                    res.onSuccess { preparedPlan = it }
                                        .onFailure { errorMsg = it.message ?: "Unable to prepare CreateDelegation." }
                                }
                            }
                            Button(
                                enabled = !isWorking,
                                onClick = debouncedPrepareCreate,
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp).testTag("staking_prepare_btn")
                            ) {
                                if (isWorking) CircularProgressIndicator(color = OnAccentPrimary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                else Text("ESTIMATE FEE & REVIEW", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                            }
                        }

                        is ActiveStakingSheetRequest.DelegateStake -> {
                            request.pool?.let { PoolTelemetryMiniCard(it) }
                            Text(
                                text = "Delegation: ${request.delegation.delegationId}\nSpendable ML: ${if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.4f", snapshot.spendableMl)} ML"}",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                            OutlinedTextField(
                                value = amountInput,
                                onValueChange = { amountInput = it; errorMsg = null },
                                enabled = !isWorking,
                                label = { Text("ML Amount to Stake", color = TextSecondary) },
                                singleLine = true,
                                textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 15.sp),
                                colors = stakingFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("staking_amount_input")
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val coinUtxoCount = snapshot.spendableUtxos.count { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }.coerceAtLeast(1)
                                listOf(
                                    Triple("25%", 1L, 4L),
                                    Triple("50%", 1L, 2L),
                                    Triple("MAX (FEE SAFE)", 1L, 1L)
                                ).forEach { (lbl, num, den) ->
                                    Surface(
                                        color = SurfaceElevated,
                                        shape = RoundedCornerShape(7.dp),
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier.defaultMinSize(minHeight = 40.dp).clickable(enabled = !isWorking) {
                                            amountInput = computeFeeSafeMlAmountText(
                                                spendableMlAtoms = snapshot.spendableMlAtoms,
                                                spendableCoinUtxoCount = coinUtxoCount,
                                                fractionNumerator = num,
                                                fractionDenominator = den
                                            )
                                            errorMsg = null
                                        }
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                            Text(lbl, color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            errorMsg?.let { Text(it, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                            val prepareStakeGate = rememberTapDebounceGate()
                            Button(
                                enabled = !isWorking && amountInput.isNotBlank(),
                                onClick = {
                                    if (isWorking) return@Button
                                    errorMsg = null
                                    val atoms = MintlayerTransactionBuilder.parseStrictMlToAtoms(amountInput).getOrElse { err ->
                                        errorMsg = err.message ?: "Enter a valid ML amount to delegate."
                                        return@Button
                                    }
                                    if (atoms <= BigInteger.ZERO) {
                                        errorMsg = "Enter a valid ML amount greater than 0."
                                        return@Button
                                    }
                                    if (!prepareStakeGate.tryConsume()) return@Button
                                    isWorking = true
                                    onPrepareDelegateStaking(
                                        request.delegation.delegationId,
                                        request.delegation.poolId,
                                        request.pool?.poolName ?: request.delegation.poolId.take(14),
                                        atoms
                                    ) { res ->
                                        isWorking = false
                                        res.onSuccess { preparedPlan = it }
                                            .onFailure { errorMsg = it.message ?: "Unable to prepare DelegateStaking." }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp).testTag("staking_prepare_btn")
                            ) {
                                if (isWorking) CircularProgressIndicator(color = OnAccentSecondary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                else Text("ESTIMATE FEE & REVIEW STAKE", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                            }
                        }

                        is ActiveStakingSheetRequest.WithdrawDelegation -> {
                            request.pool?.let { PoolTelemetryMiniCard(it) }
                            Text(
                                text = "Delegation: ${request.delegation.delegationId}\nStaked Balance: ${if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.4f", request.delegation.balanceMl)} ML"}",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                            OutlinedTextField(
                                value = amountInput,
                                onValueChange = { amountInput = it; errorMsg = null },
                                enabled = !isWorking,
                                label = { Text("ML Amount to Withdraw / Unbond", color = TextSecondary) },
                                singleLine = true,
                                textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 15.sp),
                                colors = stakingFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("staking_amount_input")
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("25%" to 4L, "50%" to 2L, "MAX (100%)" to 1L).forEach { (lbl, divisor) ->
                                    Surface(
                                        color = SurfaceElevated,
                                        shape = RoundedCornerShape(7.dp),
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier.defaultMinSize(minHeight = 40.dp).clickable(enabled = !isWorking) {
                                            val exactAtoms = request.delegation.balanceAtoms.divide(BigInteger.valueOf(divisor))
                                            amountInput = com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(exactAtoms, 11)
                                            errorMsg = null
                                        }
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                            Text(lbl, color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = ownerOrRecipientInput,
                                onValueChange = { ownerOrRecipientInput = it; errorMsg = null },
                                enabled = !isWorking,
                                label = { Text("Destination Address (mtc1...)", color = TextSecondary) },
                                singleLine = true,
                                textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
                                colors = stakingFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("staking_recipient_address_input")
                            )
                            Text(
                                text = "Note: Withdrawn ML enters a consensus ~7,200-block (~10-day) LockThenTransfer maturity lock before becoming spendable.",
                                color = WhaleGold,
                                fontSize = 12.sp
                            )
                            errorMsg?.let { Text(it, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                            val prepareWithdrawGate = rememberTapDebounceGate()
                            Button(
                                enabled = !isWorking && amountInput.isNotBlank(),
                                onClick = {
                                    if (isWorking) return@Button
                                    errorMsg = null
                                    val atoms = MintlayerTransactionBuilder.parseStrictMlToAtoms(amountInput).getOrElse { err ->
                                        errorMsg = err.message ?: "Enter a valid ML withdrawal amount."
                                        return@Button
                                    }
                                    if (atoms <= BigInteger.ZERO) {
                                        errorMsg = "Enter a valid ML withdrawal amount greater than 0."
                                        return@Button
                                    }
                                    if (!prepareWithdrawGate.tryConsume()) return@Button
                                    isWorking = true
                                    onPrepareWithdrawDelegation(
                                        request.delegation,
                                        request.pool?.poolName ?: request.delegation.poolId.take(14),
                                        atoms,
                                        ownerOrRecipientInput.trim()
                                    ) { res ->
                                        isWorking = false
                                        res.onSuccess { preparedPlan = it }
                                            .onFailure { errorMsg = it.message ?: "Unable to prepare withdrawal." }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = WhaleGold, contentColor = OnAccentWarning),
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp).testTag("staking_prepare_btn")
                            ) {
                                if (isWorking) CircularProgressIndicator(color = OnAccentWarning, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                else Text("REVIEW MATURITY LOCK & FEE", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PoolTelemetryMiniCard(pool: StakingPoolLeaderboardEntry) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBackground)
            .border(1.dp, if (pool.isDecommissioned) FieryRed else BorderSubtle, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = pool.poolName,
            color = TextPrimary,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp
        )
        Text(
            text = if (pool.isDecommissioned) {
                "DECOMMISSIONED • 0.00% APY — Withdraw & redelegate"
            } else {
                "Net APY: ${String.format(Locale.US, "%.2f%%", pool.effectiveApyPercent)} • Margin: ${String.format(Locale.US, "%.1f%%", pool.marginPercent)} • Cost/Blk: ${String.format(Locale.US, "%.0f", pool.costPerBlockMl)} ML"
            },
            color = if (pool.isDecommissioned) FieryRed else MintlayerGreen,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun StakingConfirmLine(label: String, value: String, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = TextMuted, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text(value, color = color, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp, softWrap = true)
    }
}

@Composable
private fun stakingFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = BorderSubtle,
    focusedContainerColor = ObsidianBackground,
    unfocusedContainerColor = ObsidianBackground,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)
