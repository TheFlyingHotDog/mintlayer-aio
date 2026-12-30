package com.example.ui.dialogs

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MintlayerNetwork
import com.example.data.model.PoolDelegatorItem
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.rememberCopyHighlightState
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
import java.util.Locale

private fun copyRawBech32mToClipboard(context: Context, label: String, rawValue: String) {
    val copied = com.example.ui.components.copyPlainTextToClipboardSafe(context, label, rawValue)
    Toast.makeText(
        context,
        if (copied) "Copied full $label" else "Unable to copy $label",
        Toast.LENGTH_SHORT
    ).show()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StakingPoolDetailBottomSheet(
    pool: StakingPoolLeaderboardEntry,
    delegators: List<PoolDelegatorItem>,
    isLoadingDelegators: Boolean,
    spotPriceUsd: Double,
    onDismiss: () -> Unit,
    onTrackWallet: (String) -> Unit
) {
    BackHandler { onDismiss() }

    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val statusColor = when {
        pool.isDecommissioned || pool.statusLabel == "DECOMMISSIONED" || pool.statusLabel == "OVERSATURATED" || pool.saturationPercent >= 100.0 -> FieryRed
        pool.statusLabel == "NEAR SATURATION" || pool.saturationPercent >= 85.0 -> WhaleGold
        pool.statusLabel == "OPTIMAL YIELD" -> MintlayerGreen
        else -> NeonCyan
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("staking_pool_detail_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(statusColor.copy(alpha = 0.18f))
                                .border(1.dp, statusColor, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = pool.statusLabel,
                                color = statusColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceElevated)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "RANK #${pool.rank} • MAINNET API v2",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 14.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = pool.poolName,
                        color = TextPrimary,
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp,
                        softWrap = true
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("close_pool_detail_sheet_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Staking Pool Sheet",
                        tint = TextSecondary
                    )
                }
            }

            if (pool.isDecommissioned) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(FieryRed.copy(alpha = 0.16f))
                        .border(1.dp, FieryRed, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .testTag("pool_sheet_decommissioned_banner")
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = "Decommissioned Pool Warning",
                        tint = FieryRed,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "This Staking Pool has been DECOMMISSIONED on-chain (0.00% APY, 0 blocks produced). Delegators must initiate a ~7,200-block LockThenTransfer Maturity Lock withdrawal and redelegate to an active pool.",
                        color = FieryRed,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Operational Telemetry Box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Verified,
                        contentDescription = null,
                        tint = MintlayerGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "OPERATIONAL POS TELEMETRY & REWARD ECONOMICS",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                SheetMetricLine(
                    label = "Net Delegator APY",
                    value = if (pool.isDecommissioned) "0.00% (Decommissioned)" else "${String.format(Locale.US, "%.2f%%", pool.effectiveApyPercent)} Net APY",
                    accent = if (pool.isDecommissioned) FieryRed else MintlayerGreen
                )
                val verifiedDlgCount = if (!isLoadingDelegators && delegators.isNotEmpty()) {
                    delegators.size
                } else {
                    pool.delegatorCount
                }
                SheetMetricLine(
                    label = "Verified Pool Delegations",
                    value = verifiedDlgCount?.let { "$it Delegation(s) on Mainnet" }
                        ?: if (isLoadingDelegators) "Syncing /pool/{id}/delegations..." else "0 Active Delegations",
                    accent = NeonCyan
                )
                SheetMetricLine(
                    label = "Total Staked Balance",
                    value = "${String.format(Locale.US, "%,.0f", pool.totalStakedMl)} ML (≈ $${String.format(Locale.US, "%,.0f", pool.totalStakedMl * spotPriceUsd)})",
                    accent = TextPrimary
                )
                SheetMetricLine(
                    label = "Operator Pledge vs Delegated",
                    value = "${String.format(Locale.US, "%,.0f", pool.operatorPledgeMl)} ML Pledge • ${String.format(Locale.US, "%,.0f", pool.delegatedBalanceMl)} ML Delegated",
                    accent = NeonCyan
                )
                SheetMetricLine(
                    label = "Pool Saturation Level",
                    value = "${com.example.ui.components.formatPoolOpsSaturationPct(pool.saturationPercent)} of Protocol Cap",
                    accent = when {
                        pool.saturationPercent >= 100.0 -> FieryRed
                        pool.saturationPercent >= 85.0 -> WhaleGold
                        else -> MintlayerGreen
                    }
                )
                SheetMetricLine(
                    label = "Operator Margin & Block Cost",
                    value = "${String.format(Locale.US, "%.1f%%", pool.marginPercent)} Margin Ratio • ${String.format(Locale.US, "%.1f", pool.costPerBlockMl)} ML Cost/Block",
                    accent = WhaleGold
                )

                // Operator Pledge vs Delegated Split Bar
                val totalDenom = (pool.operatorPledgeMl + pool.delegatedBalanceMl).coerceAtLeast(1.0)
                val pledgeFrac = (pool.operatorPledgeMl / totalDenom).toFloat().coerceIn(0.04f, 0.96f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(ObsidianBackground)
                ) {
                    Box(Modifier.weight(pledgeFrac).fillMaxHeight().background(NeonCyan))
                    Box(Modifier.weight((1f - pledgeFrac).coerceAtLeast(0.04f)).fillMaxHeight().background(MintlayerGreen))
                }
            }

            // Cryptographic Keys & Bech32m Identifiers
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, NeonCyan.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "CRYPTOGRAPHIC KEYS & BECH32M IDENTIFIERS",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                Bech32mCopyableField(
                    title = "STAKING POOL ID (mpool1)",
                    displayedValue = formatBech32mIdentifier(pool.poolId, bech32mMode),
                    accent = NeonCyan,
                    copyTestTag = "copy_pool_sheet_pool_id",
                    onCopy = { copyRawBech32mToClipboard(context, "Staking Pool ID", pool.poolId) }
                )

                Bech32mCopyableField(
                    title = "VRF PUBLIC KEY (mvrfpk1)",
                    displayedValue = if (pool.vrfPublicKey.isNotBlank()) {
                        formatBech32mIdentifier(pool.vrfPublicKey, bech32mMode)
                    } else {
                        "Syncing /api/v2/pool/{id}..."
                    },
                    accent = PurpleAccent,
                    copyTestTag = "copy_pool_sheet_vrf_key",
                    onCopy = {
                        if (pool.vrfPublicKey.isNotBlank()) {
                            copyRawBech32mToClipboard(context, "VRF Public Key", pool.vrfPublicKey)
                        }
                    }
                )

                Bech32mCopyableField(
                    title = "DECOMMISSION DESTINATION (mtc1)",
                    displayedValue = if (pool.decommissionDestination.isNotBlank()) {
                        formatBech32mIdentifier(pool.decommissionDestination, bech32mMode)
                    } else {
                        "Syncing /api/v2/pool/{id}..."
                    },
                    accent = WhaleGold,
                    copyTestTag = "copy_pool_sheet_decomm_addr",
                    onCopy = {
                        if (pool.decommissionDestination.isNotBlank()) {
                            copyRawBech32mToClipboard(context, "Decommission Destination", pool.decommissionDestination)
                        }
                    }
                )

                if (MintlayerNetwork.isMainnetAddress(pool.decommissionDestination)) {
                    Surface(
                        color = WhaleGold.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, WhaleGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onTrackWallet(pool.decommissionDestination) }
                            .testTag("pool_sheet_track_operator_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = "Track Pool Operator Wallet",
                                tint = WhaleGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "TRACK POOL OPERATOR WALLET IN LIVE TRACKER",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }

            // Pool Delegations List (mdelg1)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(12.dp)
                    .testTag("pool_sheet_delegators_section"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Groups,
                            contentDescription = null,
                            tint = MintlayerGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "POOL DELEGATIONS (mdelg1...)",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp,
                            softWrap = true
                        )
                    }

                    Text(
                        text = "${pool.delegatorCount ?: delegators.size} Total",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        softWrap = true
                    )
                }

                if (isLoadingDelegators && delegators.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = NeonCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Syncing Mainnet pool delegations (/pool/{id}/delegations)...",
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                    }
                } else if (delegators.isEmpty()) {
                    Text(
                        text = "0 Delegations returned by Mintlayer Mainnet API v2 (/pool/{id}/delegations). Zero synthetic delegators.",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                } else {
                    delegators.forEachIndexed { idx, dlg ->
                        if (idx > 0) {
                            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .testTag("pool_delegator_row_$idx"),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "${String.format(Locale.US, "%,.1f", dlg.stakedAmountMl)} ML (≈ $${String.format(Locale.US, "%,.0f", dlg.stakedAmountMl * spotPriceUsd)})",
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "${String.format(Locale.US, "%.2f%%", dlg.poolSharePercent)} Pool Share",
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                            }

                            TapToCopyIdentifier(
                                rawValue = dlg.delegationId,
                                prefixLabel = "DELEGATION:",
                                copyLabel = "Delegation ID",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("copy_delegator_id_$idx")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TapToCopyIdentifier(
                                    rawValue = dlg.spendDestination,
                                    prefixLabel = "SPEND DEST:",
                                    copyLabel = "Spend Destination",
                                    color = WhaleGold,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    fillWidth = false,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                        .testTag("copy_delegator_spend_dest_$idx")
                                )

                                Surface(
                                    color = NeonCyan.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.65f)),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable { onTrackWallet(dlg.spendDestination) }
                                        .testTag("track_delegator_wallet_$idx")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "TRACK",
                                            color = NeonCyan,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetMetricLine(
    label: String,
    value: String,
    accent: Color
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 14.sp,
            softWrap = true
        )
        Text(
            text = value,
            color = accent,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

@Composable
private fun Bech32mCopyableField(
    title: String,
    displayedValue: String,
    accent: Color,
    copyTestTag: String,
    onCopy: () -> Unit
) {
    val (justCopied, triggerHighlight) = rememberCopyHighlightState()
    val activeAccent = if (justCopied) MintlayerGreen else accent
    val boxShape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(boxShape)
            .background(if (justCopied) MintlayerGreen.copy(alpha = 0.18f) else ObsidianBackground)
            .border(
                width = 1.dp,
                color = if (justCopied) MintlayerGreen.copy(alpha = 0.75f) else BorderSubtle,
                shape = boxShape
            )
            .clickable {
                onCopy()
                triggerHighlight()
            }
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag(copyTestTag),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = if (justCopied) MintlayerGreen else TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (justCopied) "✓ COPIED" else "TAP TO COPY",
                color = if (justCopied) MintlayerGreen else TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }
        Text(
            text = displayedValue,
            color = activeAccent,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        )
    }
}
