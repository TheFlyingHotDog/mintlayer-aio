package com.example.ui.dialogs

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pending
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.LocalSecureDialogPolicy
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.DecodedTxInputItem
import com.example.wallet.DecodedTxOutputItem
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Reusable mobile-first Transaction Detail Bottom Sheet shared between:
 *  - Phase 2 Non-Custodial Wallet Activity Feed
 *  - Phase 5 Built-In Mobile Block Explorer (`tx_id` inspection)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransactionDetailBottomSheet(
    tx: TransactionDetailRecord,
    spotPriceUsd: Double,
    hideBalances: Boolean = false,
    onDismiss: () -> Unit,
    onInspectAddress: ((String) -> Unit)? = null
) {
    BackHandler { onDismiss() }

    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var inputsExpanded by remember(tx.txId) { mutableStateOf(true) }
    var outputsExpanded by remember(tx.txId) { mutableStateOf(true) }

    val isMempool = tx.status == WalletTxConfirmationStatus.MEMPOOL
    val statusColor = if (isMempool) WhaleGold else MintlayerGreen
    val deltaColor = if (tx.isBitcoinTx) {
        when {
            tx.btcNetSats > 0L -> MintlayerGreen
            tx.btcNetSats < 0L -> FieryRed
            else -> NeonCyan
        }
    } else {
        when {
            tx.netMlDeltaAtoms > BigInteger.ZERO -> MintlayerGreen
            tx.netMlDeltaAtoms < BigInteger.ZERO -> FieryRed
            else -> NeonCyan
        }
    }
    val formattedDate = remember(tx.timestampMs) {
        SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.US).format(Date(tx.timestampMs))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(securePolicy = LocalSecureDialogPolicy.current),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("tx_detail_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Status Pill + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(statusColor.copy(alpha = 0.18f))
                                .border(1.dp, statusColor, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("tx_detail_status_pill")
                        ) {
                            Icon(
                                imageVector = if (isMempool) Icons.Default.Pending else Icons.Default.Verified,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isMempool) {
                                    "MEMPOOL • UNCONFIRMED"
                                } else {
                                    "CONFIRMED • ${tx.confirmations} CONFS"
                                },
                                color = statusColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(PurpleAccent.copy(alpha = 0.16f))
                                .border(1.dp, PurpleAccent.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = tx.actionType.shortTag,
                                color = PurpleAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Text(
                        text = tx.actionType.label,
                        color = TextPrimary,
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp
                    )
                    Text(
                        text = buildString {
                            append(formattedDate)
                            tx.blockHeight?.let { append(" • Block #$it") }
                        },
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 13.sp
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tx_detail_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Transaction Details",
                        tint = TextSecondary
                    )
                }
            }

            // Net Delta + Exact Fee Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (tx.isBitcoinTx) {
                    val sign = if (tx.btcNetSats > 0L) "+" else if (tx.btcNetSats < 0L) "-" else ""
                    val absBtc = abs(tx.netBtcDelta)
                    Text(
                        text = if (hideBalances) "••••• BTC" else "$sign${String.format(Locale.US, "%.8f", absBtc)} BTC",
                        color = deltaColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 22.sp,
                        modifier = Modifier.testTag("tx_detail_net_delta")
                    )
                    Text(
                        text = if (hideBalances) "•••• sats" else "${String.format(Locale.US, "%,d", abs(tx.btcNetSats))} sats",
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 13.sp
                    )
                } else {
                    val sign = if (tx.netMlDeltaAtoms > BigInteger.ZERO) "+" else if (tx.netMlDeltaAtoms < BigInteger.ZERO) "-" else ""
                    val absMl = abs(tx.netMlDelta)
                    val usdVal = absMl * spotPriceUsd.coerceAtLeast(0.0)
                    Text(
                        text = if (hideBalances) "••••• ML" else "$sign${String.format(Locale.US, "%,.6f", absMl)} ML",
                        color = deltaColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 22.sp,
                        modifier = Modifier.testTag("tx_detail_net_delta")
                    )
                    if (spotPriceUsd > 0.0) {
                        Text(
                            text = if (hideBalances) "≈ $•••• USD" else "≈ $${String.format(Locale.US, "%,.2f", usdVal)} USD",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 14.sp
                        )
                    }
                }
                tx.tokenDeltas.forEach { td ->
                    Text(
                        text = if (hideBalances) "•••• ${td.symbol}" else td.formattedSigned(),
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
                HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "NETWORK FEE",
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = when {
                            hideBalances && tx.isBitcoinTx -> "•••• sats"
                            hideBalances -> "•••• ML"
                            tx.isBitcoinTx -> "${String.format(Locale.US, "%,d", tx.btcFeeSats)} sats (${String.format(Locale.US, "%.8f", tx.feeBtc)} BTC)"
                            else -> "${String.format(Locale.US, "%.6f", tx.feeMl)} ML"
                        },
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.testTag("tx_detail_fee_ml")
                    )
                }
            }

            // Full TX ID with 1-Tap Copy
            Surface(
                color = ObsidianBackground,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable { copyTextToClipboard(context, "Transaction ID", tx.txId) }
                    .testTag("tx_detail_copy_txid_btn")
            ) {
                Row(
                    modifier = Modifier.padding(11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TRANSACTION ID (TAP TO COPY)",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = tx.txId,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 13.sp,
                            softWrap = true
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy Transaction ID",
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Decoded Staking Parameters (if present)
            tx.stakingMeta?.let { stake ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(WhaleGold.copy(alpha = 0.12f))
                        .border(1.dp, WhaleGold.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(11.dp)
                        .testTag("tx_detail_staking_card"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "STAKING & DELEGATION PARAMETERS",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(text = stake.actionSummary, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (stake.poolId.isNotBlank()) {
                        Text(
                            text = "Pool: ${formatBech32mIdentifier(stake.poolId, bech32mMode)}",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable { copyTextToClipboard(context, "Pool ID", stake.poolId) }
                        )
                    }
                    if (stake.delegationId.isNotBlank()) {
                        Text(
                            text = "Delegation: ${formatBech32mIdentifier(stake.delegationId, bech32mMode)}",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable { copyTextToClipboard(context, "Delegation ID", stake.delegationId) }
                        )
                    }
                    if (stake.maturityLockNote.isNotBlank()) {
                        Text(text = stake.maturityLockNote, color = WhaleGold, fontSize = 13.sp)
                    }
                }
            }

            // Decoded DEX Parameters (if present)
            tx.dexMeta?.let { dex ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MintlayerGreen.copy(alpha = 0.12f))
                        .border(1.dp, MintlayerGreen.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(11.dp)
                        .testTag("tx_detail_dex_card"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "NATIVE DEX ORDER PARAMETERS",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(text = dex.actionSummary, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (dex.orderId.isNotBlank()) {
                        Text(
                            text = "Order ID: ${formatBech32mIdentifier(dex.orderId, bech32mMode)}",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable { copyTextToClipboard(context, "Order ID", dex.orderId) }
                        )
                    }
                    if (dex.giveAssetLabel.isNotBlank() || dex.askAssetLabel.isNotBlank()) {
                        Text(
                            text = "Give: ${dex.giveAssetLabel.ifBlank { "—" }}  →  Ask: ${dex.askAssetLabel.ifBlank { "—" }}",
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Expandable Inputs Section
            TxSectionAccordion(
                title = "INPUTS (${tx.inputs.size})",
                expanded = inputsExpanded,
                accentColor = FieryRed,
                onToggle = { inputsExpanded = !inputsExpanded },
                tag = "tx_detail_inputs_toggle"
            ) {
                if (tx.inputs.isEmpty()) {
                    Text(
                        text = if (isMempool) "Input breakdown populates once full mempool tx body is indexed." else "No standard inputs.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                } else {
                    tx.inputs.forEach { input ->
                        TxInputRow(
                            input = input,
                            hideBalances = hideBalances,
                            onCopy = { copyTextToClipboard(context, "Input Address", it) },
                            onInspect = onInspectAddress
                        )
                    }
                }
            }

            // Expandable Outputs Section
            TxSectionAccordion(
                title = "OUTPUTS (${tx.outputs.size})",
                expanded = outputsExpanded,
                accentColor = MintlayerGreen,
                onToggle = { outputsExpanded = !outputsExpanded },
                tag = "tx_detail_outputs_toggle"
            ) {
                if (tx.outputs.isEmpty()) {
                    Text(
                        text = if (isMempool) "Output breakdown populates once full mempool tx body is indexed." else "No standard outputs.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                } else {
                    tx.outputs.forEach { output ->
                        TxOutputRow(
                            output = output,
                            hideBalances = hideBalances,
                            onCopy = { copyTextToClipboard(context, "Output Address", it) },
                            onInspect = onInspectAddress
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun TxSectionAccordion(
    title: String,
    expanded: Boolean,
    accentColor: Color,
    onToggle: () -> Unit,
    tag: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable { onToggle() }
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag(tag),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = accentColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = TextSecondary
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun TxInputRow(
    input: DecodedTxInputItem,
    hideBalances: Boolean = false,
    onCopy: (String) -> Unit,
    onInspect: ((String) -> Unit)?
) {
    val mode = LocalBech32mDisplayMode.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(
                1.dp,
                if (input.isOwnDerivedAddress) NeonCyan.copy(alpha = 0.55f) else BorderSubtle,
                RoundedCornerShape(8.dp)
            )
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (input.isOwnDerivedAddress) {
                    "#${input.index} YOUR WALLET (${input.derivedPathLabel ?: "HD"})"
                } else {
                    "#${input.index} ${input.inputType}"
                },
                color = if (input.isOwnDerivedAddress) NeonCyan else TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            if (input.coinAtoms > BigInteger.ZERO) {
                Text(
                    text = if (hideBalances) "••••" else input.formattedCoinAmount(),
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            } else if (input.tokenAtoms > BigInteger.ZERO) {
                Text(
                    text = if (hideBalances) "•••• ${input.tokenSymbol ?: "MLS-01"}" else "${input.tokenAtoms} ${input.tokenSymbol ?: input.tokenId?.take(10) ?: "MLS-01"}",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
        val primaryId = input.address.ifBlank { input.delegationId ?: input.orderId ?: input.sourceOutpoint }
        if (primaryId.isNotBlank()) {
            Text(
                text = formatBech32mIdentifier(primaryId, mode),
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 13.sp,
                modifier = Modifier.clickable {
                    onCopy(primaryId)
                    if (primaryId.startsWith("mtc1", ignoreCase = true)) {
                        onInspect?.invoke(primaryId)
                    }
                }
            )
        }
    }
}

@Composable
private fun TxOutputRow(
    output: DecodedTxOutputItem,
    hideBalances: Boolean = false,
    onCopy: (String) -> Unit,
    onInspect: ((String) -> Unit)?
) {
    val mode = LocalBech32mDisplayMode.current
    val isChange = output.derivedPathLabel?.startsWith("1/") == true
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianBackground)
            .border(
                1.dp,
                if (output.isOwnDerivedAddress) MintlayerGreen.copy(alpha = 0.55f) else BorderSubtle,
                RoundedCornerShape(8.dp)
            )
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    isChange -> "#${output.index} YOUR CHANGE (${output.derivedPathLabel})"
                    output.isOwnDerivedAddress -> "#${output.index} YOUR WALLET (${output.derivedPathLabel ?: "HD"})"
                    else -> "#${output.index} ${output.outputType}"
                },
                color = if (output.isOwnDerivedAddress) MintlayerGreen else TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            if (output.coinAtoms > BigInteger.ZERO) {
                Text(
                    text = if (hideBalances) "••••" else output.formattedCoinAmount(),
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            } else if (output.tokenAtoms > BigInteger.ZERO) {
                Text(
                    text = if (hideBalances) "•••• ${output.tokenSymbol ?: "MLS-01"}" else "${output.tokenAtoms} ${output.tokenSymbol ?: output.tokenId?.take(10) ?: "MLS-01"}",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
        val primaryId = output.address.ifBlank { output.poolId ?: output.delegationId ?: output.orderId.orEmpty() }
        if (primaryId.isNotBlank()) {
            Text(
                text = formatBech32mIdentifier(primaryId, mode),
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 13.sp,
                modifier = Modifier.clickable {
                    onCopy(primaryId)
                    if (primaryId.startsWith("mtc1", ignoreCase = true)) {
                        onInspect?.invoke(primaryId)
                    }
                }
            )
        }
        output.lockSummary?.let { lock ->
            Text(
                text = lock,
                color = WhaleGold,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 12.sp
            )
        }
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
