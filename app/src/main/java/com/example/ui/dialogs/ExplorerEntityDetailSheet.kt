package com.example.ui.dialogs

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.ui.components.ProtocolStatusPill
import com.example.ui.components.ProtocolStatusPillKind
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.ExplorerEntityResult
import com.example.wallet.TransactionDetailRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 5 Mobile Entity Detail Bottom Sheet for blocks, `mtc1` addresses, `mpool1` staking pools,
 * `mdelg1` delegations, `mmltk1` tokens, and `mordr1` DEX orders, featuring expandable UTXO/metadata
 * drawers and one-tap Copy & Share.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExplorerEntityDetailSheet(
    entity: ExplorerEntityResult,
    onDismiss: () -> Unit,
    onInspectTx: (TransactionDetailRecord) -> Unit,
    onLookupQuery: (String) -> Unit,
    onOpenWalletTracker: (String) -> Unit
) {
    BackHandler { onDismiss() }
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var drawerExpanded by remember(entity) { mutableStateOf(false) }

    val (title, primaryId, pillKind, accent) = when (entity) {
        is ExplorerEntityResult.Block -> Quad("BLOCK #${String.format(Locale.US, "%,d", entity.block.height)}", entity.block.blockId, ProtocolStatusPillKind.CONFIRMED, NeonCyan)
        is ExplorerEntityResult.Transaction -> Quad("TRANSACTION", entity.tx.txId, if (entity.tx.isPendingMempool) ProtocolStatusPillKind.MEMPOOL else ProtocolStatusPillKind.CONFIRMED, MintlayerGreen)
        is ExplorerEntityResult.Address -> Quad("MINTLAYER ADDRESS (mtc1)", entity.address, ProtocolStatusPillKind.CONFIRMED, NeonCyan)
        is ExplorerEntityResult.Pool -> Quad("STAKING POOL (mpool1)", entity.poolId, ProtocolStatusPillKind.STAKED, MintlayerGreen)
        is ExplorerEntityResult.Delegation -> Quad("DELEGATION (mdelg1)", entity.delegationId, ProtocolStatusPillKind.STAKED, NeonCyan)
        is ExplorerEntityResult.Token -> Quad("MLS-01 TOKEN (${entity.symbol})", entity.tokenId, ProtocolStatusPillKind.ON_CHAIN_DEX, PurpleAccent)
        is ExplorerEntityResult.DexOrder -> Quad("NATIVE DEX ORDER (mordr1)", entity.orderId, ProtocolStatusPillKind.ON_CHAIN_DEX, MintlayerGreen)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("explorer_entity_detail_sheet")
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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                    ProtocolStatusPill(kind = pillKind)
                    Text(
                        text = title,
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

            // Primary Identifier + One-Tap Copy & Share
            Surface(
                color = ObsidianBackground,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = primaryId,
                        color = accent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("explorer_entity_primary_id")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                val copied = com.example.ui.components.copyPlainTextToClipboardSafe(context, title, primaryId)
                                Toast.makeText(
                                    context,
                                    if (copied) "Copied identifier" else "Unable to copy identifier",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            border = BorderStroke(1.dp, accent),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 42.dp).testTag("explorer_entity_copy_btn")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("COPY", color = accent, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "$title\n$primaryId")
                                }
                                runCatching { context.startActivity(Intent.createChooser(sendIntent, "Share $title")) }
                            },
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 42.dp).testTag("explorer_entity_share_btn")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("SHARE", color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Entity-specific clean summary & progressive disclosure drawer
            when (entity) {
                is ExplorerEntityResult.Block -> {
                    val b = entity.block
                    val dateStr = remember(b.timestampMs) {
                        SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.US).format(Date(b.timestampMs))
                    }
                    EntityMetricBox {
                        EntityKv("TIMESTAMP", dateStr, TextPrimary)
                        EntityKv("MINER POOL (mpool1)", b.minerPoolId.ifBlank { "Genesis / Unknown" }, MintlayerGreen, onClick = b.minerPoolId.takeIf { it.startsWith("mpool1") }?.let { pid -> { onLookupQuery(pid) } })
                        EntityKv("TRANSACTIONS", "${b.txCount} tx(s) • Total Fees: ${String.format(Locale.US, "%.6f", b.totalFeeMl)} ML", WhaleGold)
                    }

                    if (b.transactions.isNotEmpty()) {
                        Text("INCLUDED TRANSACTIONS (${b.transactions.size})", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            b.transactions.forEach { tx ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SurfaceElevated)
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                        .clickable { onInspectTx(tx) }
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${tx.txId.take(18)}…", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text(tx.actionType.shortTag, color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    ExpandableRawMetadataDrawer(
                        label = "TECHNICAL BLOCK METADATA",
                        expanded = drawerExpanded,
                        onToggle = { drawerExpanded = !drawerExpanded }
                    ) {
                        EntityKv("PREVIOUS BLOCK", b.previousBlockId, TextSecondary)
                        EntityKv("MERKLE ROOT", b.merkleRoot, TextSecondary)
                        if (b.rewardDestination.isNotBlank()) EntityKv("REWARD DEST", b.rewardDestination, TextSecondary)
                    }
                }

                is ExplorerEntityResult.Address -> {
                    EntityMetricBox {
                        EntityKv("SPENDABLE BALANCE", "${String.format(Locale.US, "%,.4f", entity.spendableMl)} ML", MintlayerGreen)
                        EntityKv("LOCKED BALANCE", "${String.format(Locale.US, "%,.4f", entity.lockedMl)} ML", WhaleGold)
                        EntityKv("TOTAL TRANSACTIONS", "${entity.txCount} indexed txs", NeonCyan)
                    }
                    Button(
                        onClick = { onOpenWalletTracker(entity.address) },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                    ) {
                        Text("INSPECT FULL HD CLUSTER IN WALLET TRACKER", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                    }
                    ExpandableRawMetadataDrawer(
                        label = "UTXOS (${entity.utxoSummaryLines.size}) & RECENT TXS (${entity.recentTxIds.size})",
                        expanded = drawerExpanded,
                        onToggle = { drawerExpanded = !drawerExpanded }
                    ) {
                        entity.utxoSummaryLines.forEach { line ->
                            Text("• $line", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontSize = 11.sp)
                        }
                        if (entity.recentTxIds.isNotEmpty()) {
                            HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                            entity.recentTxIds.take(10).forEach { tid ->
                                Text(
                                    text = "TX: ${tid.take(24)}… (tap to inspect)",
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 11.sp,
                                    modifier = Modifier.clickable { onLookupQuery(tid) }.padding(vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                is ExplorerEntityResult.Pool -> {
                    EntityMetricBox {
                        EntityKv("STATUS", if (entity.isDecommissioned) "DECOMMISSIONED" else "ACTIVE VALIDATOR", if (entity.isDecommissioned) FieryRed else MintlayerGreen)
                        EntityKv("OPERATOR PLEDGE", "${String.format(Locale.US, "%,.2f", entity.pledgeMl)} ML", NeonCyan)
                        EntityKv("TOTAL STAKER BALANCE", "${String.format(Locale.US, "%,.2f", entity.stakerBalanceMl)} ML", MintlayerGreen)
                        EntityKv("MARGIN / COST PER BLOCK", "${String.format(Locale.US, "%.2f%%", entity.marginRatioPercent)} • ${String.format(Locale.US, "%.2f", entity.costPerBlockMl)} ML", WhaleGold)
                    }
                    ExpandableRawMetadataDrawer(
                        label = "VRF KEY & DECOMMISSION METADATA",
                        expanded = drawerExpanded,
                        onToggle = { drawerExpanded = !drawerExpanded }
                    ) {
                        EntityKv("DECOMMISSION DEST", entity.decommissionDestination, NeonCyan, onClick = entity.decommissionDestination.takeIf { it.startsWith("mtc1") }?.let { addr -> { onLookupQuery(addr) } })
                        EntityKv("VRF PUBLIC KEY", entity.vrfPublicKey, TextSecondary)
                        entity.creationBlockHeight?.let { EntityKv("CREATED AT BLOCK", "#$it", TextSecondary) }
                    }
                }

                is ExplorerEntityResult.Delegation -> {
                    EntityMetricBox {
                        EntityKv("STAKED BALANCE", "${String.format(Locale.US, "%,.4f", entity.balanceMl)} ML", MintlayerGreen)
                        EntityKv("TARGET POOL (mpool1)", entity.poolId, NeonCyan, onClick = entity.poolId.takeIf { it.startsWith("mpool1") }?.let { pid -> { onLookupQuery(pid) } })
                        EntityKv("OWNER / WITHDRAW ADDRESS", entity.spendDestination, TextPrimary, onClick = entity.spendDestination.takeIf { it.startsWith("mtc1") }?.let { a -> { onLookupQuery(a) } })
                        EntityKv("NEXT NONCE", entity.nextNonce.toString(), WhaleGold)
                    }
                }

                is ExplorerEntityResult.Token -> {
                    EntityMetricBox {
                        EntityKv("TICKER / DECIMALS", "${entity.symbol} (${entity.decimals} decimals)", PurpleAccent)
                        EntityKv("CIRCULATING SUPPLY", "${entity.circulatingSupply} ${entity.symbol}", MintlayerGreen)
                        EntityKv("SUPPLY MODEL / STATUS", "${entity.totalSupplyType} • ${if (entity.isFrozen) "FROZEN" else "ACTIVE"}", if (entity.isFrozen) FieryRed else NeonCyan)
                    }
                    ExpandableRawMetadataDrawer(
                        label = "AUTHORITY & METADATA URI",
                        expanded = drawerExpanded,
                        onToggle = { drawerExpanded = !drawerExpanded }
                    ) {
                        EntityKv("AUTHORITY", entity.authorityAddress, TextSecondary)
                        if (entity.metadataUri.isNotBlank()) EntityKv("METADATA URI", entity.metadataUri, TextSecondary)
                    }
                }

                is ExplorerEntityResult.DexOrder -> {
                    val orderStateLabel = when {
                        entity.isConcluded -> "CONCLUDED"
                        entity.isFrozen -> "FROZEN"
                        entity.isFilledUnconcluded -> "FILLED (UNCONCLUDED)"
                        else -> "ACTIVE"
                    }
                    val orderStateColor = when {
                        entity.isConcluded -> TextSecondary
                        entity.isFrozen -> FieryRed
                        entity.isFilledUnconcluded -> WhaleGold
                        else -> MintlayerGreen
                    }
                    val giveScaleUnknown = !entity.giveCurrencyLabel.equals("ML", ignoreCase = true) && entity.giveDecimals == null
                    val askScaleUnknown = !entity.askCurrencyLabel.equals("ML", ignoreCase = true) && entity.askDecimals == null
                    EntityMetricBox {
                        EntityKv("PAIR", "${entity.giveCurrencyLabel} → ${entity.askCurrencyLabel}", MintlayerGreen)
                        EntityKv("ORDER STATUS", orderStateLabel, orderStateColor)
                        EntityKv("REMAINING / INITIAL GIVE", "${entity.remainingGive} / ${entity.initiallyGiven}", TextPrimary)
                        EntityKv("REMAINING / INITIAL ASK", "${entity.remainingAsk} / ${entity.initiallyAsked}", NeonCyan)
                        if (giveScaleUnknown || askScaleUnknown) {
                            EntityKv("TOKEN PRECISION", "UNKNOWN (UNISSUED • RAW ATOMS)", WhaleGold)
                        }
                        EntityKv("FILL PROGRESS / NONCE", "${String.format(Locale.US, "%.1f%%", entity.fillPercent)} filled • nonce ${entity.nonceDisplay}", WhaleGold)
                    }
                    ExpandableRawMetadataDrawer(
                        label = "CONCLUDE KEY & ORDER METADATA",
                        expanded = drawerExpanded,
                        onToggle = { drawerExpanded = !drawerExpanded }
                    ) {
                        EntityKv("CONCLUDE DESTINATION", entity.concludeDestination, NeonCyan, onClick = entity.concludeDestination.takeIf { it.startsWith("mtc1") }?.let { a -> { onLookupQuery(a) } })
                    }
                }

                is ExplorerEntityResult.Transaction -> {
                    Button(
                        onClick = { onInspectTx(entity.tx) },
                        colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("OPEN FULL TRANSACTION VIEWER", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
private fun EntityMetricBox(content: @Composable () -> Unit) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

@Composable
private fun EntityKv(label: String, value: String, color: Color, onClick: (() -> Unit)? = null) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = if (onClick != null) Modifier.fillMaxWidth().clickable { onClick() } else Modifier.fillMaxWidth()
    ) {
        Text(label, color = TextMuted, fontFamily = RobotoMonoFontFamily, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
        Text(value, color = color, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ExpandableRawMetadataDrawer(
    label: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        color = ObsidianBackground,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 40.dp)
                    .clickable { onToggle() }
                    .testTag("explorer_metadata_drawer_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "Toggle Metadata",
                    tint = NeonCyan
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                    content()
                }
            }
        }
    }
}
