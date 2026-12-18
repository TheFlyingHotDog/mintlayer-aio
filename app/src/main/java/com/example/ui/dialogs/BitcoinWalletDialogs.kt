package com.example.ui.dialogs

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.AccidentalTapGuardDefaults
import com.example.ui.components.HoldToConfirmButton
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.SecretInputSecurityScope
import com.example.ui.components.SecretScreenLifecycleEffect
import com.example.ui.components.copySensitiveToClipboard
import com.example.ui.components.rememberTapDebounceGate
import com.example.ui.components.rememberTransitionArmGuard
import com.example.ui.theme.BitcoinOnOrangeInk
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.BroadcastBitcoinOutcome
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.PreparedBitcoinSendPlan
import com.example.wallet.PreparedVaultDecryptCipher
import com.example.wallet.TransactionDetailRecord
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val BitcoinOrange = Color(0xFFF7931A)

private fun renderBtcQrBitmap(content: String, sizePx: Int = 520): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            bmp.setPixel(x, y, if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
    bmp
}.getOrNull()

/**
 * Mojito-aligned Bitcoin Receive Sheet defaulting to Native SegWit (`bc1q...`) with an
 * optional toggle for Nested SegWit (`3...`):
 *  - Primary default: Native SegWit (`m/84'/0'/0'/0/i`, `bc1q...`)
 *  - Legacy compatibility: Nested SegWit (`m/49'/0'/0'/0/i`, `3...`)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BitcoinReceiveBottomSheet(
    segwitAddress: String,
    segwitPath: String,
    nestedSegwitAddress: String,
    nestedSegwitPath: String,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedType by remember { mutableStateOf(BitcoinAddressType.NATIVE_SEGWIT_BIP84) }

    val activeAddress = if (selectedType == BitcoinAddressType.NATIVE_SEGWIT_BIP84) segwitAddress else nestedSegwitAddress
    val activePath = if (selectedType == BitcoinAddressType.NATIVE_SEGWIT_BIP84) segwitPath else nestedSegwitPath
    val qrState by produceState<Pair<String, Bitmap?>?>(
        initialValue = null,
        key1 = activeAddress
    ) {
        value = if (activeAddress.isBlank()) {
            activeAddress to null
        } else {
            val bmp = withContext(Dispatchers.Default) {
                renderBtcQrBitmap("bitcoin:$activeAddress")
            }
            activeAddress to bmp
        }
    }
    val isQrLoading = activeAddress.isNotBlank() && qrState?.first != activeAddress
    val qrBitmap = if (qrState?.first == activeAddress) qrState?.second else null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("btc_receive_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.CurrencyBitcoin, contentDescription = null, tint = BitcoinOrange, modifier = Modifier.size(22.dp))
                    Text(
                        text = "RECEIVE BITCOIN (BTC)",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            // Native SegWit (bc1q) vs Nested SegWit (3...) toggle
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                BitcoinAddressType.entries.forEach { type ->
                    val active = selectedType == type
                    Surface(
                        color = if (active) BitcoinOrange.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (active) BitcoinOrange else BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable { selectedType = type }
                            .testTag("btc_recv_type_${type.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                            Text(
                                text = type.shortBadge,
                                color = if (active) BitcoinOrange else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            if (isQrLoading) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(234.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SurfaceElevated)
                        .testTag("btc_receive_qr_loading")
                ) {
                    CircularProgressIndicator(color = BitcoinOrange)
                }
            } else if (qrBitmap != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .padding(12.dp)
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Bitcoin Receive QR Code",
                        modifier = Modifier.size(210.dp)
                    )
                }
            }

            Surface(
                color = ObsidianBackground,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, (if (activeAddress.isBlank()) FieryRed else BitcoinOrange).copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${selectedType.displayLabel} • $activePath",
                        color = BitcoinOrange,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = activeAddress.ifBlank { "Bitcoin wallet not yet activated for this vault." },
                        color = if (activeAddress.isBlank()) FieryRed else TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.testTag("btc_receive_address_text")
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    enabled = activeAddress.isNotBlank(),
                    onClick = {
                        if (activeAddress.isBlank()) return@Button
                        val copied = com.example.ui.components.copyPlainTextToClipboardSafe(
                            context,
                            "Bitcoin Address",
                            activeAddress
                        )
                        Toast.makeText(
                            context,
                            if (copied) "Copied ${selectedType.shortBadge} address" else "Unable to copy address",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BitcoinOrange, contentColor = BitcoinOnOrangeInk),
                    modifier = Modifier
                        .weight(1.2f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("btc_copy_address_btn")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("COPY ADDRESS", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                }
                OutlinedButton(
                    enabled = activeAddress.isNotBlank(),
                    onClick = {
                        if (activeAddress.isBlank()) return@OutlinedButton
                        runCatching {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, activeAddress)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Bitcoin Address"))
                        }
                    },
                    border = BorderStroke(1.dp, if (activeAddress.isNotBlank()) BitcoinOrange else BorderSubtle),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("btc_share_address_btn")
                ) {
                    Icon(
                        Icons.Default.Share,
                        contentDescription = null,
                        tint = if (activeAddress.isNotBlank()) BitcoinOrange else TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "SHARE",
                        color = if (activeAddress.isNotBlank()) BitcoinOrange else TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

/**
 * Native Bitcoin Send Sheet with `bc1q`/`bc1p` validation, live Mempool.space `sat/vB`
 * fee tier selector, human-readable Pre-Sign Safety confirmation, and BiometricPrompt signing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BitcoinSendBottomSheet(
    snapshot: BitcoinWalletSnapshot,
    hideBalances: Boolean = false,
    onDismiss: () -> Unit,
    onPrepareSend: (
        recipient: String,
        amountSats: Long,
        feeRateSatPerVb: Int,
        onResult: (Result<PreparedBitcoinSendPlan>) -> Unit
    ) -> Unit,
    onSignAndBroadcast: (
        plan: PreparedBitcoinSendPlan,
        onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
    ) -> Unit,
    onInspectBroadcastTx: (TransactionDetailRecord) -> Unit,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onSignAndBroadcastWithCipher: (
        (
            plan: PreparedBitcoinSendPlan,
            unlockedCipher: Cipher?,
            onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
        ) -> Unit
    )? = null,
    onPrepareSendWithOverride: (
        (
            recipient: String,
            amountSats: Long,
            feeRateSatPerVb: Int,
            allowHighFeeOverride: Boolean,
            onResult: (Result<PreparedBitcoinSendPlan>) -> Unit
        ) -> Unit
    )? = null,
    onPrepareSendMax: (
        (
            recipient: String,
            feeRateSatPerVb: Int,
            allowHighFeeOverride: Boolean,
            onResult: (Result<PreparedBitcoinSendPlan>) -> Unit
        ) -> Unit
    )? = null
) {
    val context = LocalContext.current
    val fees = snapshot.recommendedFees

    var recipientInput by remember { mutableStateOf("") }
    var amountBtcInput by remember { mutableStateOf("") }
    var selectedFeeRate by remember { mutableIntStateOf(fees.halfHourFeeSatPerVb) }
    var selectedFeeTierKey by remember { mutableStateOf("medium") }
    var isCustomFeeMode by remember { mutableStateOf(false) }
    var hasUserEditedCustomFee by remember { mutableStateOf(false) }
    var customFeeInput by remember { mutableStateOf(fees.halfHourFeeSatPerVb.toString()) }
    var isWorking by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pendingHighFeeOverrideRequest by remember { mutableStateOf<Triple<String, Long, Int>?>(null) }
    var highFeeOverrideReason by remember { mutableStateOf<String?>(null) }
    var preparedPlan by remember { mutableStateOf<PreparedBitcoinSendPlan?>(null) }
    var broadcastOutcome by remember { mutableStateOf<BroadcastBitcoinOutcome?>(null) }

    LaunchedEffect(fees, selectedFeeTierKey, isCustomFeeMode) {
        if (!isCustomFeeMode) {
            val tierRate = when (selectedFeeTierKey) {
                "slow" -> fees.hourFeeSatPerVb
                "fast" -> fees.fastestFeeSatPerVb
                else -> fees.halfHourFeeSatPerVb
            }
            selectedFeeRate = tierRate
            if (!hasUserEditedCustomFee) {
                customFeeInput = tierRate.toString()
            }
        }
    }

    BackHandler { if (!isWorking) onDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !isWorking || target != SheetValue.Hidden }
    )

    ModalBottomSheet(
        onDismissRequest = { if (!isWorking) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !isWorking
        ),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("btc_send_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = BitcoinOrange, modifier = Modifier.size(20.dp))
                    Text(
                        text = "SEND BITCOIN (BTC)",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )
                }
                IconButton(enabled = !isWorking, onClick = { if (!isWorking) onDismiss() }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            if (broadcastOutcome != null) {
                val out = broadcastOutcome!!
                Surface(
                    color = ObsidianBackground,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MintlayerGreen),
                    modifier = Modifier.fillMaxWidth().testTag("btc_send_success_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = MintlayerGreen, modifier = Modifier.size(22.dp))
                            Text("BROADCAST TO BITCOIN MEMPOOL", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 14.sp)
                        }
                        Text("TXID: ${out.txid}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp)
                        Button(
                            onClick = {
                                onDismiss()
                                onInspectBroadcastTx(out.optimisticRecord)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("VIEW TX DETAILS", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                        }
                    }
                }
            } else if (preparedPlan != null) {
                val plan = preparedPlan!!
                val isSignArmed = rememberTransitionArmGuard(
                    stepKey = plan,
                    cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
                )
                val isHighFee = plan.highFeeWarning != null ||
                    plan.feeRateSatPerVb > 100 ||
                    (plan.amountSats > 0L && plan.feeSats * 20L >= plan.amountSats)
                Surface(
                    color = ObsidianBackground,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BitcoinOrange),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btc_send_presign_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("PRE-SIGN BITCOIN CONFIRMATION", color = BitcoinOrange, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 14.sp)
                        Text("Recipient: ${plan.recipientAddress}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp)
                        Text(
                            text = "Amount: ${BitcoinWalletSyncAndTxEngine.formatBtc(plan.amountSats)} BTC (${String.format(Locale.US, "%,d", plan.amountSats)} sats)",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Network Fee: ${String.format(Locale.US, "%,d", plan.feeSats)} sats (${plan.feeRateSatPerVb} sat/vB • ~${plan.estimatedVsizeBytes} vB)",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 12.sp
                        )
                        Text(
                            text = if (plan.changeSats > 0L) {
                                "Inputs: ${plan.selectedInputs.size} UTXO(s) • Change: ${BitcoinWalletSyncAndTxEngine.formatBtc(plan.changeSats)} BTC (${String.format(Locale.US, "%,d", plan.changeSats)} sats) → ${plan.changeAddress}"
                            } else {
                                "Inputs: ${plan.selectedInputs.size} UTXO(s) • Change: 0 BTC"
                            },
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 12.sp
                        )
                        if (isHighFee) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(FieryRed.copy(alpha = 0.14f))
                                    .border(1.dp, FieryRed, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                                    .testTag("btc_send_high_fee_warning")
                            ) {
                                Text(
                                    text = plan.highFeeWarning
                                        ?: "HIGH FEE WARNING: Fee is ${plan.feeRateSatPerVb} sat/vB (${String.format(Locale.US, "%,d", plan.feeSats)} sats). Double-check the fee rate before holding to sign.",
                                    color = FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }

                errorMsg?.let { Text(it, color = FieryRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !isWorking,
                        onClick = { preparedPlan = null; errorMsg = null },
                        modifier = Modifier.weight(0.9f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("EDIT", fontFamily = RobotoMonoFontFamily, color = TextPrimary)
                    }
                    HoldToConfirmButton(
                        text = "HOLD TO SIGN & SEND BTC",
                        holdingText = "KEEP HOLDING TO SEND BTC…",
                        armingText = "REVIEW BTC DETAILS…",
                        busyText = "SIGNING BTC…",
                        holdDurationMs = AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS,
                        enabled = !isWorking,
                        armed = isSignArmed,
                        isBusy = isWorking,
                        containerColor = BitcoinOrange,
                        contentColor = BitcoinOnOrangeInk,
                        leadingIcon = Icons.Default.Fingerprint,
                        modifier = Modifier.weight(1.7f).testTag("btc_send_confirm_sign_btn"),
                        onConfirmed = {
                            if (isWorking) return@HoldToConfirmButton
                            // P1-20: Lock button BEFORE launching biometric/PIN prompt to block double-tap race.
                            isWorking = true
                            errorMsg = null
                            InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                context = context,
                                title = "Sign Bitcoin Transaction",
                                subtitle = "Send ${BitcoinWalletSyncAndTxEngine.formatBtc(plan.amountSats)} BTC",
                                requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                prepareDecryptCipher = {
                                    onPrepareDecryptCipher?.invoke()
                                        ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                },
                                onSuccess = { unlockedCipher ->
                                    val handleResult: (Result<BroadcastBitcoinOutcome>) -> Unit = { res ->
                                        isWorking = false
                                        res.onSuccess { broadcastOutcome = it }
                                            .onFailure { errorMsg = it.message ?: "BTC broadcast failed." }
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
            } else {
                Text(
                    text = if (hideBalances) {
                        "Available: ••••• BTC (•••• sats)"
                    } else {
                        "Available: ${BitcoinWalletSyncAndTxEngine.formatBtc(snapshot.totalSats)} BTC (${String.format(Locale.US, "%,d", snapshot.totalSats)} sats)"
                    },
                    color = BitcoinOrange,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )

                OutlinedTextField(
                    value = recipientInput,
                    onValueChange = {
                        recipientInput = it
                        pendingHighFeeOverrideRequest = null
                        highFeeOverrideReason = null
                    },
                    enabled = !isWorking,
                    label = { Text("Recipient Bitcoin Address (bc1q..., bc1p..., 3..., 1...)", color = TextSecondary, fontSize = 12.sp) },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BitcoinOrange,
                        unfocusedBorderColor = BorderSubtle,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("btc_send_recipient_input")
                )

                val trimmedRecipient = recipientInput.trim()
                if (trimmedRecipient.isNotEmpty()) {
                    val isRecipientValid = BitcoinCryptoEngine.isValidMainnetAddress(trimmedRecipient)
                    val addrKindLabel = when {
                        trimmedRecipient.startsWith("bc1p", ignoreCase = true) -> "Taproot (bc1p)"
                        trimmedRecipient.startsWith("bc1q", ignoreCase = true) -> "Native SegWit (bc1q)"
                        trimmedRecipient.startsWith("3") -> "Nested SegWit (3...)"
                        trimmedRecipient.startsWith("1") -> "Legacy P2PKH (1...)"
                        else -> "Mainnet BTC"
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background((if (isRecipientValid) MintlayerGreen else FieryRed).copy(alpha = 0.14f))
                            .border(1.dp, if (isRecipientValid) MintlayerGreen else FieryRed, RoundedCornerShape(7.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("btc_send_address_validation_badge")
                    ) {
                        Text(
                            text = if (isRecipientValid) "Valid Mainnet $addrKindLabel address ✓" else "Invalid Bitcoin Mainnet address",
                            color = if (isRecipientValid) MintlayerGreen else FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = amountBtcInput,
                        onValueChange = {
                            amountBtcInput = it
                            pendingHighFeeOverrideRequest = null
                            highFeeOverrideReason = null
                        },
                        enabled = !isWorking,
                        label = { Text("Amount (BTC)", color = TextSecondary, fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BitcoinOrange,
                            unfocusedBorderColor = BorderSubtle,
                            focusedContainerColor = ObsidianBackground,
                            unfocusedContainerColor = ObsidianBackground
                        ),
                        modifier = Modifier.weight(1f).testTag("btc_send_amount_input")
                    )
                    OutlinedButton(
                        enabled = !isWorking && snapshot.totalSats > 0L,
                        onClick = {
                            if (isWorking) return@OutlinedButton
                            errorMsg = null
                            pendingHighFeeOverrideRequest = null
                            highFeeOverrideReason = null
                            val cleanRecip = recipientInput.trim()
                            if (!BitcoinCryptoEngine.isValidMainnetAddress(cleanRecip)) {
                                errorMsg = "Enter a valid Bitcoin Mainnet recipient address before calculating MAX."
                                return@OutlinedButton
                            }
                            val effectiveFeeRate = if (isCustomFeeMode) {
                                customFeeInput.trim().toIntOrNull()?.takeIf { it in 1..10_000 } ?: run {
                                    errorMsg = "Enter a valid custom fee rate (1–10,000 sat/vB)."
                                    return@OutlinedButton
                                }
                            } else {
                                selectedFeeRate
                            }
                            isWorking = true
                            val handleMaxResult: (Result<PreparedBitcoinSendPlan>) -> Unit = { res ->
                                isWorking = false
                                res.onSuccess { plan ->
                                    amountBtcInput = BigDecimal.valueOf(plan.amountSats)
                                        .movePointLeft(8)
                                        .stripTrailingZeros()
                                        .toPlainString()
                                }.onFailure { err ->
                                    val msg = err.message ?: "Unable to calculate MAX BTC send."
                                    if (msg.contains("high-fee override", ignoreCase = true) ||
                                        msg.contains("exceeds safety guard", ignoreCase = true)
                                    ) {
                                        // Retry Send-Max calculation with override to populate exact max sats,
                                        // while Prepare will still ask explicit confirmation before signing.
                                        val overrideCb = onPrepareSendMax
                                        if (overrideCb != null) {
                                            isWorking = true
                                            overrideCb(cleanRecip, effectiveFeeRate, true) { ovRes ->
                                                isWorking = false
                                                ovRes.onSuccess { ovPlan ->
                                                    amountBtcInput = BigDecimal.valueOf(ovPlan.amountSats)
                                                        .movePointLeft(8)
                                                        .stripTrailingZeros()
                                                        .toPlainString()
                                                }.onFailure { ovErr ->
                                                    errorMsg = ovErr.message ?: msg
                                                }
                                            }
                                        } else {
                                            errorMsg = msg
                                        }
                                    } else {
                                        errorMsg = msg
                                    }
                                }
                            }
                            val maxProvider = onPrepareSendMax
                            if (maxProvider != null) {
                                maxProvider(cleanRecip, effectiveFeeRate, false, handleMaxResult)
                            } else {
                                val fallbackRes = BitcoinWalletSyncAndTxEngine().prepareBtcSendMax(
                                    snapshot = snapshot,
                                    recipientAddress = cleanRecip,
                                    feeRateSatPerVb = effectiveFeeRate,
                                    allowHighFeeOverride = false
                                )
                                handleMaxResult(fallbackRes)
                            }
                        },
                        border = BorderStroke(1.dp, BitcoinOrange),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("btc_send_max_btn")
                    ) {
                        Text("MAX", color = BitcoinOrange, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                    }
                }

                // Mojito-style Fee Presets: Slow / Medium / Fast + Custom (sat/vB)
                Text("NETWORK FEE (sat/vB)", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (!fees.isLiveEstimate) {
                    Text(
                        text = "Using cached/fallback fee estimates — live Mempool fees unavailable.",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.sp,
                        modifier = Modifier.testTag("btc_fee_cached_notice")
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val presets = listOf(
                        Triple("Slow", fees.hourFeeSatPerVb, "slow"),
                        Triple("Medium", fees.halfHourFeeSatPerVb, "medium"),
                        Triple("Fast", fees.fastestFeeSatPerVb, "fast")
                    )
                    presets.forEach { (label, rate, key) ->
                        val active = !isCustomFeeMode && selectedFeeTierKey == key
                        Surface(
                            color = if (active) BitcoinOrange.copy(alpha = 0.22f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (active) BitcoinOrange else BorderSubtle),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clickable(enabled = !isWorking) {
                                    isCustomFeeMode = false
                                    selectedFeeTierKey = key
                                    selectedFeeRate = rate
                                    customFeeInput = rate.toString()
                                }
                                .testTag("btc_fee_preset_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    text = "$label ($rate sat/vB)",
                                    color = if (active) BitcoinOrange else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    Surface(
                        color = if (isCustomFeeMode) BitcoinOrange.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (isCustomFeeMode) BitcoinOrange else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clickable(enabled = !isWorking) { isCustomFeeMode = true }
                            .testTag("btc_fee_preset_custom")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = "Custom",
                                color = if (isCustomFeeMode) BitcoinOrange else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                if (isCustomFeeMode) {
                    OutlinedTextField(
                        value = customFeeInput,
                        onValueChange = { raw ->
                            hasUserEditedCustomFee = true
                            customFeeInput = raw.filter { it.isDigit() }
                            customFeeInput.toIntOrNull()?.takeIf { it >= 1 }?.let { selectedFeeRate = it }
                        },
                        enabled = !isWorking,
                        label = { Text("Custom Fee Rate (sat/vB)", color = TextSecondary, fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BitcoinOrange,
                            unfocusedBorderColor = BorderSubtle,
                            focusedContainerColor = ObsidianBackground,
                            unfocusedContainerColor = ObsidianBackground
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("btc_fee_custom_input")
                    )
                }

                pendingHighFeeOverrideRequest?.let { (ovRecip, ovSats, ovRate) ->
                    Surface(
                        color = FieryRed.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FieryRed),
                        modifier = Modifier.fillMaxWidth().testTag("btc_send_high_fee_override_card")
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "HIGH-FEE SAFETY GUARD TRIGGERED",
                                color = FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                            Text(
                                text = highFeeOverrideReason ?: "Network fee exceeds 25% of the send amount or 0.01 BTC cap.",
                                color = TextPrimary,
                                fontSize = 11.5.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    enabled = !isWorking,
                                    onClick = {
                                        pendingHighFeeOverrideRequest = null
                                        highFeeOverrideReason = null
                                    },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                                ) {
                                    Text("LOWER FEE", color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Button(
                                    enabled = !isWorking,
                                    onClick = {
                                        if (isWorking) return@Button
                                        isWorking = true
                                        errorMsg = null
                                        val handleOverrideRes: (Result<PreparedBitcoinSendPlan>) -> Unit = { res ->
                                            isWorking = false
                                            res.onSuccess {
                                                pendingHighFeeOverrideRequest = null
                                                highFeeOverrideReason = null
                                                preparedPlan = it
                                            }.onFailure { err ->
                                                errorMsg = err.message ?: "Unable to prepare BTC transaction."
                                            }
                                        }
                                        val overrideProvider = onPrepareSendWithOverride
                                        if (overrideProvider != null) {
                                            overrideProvider(ovRecip, ovSats, ovRate, true, handleOverrideRes)
                                        } else {
                                            handleOverrideRes(
                                                BitcoinWalletSyncAndTxEngine().prepareBtcSend(
                                                    snapshot = snapshot,
                                                    recipientAddress = ovRecip,
                                                    amountSats = ovSats,
                                                    feeRateSatPerVb = ovRate,
                                                    allowHighFeeOverride = true
                                                )
                                            )
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = FieryRed, contentColor = TextPrimary),
                                    modifier = Modifier.weight(1.3f).defaultMinSize(minHeight = 44.dp).testTag("btc_send_confirm_high_fee_override_btn")
                                ) {
                                    Text("CONFIRM HIGH-FEE OVERRIDE", fontFamily = RobotoMonoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    }
                }

                errorMsg?.let { Text(it, color = FieryRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }

                val prepareBtcSendGate = rememberTapDebounceGate()
                Button(
                    enabled = !isWorking,
                    onClick = {
                        if (isWorking) return@Button
                        errorMsg = null
                        pendingHighFeeOverrideRequest = null
                        highFeeOverrideReason = null
                        val sats = MintlayerTransactionBuilder.parseStrictBtcToSats(amountBtcInput).getOrElse { err ->
                            errorMsg = err.message ?: "Enter a valid BTC amount greater than 0 (max 21,000,000 BTC)."
                            return@Button
                        }
                        if (sats <= 0L) {
                            errorMsg = "Enter a valid BTC amount greater than 0 (max 21,000,000 BTC)."
                            return@Button
                        }
                        val effectiveFeeRate = if (isCustomFeeMode) {
                            customFeeInput.trim().toIntOrNull()?.takeIf { it in 1..10_000 } ?: run {
                                errorMsg = "Enter a valid custom fee rate (1–10,000 sat/vB)."
                                return@Button
                            }
                        } else {
                            selectedFeeRate
                        }
                        if (!prepareBtcSendGate.tryConsume()) return@Button
                        isWorking = true
                        val handlePrepareResult: (Result<PreparedBitcoinSendPlan>) -> Unit = { res ->
                            isWorking = false
                            res.onSuccess {
                                pendingHighFeeOverrideRequest = null
                                highFeeOverrideReason = null
                                preparedPlan = it
                            }.onFailure { err ->
                                val msg = err.message ?: "Unable to prepare BTC transaction."
                                if (msg.contains("high-fee override", ignoreCase = true) ||
                                    msg.contains("exceeds safety guard", ignoreCase = true)
                                ) {
                                    pendingHighFeeOverrideRequest = Triple(recipientInput, sats, effectiveFeeRate)
                                    highFeeOverrideReason = msg
                                } else {
                                    errorMsg = msg
                                }
                            }
                        }
                        val overrideProvider = onPrepareSendWithOverride
                        if (overrideProvider != null) {
                            overrideProvider(recipientInput, sats, effectiveFeeRate, false, handlePrepareResult)
                        } else {
                            onPrepareSend(recipientInput, sats, effectiveFeeRate, handlePrepareResult)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BitcoinOrange, contentColor = BitcoinOnOrangeInk),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("btc_send_prepare_btn")
                ) {
                    Text("REVIEW BTC TRANSACTION", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

/**
 * Phase 4 Bitcoin HTLC Leg Sheet: Funds a native Bitcoin P2WSH HTLC (sharing the exact SHA-256
 * secret hash with Mintlayer), Claims a counterparty BTC HTLC by revealing the 32-byte preimage,
 * or Refunds an expired BTC HTLC after `refundCsvBlocks` confirmations.
 */
private data class PendingBtcHtlcSpendReview(
    val isClaim: Boolean,
    val txid: String,
    val vout: Int,
    val amountSats: Long,
    val witnessScriptHex: String,
    val secretPreimageHex: String,
    val csvBlocks: Int,
    val destAddress: String,
    val feeRateSatPerVb: Int
) {
    override fun toString(): String =
        "PendingBtcHtlcSpendReview(isClaim=$isClaim, txid=$txid, vout=$vout, amountSats=$amountSats, secretPreimageHex=<REDACTED>)"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BitcoinHtlcBottomSheet(
    snapshot: BitcoinWalletSnapshot,
    hideBalances: Boolean = false,
    onDismiss: () -> Unit,
    onPrepareFundBtcHtlc: (
        secretHashHex: String,
        counterpartyPubKeyHex: String,
        amountSats: Long,
        refundCsvBlocks: Int,
        feeRateSatPerVb: Int,
        onResult: (Result<PreparedBitcoinSendPlan>) -> Unit
    ) -> Unit,
    onSignAndBroadcastFund: (
        plan: PreparedBitcoinSendPlan,
        onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
    ) -> Unit,
    onSignAndBroadcastClaim: (
        htlcTxid: String,
        vout: Int,
        amountSats: Long,
        witnessScriptHex: String,
        secretPreimageHex: String,
        destAddr: String,
        feeRateSatPerVb: Int,
        onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
    ) -> Unit,
    onSignAndBroadcastRefund: (
        htlcTxid: String,
        vout: Int,
        amountSats: Long,
        witnessScriptHex: String,
        refundCsvBlocks: Int,
        destAddr: String,
        feeRateSatPerVb: Int,
        onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
    ) -> Unit,
    onInspectBroadcastTx: (TransactionDetailRecord) -> Unit,
    onPrepareFundBtcHtlcWithTimelock: (
        (
            secretHashHex: String,
            counterpartyPubKeyHex: String,
            amountSats: Long,
            refundCsvBlocks: Int,
            feeRateSatPerVb: Int,
            mlCounterpartyTimelockBlocks: Long,
            role: HtlcSwapRole,
            onResult: (Result<PreparedBitcoinSendPlan>) -> Unit
        ) -> Unit
    )? = null,
    initialRecoveryRecord: PersistedHtlcSwapRecord? = null,
    initialMode: Int = 0,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onSignAndBroadcastFundWithCipher: (
        (
            plan: PreparedBitcoinSendPlan,
            unlockedCipher: Cipher?,
            onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
        ) -> Unit
    )? = null,
    onSignAndBroadcastClaimWithCipher: (
        (
            htlcTxid: String,
            vout: Int,
            amountSats: Long,
            witnessScriptHex: String,
            secretPreimageHex: String,
            destAddr: String,
            feeRateSatPerVb: Int,
            unlockedCipher: Cipher?,
            onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
        ) -> Unit
    )? = null,
    onSignAndBroadcastRefundWithCipher: (
        (
            htlcTxid: String,
            vout: Int,
            amountSats: Long,
            witnessScriptHex: String,
            refundCsvBlocks: Int,
            destAddr: String,
            feeRateSatPerVb: Int,
            unlockedCipher: Cipher?,
            onResult: (Result<BroadcastBitcoinOutcome>) -> Unit
        ) -> Unit
    )? = null
) {
    val context = LocalContext.current
    val initialAmountBtc = remember(initialRecoveryRecord) {
        val sats = initialRecoveryRecord?.amountBaseUnits?.toLongOrNull() ?: 0L
        if (sats > 0L) {
            BigDecimal.valueOf(sats).movePointLeft(8).stripTrailingZeros().toPlainString()
        } else ""
    }
    var mode by remember(initialRecoveryRecord, initialMode) { mutableIntStateOf(initialMode.coerceIn(0, 2)) } // 0: Fund P2WSH, 1: Claim, 2: Refund
    var secretHashInput by remember(initialRecoveryRecord) { mutableStateOf(initialRecoveryRecord?.secretHashHex.orEmpty()) }
    var counterpartyPubKeyInput by remember(initialRecoveryRecord) { mutableStateOf(initialRecoveryRecord?.spendPubKeyHex.orEmpty()) }
    var amountBtcInput by remember(initialRecoveryRecord) { mutableStateOf(initialAmountBtc) }
    var csvBlocksInput by remember(initialRecoveryRecord) {
        val recCsv = initialRecoveryRecord?.refundCsvBlocks?.takeIf { it > 0 }
        mutableStateOf((recCsv ?: MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS).toString())
    }
    var companionMlTimelockInput by remember(initialRecoveryRecord) {
        val recMl = initialRecoveryRecord?.mlRefundTimelockBlocks?.takeIf { it > 0L }
        mutableStateOf((recMl ?: MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS).toString())
    }
    var htlcRole by remember(initialRecoveryRecord) { mutableStateOf(initialRecoveryRecord?.role ?: HtlcSwapRole.RESPONDER) }
    var htlcTxidInput by remember(initialRecoveryRecord) { mutableStateOf(initialRecoveryRecord?.fundingTxId.orEmpty()) }
    var htlcVoutInput by remember(initialRecoveryRecord) { mutableStateOf((initialRecoveryRecord?.fundingVout ?: 0).toString()) }
    var witnessScriptInput by remember(initialRecoveryRecord) { mutableStateOf(initialRecoveryRecord?.witnessScriptHex.orEmpty()) }
    var preimageInput by remember(initialRecoveryRecord) { mutableStateOf(initialRecoveryRecord?.secretPreimageHex.orEmpty()) }
    var destAddrInput by remember { mutableStateOf(snapshot.nextUnusedSegwitReceiveAddress.ifBlank { snapshot.primarySegwitAddress }) }

    val fees = snapshot.recommendedFees
    var selectedFeeRate by remember { mutableIntStateOf(fees.halfHourFeeSatPerVb) }
    var selectedFeeTierKey by remember { mutableStateOf("medium") }
    var isCustomFeeMode by remember { mutableStateOf(false) }
    var hasUserEditedCustomFee by remember { mutableStateOf(false) }
    var customFeeInput by remember { mutableStateOf(fees.halfHourFeeSatPerVb.toString()) }

    LaunchedEffect(fees, selectedFeeTierKey, isCustomFeeMode) {
        if (!isCustomFeeMode) {
            val tierRate = when (selectedFeeTierKey) {
                "slow" -> fees.hourFeeSatPerVb
                "fast" -> fees.fastestFeeSatPerVb
                else -> fees.halfHourFeeSatPerVb
            }
            selectedFeeRate = tierRate
            if (!hasUserEditedCustomFee) {
                customFeeInput = tierRate.toString()
            }
        }
    }

    var isWorking by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var preparedFundPlan by remember { mutableStateOf<PreparedBitcoinSendPlan?>(null) }
    var pendingSpendReview by remember { mutableStateOf<PendingBtcHtlcSpendReview?>(null) }
    var outcome by remember { mutableStateOf<BroadcastBitcoinOutcome?>(null) }

    BackHandler { if (!isWorking) onDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !isWorking || target != SheetValue.Hidden }
    )

    var pendingClearIfAuthFails by remember { mutableStateOf(false) }
    var screenOffDuringAuth by remember { mutableStateOf(false) }

    LaunchedEffect(isWorking, screenOffDuringAuth) {
        if (!isWorking && screenOffDuringAuth) {
            screenOffDuringAuth = false
            pendingClearIfAuthFails = false
            preimageInput = ""
            pendingSpendReview = null
        }
    }

    SecretScreenLifecycleEffect(
        onPause = {
            preimageInput = ""
            // Preserve in-flight confirmation snapshot ONLY while an active biometric/PIN signing prompt is running (P1-18).
            if (!isWorking && !InAppAuthPromptGuard.isPromptActive()) {
                pendingSpendReview = null
            }
        },
        onStop = {
            preimageInput = ""
            if (isWorking || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearIfAuthFails = true
            } else {
                pendingSpendReview = null
            }
        },
        onScreenOff = {
            preimageInput = ""
            if (isWorking || InAppAuthPromptGuard.isPromptActive()) {
                screenOffDuringAuth = true
            } else {
                pendingSpendReview = null
            }
        }
    )
    DisposableEffect(Unit) {
        onDispose {
            preimageInput = ""
            pendingSpendReview = null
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
        modifier = Modifier.testTag("btc_htlc_bottom_sheet")
    ) {
        SecretInputSecurityScope {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.LockClock, contentDescription = null, tint = BitcoinOrange, modifier = Modifier.size(22.dp))
                    Text("BITCOIN SWAP LEG", color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 15.sp)
                }
                IconButton(enabled = !isWorking, onClick = { if (!isWorking) onDismiss() }) { Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary) }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                    .clickable {
                        val copied = com.example.ui.components.copyPlainTextToClipboardSafe(
                            context,
                            "BTC Swap Public Key",
                            snapshot.primarySegwitPubKeyHex
                        )
                        Toast.makeText(
                            context,
                            if (copied) "Copied BTC Swap Public Key" else "Unable to copy public key",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hideBalances) {
                            "Bitcoin Wallet (bc1q & 3...) • Spendable ••••• BTC"
                        } else {
                            "Bitcoin Wallet (bc1q & 3...) • Spendable ${BitcoinWalletSyncAndTxEngine.formatBtc(snapshot.totalSats)} BTC"
                        },
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.5.sp
                    )
                    Text(
                        text = "Your BTC Swap Key: ${snapshot.primarySegwitPubKeyHex.take(22)}…",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy BTC Swap Key", tint = NeonCyan, modifier = Modifier.size(16.dp))
            }

            val inputsFrozen = isWorking || preparedFundPlan != null || pendingSpendReview != null
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(0 to "FUND P2WSH", 1 to "CLAIM", 2 to "REFUND").forEach { (idx, label) ->
                    val active = mode == idx
                    Surface(
                        color = if (active) BitcoinOrange.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (active) BitcoinOrange else BorderSubtle),
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp).clickable(enabled = !inputsFrozen) {
                            if (!inputsFrozen) {
                                mode = idx
                                preparedFundPlan = null
                                pendingSpendReview = null
                                errorMsg = null
                            }
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                            Text(label, color = if (active) BitcoinOrange else TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }

            if (outcome != null) {
                val res = outcome!!
                Surface(color = ObsidianBackground, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, MintlayerGreen), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("BTC HTLC BROADCAST", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                        Text("TXID: ${res.txid}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                        res.htlcContractSpec?.let { spec ->
                            Text("P2WSH Address: ${spec.p2wshAddress}", color = BitcoinOrange, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                            Text("Witness Script: ${spec.witnessScriptHex}", color = TextMuted, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp)
                            Text(
                                text = "Saved to encrypted HTLC Recovery Vault (retained until confirmed claim/refund).",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.sp
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        val copied = com.example.ui.components.copyPlainTextToClipboardSafe(
                                            context,
                                            "BTC P2WSH Address",
                                            spec.p2wshAddress
                                        )
                                        Toast.makeText(
                                            context,
                                            if (copied) "Copied P2WSH address" else "Unable to copy P2WSH address",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    border = BorderStroke(1.dp, BitcoinOrange),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                                ) {
                                    Text("COPY P2WSH", color = BitcoinOrange, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        copySensitiveToClipboard(
                                            context = context,
                                            label = "BTC HTLC Witness Script",
                                            secret = spec.witnessScriptHex
                                        )
                                        Toast.makeText(context, "Copied witness script hex (auto-clears in 45s)", Toast.LENGTH_SHORT).show()
                                    },
                                    border = BorderStroke(1.dp, NeonCyan),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                                ) {
                                    Text("COPY SCRIPT", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Button(
                            onClick = {
                                onDismiss()
                                onInspectBroadcastTx(res.optimisticRecord)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                        ) { Text("VIEW TX DETAILS", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black) }
                    }
                }
            } else if (preparedFundPlan != null) {
                val plan = preparedFundPlan!!
                val spec = plan.htlcContractSpec
                val isFundSignArmed = rememberTransitionArmGuard(
                    stepKey = plan,
                    cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
                )
                Surface(
                    color = ObsidianBackground,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BitcoinOrange),
                    modifier = Modifier.fillMaxWidth().testTag("btc_htlc_fund_presign_card")
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("CONFIRM BTC HTLC FUNDING", color = BitcoinOrange, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                        Text("P2WSH Escrow: ${plan.recipientAddress}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp)
                        Text(
                            text = "Lock Amount: ${BitcoinWalletSyncAndTxEngine.formatBtc(plan.amountSats)} BTC (${String.format(Locale.US, "%,d", plan.amountSats)} sats) • Fee: ${String.format(Locale.US, "%,d", plan.feeSats)} sats (${plan.feeRateSatPerVb} sat/vB)",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 12.sp
                        )
                        if (spec != null) {
                            val hashAlg = if (spec.secretHashHex.length == 40) "HASH160" else "SHA-256"
                            Text("Secret Hash ($hashAlg): ${spec.secretHashHex}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                            Text("Recipient (Claim) PubKey: ${spec.spendPubKeyHex}", color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                            Text("Refund PubKey (Yours): ${spec.refundPubKeyHex}", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                        }
                        Text(
                            text = if (plan.changeSats > 0L) {
                                "Change: ${BitcoinWalletSyncAndTxEngine.formatBtc(plan.changeSats)} BTC (${String.format(Locale.US, "%,d", plan.changeSats)} sats) → ${plan.changeAddress}"
                            } else {
                                "Change: 0 BTC (no change output)"
                            },
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.5.sp
                        )
                        Text("Refund CSV Timelock: ${spec?.refundCsvBlocks ?: MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS} BTC blocks", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp)
                        plan.mlCounterpartyTimelockBlocks?.let { mlBlks ->
                            val roleLabel = if (plan.htlcSwapRole == HtlcSwapRole.INITIATOR) "BTC Initiates (BTC ≥ 2×ML)" else "BTC Responds (ML ≥ 2×BTC)"
                            Text("Companion ML Timelock: $mlBlks ML blocks • $roleLabel", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp)
                        }
                        Text(
                            text = "Contract & witnessScriptHex will be encrypted and persisted BEFORE broadcast.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
                errorMsg?.let { Text(it, color = FieryRed, fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !isWorking,
                        onClick = {
                            preparedFundPlan = null
                            errorMsg = null
                        },
                        modifier = Modifier.weight(0.9f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("EDIT", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                    }
                    HoldToConfirmButton(
                        text = "HOLD TO FUND BTC HTLC",
                        holdingText = "KEEP HOLDING TO FUND HTLC…",
                        armingText = "REVIEW HTLC DETAILS…",
                        busyText = "SIGNING & BROADCASTING…",
                        holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
                        enabled = !isWorking,
                        armed = isFundSignArmed,
                        isBusy = isWorking,
                        containerColor = BitcoinOrange,
                        contentColor = BitcoinOnOrangeInk,
                        leadingIcon = Icons.Default.Fingerprint,
                        modifier = Modifier.weight(1.7f).testTag("btc_htlc_fund_sign_btn"),
                        onConfirmed = {
                            if (isWorking) return@HoldToConfirmButton
                            // P1-20: Lock button BEFORE launching biometric/PIN prompt to block double-tap race.
                            isWorking = true
                            pendingClearIfAuthFails = false
                            screenOffDuringAuth = false
                            errorMsg = null
                            InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                context = context,
                                title = "Fund Bitcoin P2WSH HTLC",
                                subtitle = "Lock ${BitcoinWalletSyncAndTxEngine.formatBtc(plan.amountSats)} BTC → ${plan.recipientAddress.take(18)}…",
                                requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                prepareDecryptCipher = {
                                    onPrepareDecryptCipher?.invoke()
                                        ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                },
                                onSuccess = { unlockedCipher ->
                                    pendingClearIfAuthFails = false
                                    val handleResult: (Result<BroadcastBitcoinOutcome>) -> Unit = { r ->
                                        isWorking = false
                                        r.onSuccess { outcome = it }.onFailure { errorMsg = it.message }
                                    }
                                    if (onSignAndBroadcastFundWithCipher != null) {
                                        onSignAndBroadcastFundWithCipher(plan, unlockedCipher, handleResult)
                                    } else {
                                        onSignAndBroadcastFund(plan, handleResult)
                                    }
                                },
                                onError = { err ->
                                    isWorking = false
                                    if (screenOffDuringAuth || pendingClearIfAuthFails) {
                                        screenOffDuringAuth = false
                                        pendingClearIfAuthFails = false
                                        preimageInput = ""
                                        pendingSpendReview = null
                                    }
                                    errorMsg = err
                                }
                            )
                        }
                    )
                }
            } else if (pendingSpendReview != null) {
                // P1-18 + P2-12: Pre-sign confirmation summary for BTC HTLC Claim & Refund using the
                // exact unified BitcoinWalletSyncAndTxEngine vByte/fee estimator (180/170 vB, min 250 sats).
                val review = pendingSpendReview!!
                val isSpendSignArmed = rememberTransitionArmGuard(
                    stepKey = review,
                    cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
                )
                val estVbytes = if (review.isClaim) {
                    BitcoinWalletSyncAndTxEngine.HTLC_CLAIM_ESTIMATED_VBYTES
                } else {
                    BitcoinWalletSyncAndTxEngine.HTLC_REFUND_ESTIMATED_VBYTES
                }
                val estFeeSats = BitcoinWalletSyncAndTxEngine.estimateHtlcSpendFeeSats(
                    isRefund = !review.isClaim,
                    feeRateSatPerVb = review.feeRateSatPerVb.toDouble()
                )
                val estNetSats = (review.amountSats - estFeeSats).coerceAtLeast(0L)
                Surface(
                    color = ObsidianBackground,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BitcoinOrange),
                    modifier = Modifier.fillMaxWidth().testTag("btc_htlc_spend_presign_card")
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (review.isClaim) "CONFIRM BTC HTLC CLAIM" else "CONFIRM BTC HTLC REFUND",
                            color = BitcoinOrange,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.sp
                        )
                        Text("HTLC Outpoint: ${review.txid.take(16)}…:${review.vout}", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp)
                        Text("Destination: ${review.destAddress}", color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp)
                        Text(
                            text = "Locked: ${BitcoinWalletSyncAndTxEngine.formatBtc(review.amountSats)} BTC (${String.format(Locale.US, "%,d", review.amountSats)} sats)",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Est. Network Fee: ~${String.format(Locale.US, "%,d", estFeeSats)} sats (${review.feeRateSatPerVb} sat/vB • ~${estVbytes} vB) • Est. Net: ${BitcoinWalletSyncAndTxEngine.formatBtc(estNetSats)} BTC",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.5.sp
                        )
                        if (review.isClaim) {
                            Text("Preimage: 32-byte secret captured locally (masked)", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                        } else {
                            Text("Refund CSV Timelock: ${review.csvBlocks} BTC block(s)", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp)
                        }
                    }
                }
                errorMsg?.let { Text(it, color = FieryRed, fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !isWorking,
                        onClick = {
                            pendingSpendReview = null
                            errorMsg = null
                        },
                        modifier = Modifier.weight(0.9f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("EDIT", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                    }
                    HoldToConfirmButton(
                        text = if (review.isClaim) "HOLD TO CLAIM BTC" else "HOLD TO REFUND BTC",
                        holdingText = if (review.isClaim) "KEEP HOLDING TO CLAIM…" else "KEEP HOLDING TO REFUND…",
                        armingText = "REVIEW HTLC DETAILS…",
                        busyText = "SIGNING…",
                        holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
                        enabled = !isWorking,
                        armed = isSpendSignArmed,
                        isBusy = isWorking,
                        containerColor = BitcoinOrange,
                        contentColor = BitcoinOnOrangeInk,
                        leadingIcon = Icons.Default.Fingerprint,
                        modifier = Modifier.weight(1.7f).testTag("btc_htlc_spend_sign_btn"),
                        onConfirmed = {
                            if (isWorking) return@HoldToConfirmButton
                            // P1-18: Snapshot preimage into a local variable BEFORE auth so PIN/Biometric ON_PAUSE cannot wipe it!
                            val txidSnap = review.txid
                            val voutSnap = review.vout
                            val satsSnap = review.amountSats
                            val scriptSnap = review.witnessScriptHex
                            val preimageSnap = review.secretPreimageHex
                            val csvSnap = review.csvBlocks
                            val destSnap = review.destAddress
                            val feeRateSnap = review.feeRateSatPerVb
                            val isClaimSnap = review.isClaim
                            isWorking = true
                            pendingClearIfAuthFails = false
                            screenOffDuringAuth = false
                            errorMsg = null
                            InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                context = context,
                                title = if (isClaimSnap) "Claim Bitcoin P2WSH HTLC" else "Refund Expired Bitcoin HTLC",
                                subtitle = if (isClaimSnap) "Reveal secret & sweep BTC" else "Reclaim BTC after CSV timelock",
                                requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                prepareDecryptCipher = {
                                    onPrepareDecryptCipher?.invoke()
                                        ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                },
                                onSuccess = { unlockedCipher ->
                                    pendingClearIfAuthFails = false
                                    if (isClaimSnap) {
                                        val handleClaim: (Result<BroadcastBitcoinOutcome>) -> Unit = { r ->
                                            isWorking = false
                                            preimageInput = ""
                                            r.onSuccess {
                                                pendingSpendReview = null
                                                outcome = it
                                            }.onFailure { errorMsg = it.message }
                                        }
                                        if (onSignAndBroadcastClaimWithCipher != null) {
                                            onSignAndBroadcastClaimWithCipher(
                                                txidSnap,
                                                voutSnap,
                                                satsSnap,
                                                scriptSnap,
                                                preimageSnap,
                                                destSnap,
                                                feeRateSnap,
                                                unlockedCipher,
                                                handleClaim
                                            )
                                        } else {
                                            onSignAndBroadcastClaim(txidSnap, voutSnap, satsSnap, scriptSnap, preimageSnap, destSnap, feeRateSnap, handleClaim)
                                        }
                                    } else {
                                        val handleRefund: (Result<BroadcastBitcoinOutcome>) -> Unit = { r ->
                                            isWorking = false
                                            r.onSuccess {
                                                pendingSpendReview = null
                                                outcome = it
                                            }.onFailure { errorMsg = it.message }
                                        }
                                        if (onSignAndBroadcastRefundWithCipher != null) {
                                            onSignAndBroadcastRefundWithCipher(
                                                txidSnap,
                                                voutSnap,
                                                satsSnap,
                                                scriptSnap,
                                                csvSnap,
                                                destSnap,
                                                feeRateSnap,
                                                unlockedCipher,
                                                handleRefund
                                            )
                                        } else {
                                            onSignAndBroadcastRefund(txidSnap, voutSnap, satsSnap, scriptSnap, csvSnap, destSnap, feeRateSnap, handleRefund)
                                        }
                                    }
                                },
                                onError = { err ->
                                    isWorking = false
                                    if (screenOffDuringAuth || pendingClearIfAuthFails) {
                                        screenOffDuringAuth = false
                                        pendingClearIfAuthFails = false
                                        preimageInput = ""
                                        pendingSpendReview = null
                                    }
                                    errorMsg = err
                                }
                            )
                        }
                    )
                }
            } else {
                when (mode) {
                    0 -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                HtlcSwapRole.RESPONDER to "BTC RESPONDS (ML ≥ 2×BTC)",
                                HtlcSwapRole.INITIATOR to "BTC INITIATES (BTC ≥ 2×ML)"
                            ).forEach { (roleOpt, roleLabel) ->
                                val active = htlcRole == roleOpt
                                Surface(
                                    color = if (active) NeonCyan.copy(alpha = 0.2f) else SurfaceElevated,
                                    shape = RoundedCornerShape(7.dp),
                                    border = BorderStroke(1.dp, if (active) NeonCyan else BorderSubtle),
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 36.dp).clickable(enabled = !isWorking) {
                                        htlcRole = roleOpt
                                        if (roleOpt == HtlcSwapRole.RESPONDER && csvBlocksInput == "144" && companionMlTimelockInput == "360") {
                                            csvBlocksInput = MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS.toString()
                                            companionMlTimelockInput = MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS.toString()
                                        } else if (roleOpt == HtlcSwapRole.INITIATOR &&
                                            csvBlocksInput == MintlayerHtlcSwapEngine.DEFAULT_BTC_HTLC_CSV_BLOCKS.toString() &&
                                            companionMlTimelockInput == MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS.toString()
                                        ) {
                                            csvBlocksInput = "144"
                                            companionMlTimelockInput = "360"
                                        }
                                        errorMsg = null
                                    }
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                                        Text(roleLabel, color = if (active) NeonCyan else TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        BtcField(secretHashInput, { secretHashInput = it }, "SHA-256 Secret Hash (64 hex chars)", enabled = !isWorking)
                        BtcField(counterpartyPubKeyInput, { counterpartyPubKeyInput = it }, "Counterparty Compressed BTC PubKey (66 hex)", enabled = !isWorking)
                        BtcField(amountBtcInput, { amountBtcInput = it }, "BTC Amount to Lock in HTLC", keyboardType = KeyboardType.Decimal, enabled = !isWorking)
                        BtcField(csvBlocksInput, { csvBlocksInput = it }, "BTC Refund CSV Timelock (Required, e.g. 72 ≈ 12h)", keyboardType = KeyboardType.Number, enabled = !isWorking)
                        BtcField(companionMlTimelockInput, { companionMlTimelockInput = it }, "Companion ML Refund Timelock (Required, e.g. 1440 ≈ 48h)", keyboardType = KeyboardType.Number, enabled = !isWorking)
                        val btcCsvPreview = csvBlocksInput.trim().toIntOrNull() ?: 0
                        val mlBlkPreview = companionMlTimelockInput.trim().toLongOrNull() ?: 0L
                        val asymCheck = MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                            btcCsvBlocks = btcCsvPreview,
                            mlLockBlocks = mlBlkPreview,
                            role = htlcRole
                        )
                        val asymOk = asymCheck.isSuccess
                        val btcHours = (btcCsvPreview * 10.0) / 60.0
                        val mlHours = (mlBlkPreview * 2.0) / 60.0
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background((if (asymOk) MintlayerGreen else FieryRed).copy(alpha = 0.14f))
                                .border(1.dp, if (asymOk) MintlayerGreen else FieryRed, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .testTag("btc_htlc_asymmetric_timelock_banner")
                        ) {
                            Text(
                                text = if (asymOk) {
                                    val cmp = if (htlcRole == HtlcSwapRole.INITIATOR) ">" else "<"
                                    "Asymmetric Timelock Valid ✓  BTC ~${String.format(Locale.US, "%.1f", btcHours)}h $cmp ML ~${String.format(Locale.US, "%.1f", mlHours)}h"
                                } else {
                                    asymCheck.exceptionOrNull()?.message ?: "Asymmetric timelock requirement not met for selected swap role."
                                },
                                color = if (asymOk) MintlayerGreen else FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                    1 -> {
                        BtcField(htlcTxidInput, { htlcTxidInput = it }, "Funded BTC HTLC TXID (64 hex)", enabled = !isWorking)
                        BtcField(htlcVoutInput, { htlcVoutInput = it }, "Output Index (vout)", keyboardType = KeyboardType.Number, enabled = !isWorking)
                        BtcField(amountBtcInput, { amountBtcInput = it }, "Locked HTLC Amount (BTC)", keyboardType = KeyboardType.Decimal, enabled = !isWorking)
                        BtcField(witnessScriptInput, { witnessScriptInput = it }, "P2WSH Witness Script Hex", enabled = !isWorking)
                        BtcField(preimageInput, { preimageInput = it }, "32-Byte Secret Preimage (64 hex)", isSensitive = true, enabled = !isWorking)
                        BtcField(destAddrInput, { destAddrInput = it }, "Claim BTC Address (bc1q...)", enabled = !isWorking)
                    }
                    2 -> {
                        BtcField(htlcTxidInput, { htlcTxidInput = it }, "Funded BTC HTLC TXID (64 hex)", enabled = !isWorking)
                        BtcField(htlcVoutInput, { htlcVoutInput = it }, "Output Index (vout)", keyboardType = KeyboardType.Number, enabled = !isWorking)
                        BtcField(amountBtcInput, { amountBtcInput = it }, "Locked HTLC Amount (BTC)", keyboardType = KeyboardType.Decimal, enabled = !isWorking)
                        BtcField(witnessScriptInput, { witnessScriptInput = it }, "P2WSH Witness Script Hex", enabled = !isWorking)
                        BtcField(csvBlocksInput, { csvBlocksInput = it }, "Refund CSV Timelock Blocks (1–65535)", keyboardType = KeyboardType.Number, enabled = !isWorking)
                        BtcField(destAddrInput, { destAddrInput = it }, "Refund BTC Address (bc1q...)", enabled = !isWorking)
                    }
                }

                // Fee Presets: Slow / Medium / Fast + Custom (sat/vB) for Fund / Claim / Refund
                Text("NETWORK FEE (sat/vB)", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                if (!fees.isLiveEstimate) {
                    Text(
                        text = "Using cached/fallback fee estimates — live Mempool fees unavailable.",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp,
                        modifier = Modifier.testTag("btc_htlc_fee_cached_notice")
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val presets = listOf(
                        Triple("Slow", fees.hourFeeSatPerVb, "slow"),
                        Triple("Medium", fees.halfHourFeeSatPerVb, "medium"),
                        Triple("Fast", fees.fastestFeeSatPerVb, "fast")
                    )
                    presets.forEach { (label, rate, key) ->
                        val active = !isCustomFeeMode && selectedFeeTierKey == key
                        Surface(
                            color = if (active) BitcoinOrange.copy(alpha = 0.22f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (active) BitcoinOrange else BorderSubtle),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 38.dp)
                                .clickable(enabled = !isWorking) {
                                    isCustomFeeMode = false
                                    selectedFeeTierKey = key
                                    selectedFeeRate = rate
                                    customFeeInput = rate.toString()
                                }
                                .testTag("btc_htlc_fee_preset_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
                                Text(
                                    text = "$label ($rate sat/vB)",
                                    color = if (active) BitcoinOrange else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    Surface(
                        color = if (isCustomFeeMode) BitcoinOrange.copy(alpha = 0.22f) else SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (isCustomFeeMode) BitcoinOrange else BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 38.dp)
                            .clickable(enabled = !isWorking) { isCustomFeeMode = true }
                            .testTag("btc_htlc_fee_preset_custom")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
                            Text(
                                text = "Custom",
                                color = if (isCustomFeeMode) BitcoinOrange else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                if (isCustomFeeMode) {
                    OutlinedTextField(
                        value = customFeeInput,
                        onValueChange = { raw ->
                            hasUserEditedCustomFee = true
                            customFeeInput = raw.filter { it.isDigit() }
                            customFeeInput.toIntOrNull()?.takeIf { it >= 1 }?.let { selectedFeeRate = it }
                        },
                        enabled = !isWorking,
                        label = { Text("Custom Fee Rate (sat/vB)", color = TextSecondary, fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BitcoinOrange,
                            unfocusedBorderColor = BorderSubtle,
                            focusedContainerColor = ObsidianBackground,
                            unfocusedContainerColor = ObsidianBackground
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("btc_htlc_fee_custom_input")
                    )
                }

                errorMsg?.let { Text(it, color = FieryRed, fontSize = 12.sp) }

                val prepareBtcHtlcGate = rememberTapDebounceGate()
                Button(
                    enabled = !isWorking,
                    onClick = {
                        if (isWorking) return@Button
                        errorMsg = null
                        val sats = MintlayerTransactionBuilder.parseStrictBtcToSats(amountBtcInput).getOrElse { err ->
                            errorMsg = err.message ?: "Enter a valid BTC HTLC amount greater than 0 (max 21,000,000 BTC)."
                            return@Button
                        }
                        if (sats <= 0L) {
                            errorMsg = "Enter a valid BTC HTLC amount greater than 0 (max 21,000,000 BTC)."
                            return@Button
                        }
                        val feeRate = if (isCustomFeeMode) {
                            customFeeInput.trim().toIntOrNull()?.takeIf { it in 1..10_000 } ?: run {
                                errorMsg = "Enter a valid custom fee rate (1–10,000 sat/vB)."
                                return@Button
                            }
                        } else {
                            selectedFeeRate
                        }
                        when (mode) {
                            0 -> {
                                val csv = csvBlocksInput.trim().toIntOrNull()
                                if (csv == null || csv !in 6..65_535) {
                                    errorMsg = "Enter a valid BTC CSV timelock between 6 (~1h) and 65,535 blocks."
                                    return@Button
                                }
                                val mlBlks = companionMlTimelockInput.trim().toLongOrNull()
                                if (mlBlks == null || mlBlks < MintlayerHtlcSwapEngine.MIN_TIMELOCK_BLOCKS) {
                                    errorMsg = "Companion Mintlayer refund timelock is required (at least ${MintlayerHtlcSwapEngine.MIN_TIMELOCK_BLOCKS} ML blocks)."
                                    return@Button
                                }
                                val guard = MintlayerHtlcSwapEngine.validateAsymmetricTimelock(
                                    btcCsvBlocks = csv,
                                    mlLockBlocks = mlBlks,
                                    role = htlcRole
                                )
                                if (guard.isFailure) {
                                    errorMsg = guard.exceptionOrNull()?.message
                                        ?: "Asymmetric timelock check failed."
                                    return@Button
                                }
                                if (!prepareBtcHtlcGate.tryConsume()) return@Button
                                isWorking = true
                                val withTimelock = onPrepareFundBtcHtlcWithTimelock
                                if (withTimelock != null) {
                                    withTimelock(secretHashInput, counterpartyPubKeyInput, sats, csv, feeRate, mlBlks, htlcRole) { r ->
                                        isWorking = false
                                        r.onSuccess { preparedFundPlan = it }.onFailure { errorMsg = it.message }
                                    }
                                } else {
                                    onPrepareFundBtcHtlc(secretHashInput, counterpartyPubKeyInput, sats, csv, feeRate) { r ->
                                        isWorking = false
                                        r.onSuccess { preparedFundPlan = it }.onFailure { errorMsg = it.message }
                                    }
                                }
                            }
                            1 -> {
                                val cleanTxid = htlcTxidInput.trim()
                                if (cleanTxid.length != 64 || !cleanTxid.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                    errorMsg = "Enter a valid 64-hex-character BTC HTLC TXID."
                                    return@Button
                                }
                                val vout = htlcVoutInput.trim().toIntOrNull()
                                if (vout == null || vout < 0) {
                                    errorMsg = "Enter a valid non-negative output index (vout >= 0)."
                                    return@Button
                                }
                                val cleanScript = witnessScriptInput.trim()
                                if (cleanScript.isEmpty() || cleanScript.length % 2 != 0 || !cleanScript.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                    errorMsg = "Enter a valid even-length hex P2WSH witness script."
                                    return@Button
                                }
                                // P1-3: Fail closed on malformed witness scripts before showing Claim review
                                val parsedScript = BitcoinCryptoEngine.parseHtlcWitnessScript(cleanScript)
                                if (parsedScript == null) {
                                    errorMsg = "Malformed or unsupported Bitcoin P2WSH HTLC witness script; refusing to reveal secret preimage."
                                    return@Button
                                }
                                val cleanPreimage = preimageInput.trim()
                                if (cleanPreimage.length != 64 || !cleanPreimage.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                    errorMsg = "Enter a valid 32-byte (64-hex-char) secret preimage."
                                    return@Button
                                }
                                val preBytes = com.example.wallet.NativeMintlayerCryptoEngine.hexToBytes(cleanPreimage)
                                val preMatches = try {
                                    MintlayerHtlcSwapEngine.preimageMatchesSecretHash(preBytes, parsedScript.secretHashHex)
                                } finally {
                                    preBytes.fill(0)
                                }
                                if (!preMatches) {
                                    errorMsg = "Secret preimage hash does not match this Bitcoin HTLC witness script."
                                    return@Button
                                }
                                val cleanDest = destAddrInput.trim()
                                if (!BitcoinCryptoEngine.isValidMainnetAddress(cleanDest)) {
                                    errorMsg = "Enter a valid Mainnet claim BTC destination address."
                                    return@Button
                                }
                                if (!prepareBtcHtlcGate.tryConsume()) return@Button
                                pendingSpendReview = PendingBtcHtlcSpendReview(
                                    isClaim = true,
                                    txid = cleanTxid,
                                    vout = vout,
                                    amountSats = sats,
                                    witnessScriptHex = cleanScript,
                                    secretPreimageHex = cleanPreimage,
                                    csvBlocks = 0,
                                    destAddress = cleanDest,
                                    feeRateSatPerVb = feeRate
                                )
                            }
                            2 -> {
                                val cleanTxid = htlcTxidInput.trim()
                                if (cleanTxid.length != 64 || !cleanTxid.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                    errorMsg = "Enter a valid 64-hex-character BTC HTLC TXID."
                                    return@Button
                                }
                                val vout = htlcVoutInput.trim().toIntOrNull()
                                if (vout == null || vout < 0) {
                                    errorMsg = "Enter a valid non-negative output index (vout >= 0)."
                                    return@Button
                                }
                                val cleanScript = witnessScriptInput.trim()
                                if (cleanScript.isEmpty() || cleanScript.length % 2 != 0 || !cleanScript.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                    errorMsg = "Enter a valid even-length hex P2WSH witness script."
                                    return@Button
                                }
                                // P1-3: Fail closed on malformed witness scripts before showing Refund review
                                val parsedScript = BitcoinCryptoEngine.parseHtlcWitnessScript(cleanScript)
                                if (parsedScript == null) {
                                    errorMsg = "Malformed or unsupported Bitcoin P2WSH HTLC witness script; refusing to sign refund."
                                    return@Button
                                }
                                val csv = csvBlocksInput.trim().toIntOrNull()
                                if (csv == null || csv !in 1..65_535) {
                                    errorMsg = "Enter a valid BTC CSV timelock between 1 and 65,535 blocks."
                                    return@Button
                                }
                                if (csv < parsedScript.refundCsvBlocks) {
                                    errorMsg = "Refund CSV ($csv blocks) is smaller than the witness script timelock (${parsedScript.refundCsvBlocks} blocks)."
                                    return@Button
                                }
                                val cleanDest = destAddrInput.trim()
                                if (!BitcoinCryptoEngine.isValidMainnetAddress(cleanDest)) {
                                    errorMsg = "Enter a valid Mainnet refund BTC destination address."
                                    return@Button
                                }
                                if (!prepareBtcHtlcGate.tryConsume()) return@Button
                                pendingSpendReview = PendingBtcHtlcSpendReview(
                                    isClaim = false,
                                    txid = cleanTxid,
                                    vout = vout,
                                    amountSats = sats,
                                    witnessScriptHex = cleanScript,
                                    secretPreimageHex = "",
                                    csvBlocks = csv,
                                    destAddress = cleanDest,
                                    feeRateSatPerVb = feeRate
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BitcoinOrange, contentColor = BitcoinOnOrangeInk),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("btc_htlc_prepare_btn")
                ) {
                    Text(
                        text = when (mode) {
                            0 -> "REVIEW BTC HTLC FUNDING"
                            1 -> "REVIEW BTC HTLC CLAIM"
                            else -> "REVIEW BTC HTLC REFUND"
                        },
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun BtcField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isSensitive: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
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
            KeyboardOptions(keyboardType = keyboardType)
        },
        textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = BitcoinOrange,
            unfocusedBorderColor = BorderSubtle,
            focusedContainerColor = ObsidianBackground,
            unfocusedContainerColor = ObsidianBackground
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSensitive) Modifier.semantics { password() } else Modifier)
    )
}
