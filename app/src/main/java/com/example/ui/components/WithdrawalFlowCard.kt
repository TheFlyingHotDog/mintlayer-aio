package com.example.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Output
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExchangeFlow
import com.example.data.model.FlowType
import com.example.data.model.MintlayerNetwork
import com.example.data.model.WalletLabelType
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeChipShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WithdrawalFlowCard(
    flow: ExchangeFlow,
    isSaved: Boolean,
    effectiveDestLabel: WalletLabelType = flow.destinationWalletLabel,
    spotPriceUsd: Double = 0.0,
    isLiveSyncedPrice: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    onInspectWallet: (String) -> Unit,
    onToggleSaveWallet: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val resolvedTotalUsd = when {
        flow.totalUsd <= 0.0001 && spotPriceUsd > 0.00001 -> flow.amount * spotPriceUsd
        isLiveSyncedPrice && spotPriceUsd > 0.00001 -> flow.amount * spotPriceUsd
        else -> flow.totalUsd
    }
    val isInternalSweep = flow.isInternalCexSweep
    val isDeposit = flow.isExternalCexDeposit
    val flowAccentColor = when {
        isInternalSweep -> WhaleGold
        flow.exchange == null || !flow.isExternalCexFlow -> MintlayerGreen
        isDeposit -> FieryRed
        else -> NeonCyan
    }
    val flowBadgeText = when {
        isInternalSweep -> "INTERNAL SWEEP"
        flow.exchange == null || !flow.isExternalCexFlow -> "ON-CHAIN TX"
        isDeposit -> "CEX DEPOSIT"
        else -> "CEX EXIT"
    }
    val canInspectSource = MintlayerNetwork.isMainnetAddress(flow.sourceAddress)
    val canInspectDest = MintlayerNetwork.isMainnetAddress(flow.destinationAddress)
    val venueShort = flow.exchange?.shortName ?: "MAINNET"

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("withdrawal_card_${flow.id}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            width = AppThemeBorderWidth,
            brush = SolidColor(
                if (flow.isWhale) WhaleGold.copy(alpha = 0.55f) else BorderSubtle
            )
        )
    ) {
        Column(
            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Row 1: Compact Badges (Direction, Exchange, Route Labels, Whale, Verified) + Time
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(AppThemeChipShape)
                            .appTheme3dGlossPill(
                                containerColor = flowAccentColor.copy(alpha = 0.22f),
                                accentColor = flowAccentColor,
                                cornerRadius = AppThemeChipCornerRadius,
                                isSelected = true
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Output,
                            contentDescription = null,
                            tint = flowAccentColor,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = flowBadgeText,
                            color = flowAccentColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true
                        )
                    }

                    if (flow.dexOrBridgeVenue != null) {
                        DexBridgeVenueBadge(
                            venue = flow.dexOrBridgeVenue,
                            modifier = Modifier.testTag("dex_bridge_flow_badge_${flow.id}")
                        )
                    }
                    if (flow.dexOrBridgeVenue == null || flow.exchange != null) {
                        ExchangeBadge(exchange = flow.exchange)
                    }

                    WalletLabelBadge(
                        labelType = flow.sourceWalletLabel,
                        compact = true
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .size(12.dp)
                    )
                    WalletLabelBadge(
                        labelType = effectiveDestLabel,
                        compact = true
                    )

                    if (flow.isWhale) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(AppThemeChipShape)
                                .appTheme3dGlossPill(
                                    containerColor = WhaleGold.copy(alpha = 0.24f),
                                    accentColor = WhaleGold,
                                    cornerRadius = AppThemeChipCornerRadius,
                                    isSelected = true
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "WHALE",
                                color = WhaleGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                softWrap = true
                            )
                        }
                    }

                    val flowIsMempool = flow.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true)
                    val flowTierColor = when {
                        flowIsMempool -> WhaleGold
                        flow.originProofTier.equals("CROSS_CHAIN_BRIDGE", ignoreCase = true) -> NeonCyan
                        flow.originProofTier.equals("AGGREGATE_MARKET_FEED", ignoreCase = true) -> TextSecondary
                        else -> MintlayerGreen
                    }
                    val flowTierLabel = when {
                        flowIsMempool -> "MEMPOOL"
                        flow.originProofTier.equals("CROSS_CHAIN_BRIDGE", ignoreCase = true) -> "BRIDGE"
                        flow.originProofTier.equals("AGGREGATE_MARKET_FEED", ignoreCase = true) -> "MARKET FEED"
                        else -> "CONFIRMED"
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(AppThemeChipShape)
                            .appTheme3dGlossPill(
                                containerColor = flowTierColor.copy(alpha = 0.18f),
                                accentColor = flowTierColor,
                                cornerRadius = AppThemeChipCornerRadius,
                                isSelected = flowIsMempool
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("flow_proof_tier_badge_${flow.id}")
                    ) {
                        Text(
                            text = flowTierLabel,
                            color = flowTierColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true
                        )
                    }

                    val flowBlockHeight = flow.confirmedBlockHeight
                    if (flowBlockHeight != null && !flowIsMempool) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(AppThemeChipShape)
                                .background(SurfaceDark)
                                .border(AppThemeBorderWidth, BorderSubtle, AppThemeChipShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("flow_block_height_${flow.id}")
                        ) {
                            Text(
                                text = "#$flowBlockHeight",
                                color = TextSecondary,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                fontFamily = RobotoMonoFontFamily,
                                softWrap = true
                            )
                        }
                    }
                }

                Text(
                    text = formatTimeAgo(flow.timestamp, nowMs),
                    fontSize = 14.sp,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    softWrap = true,
                    modifier = Modifier
                )
            }

            // Row 2: Compact Amount + USD + Destination Tag + Star Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoinOrTokenIcon(
                            symbol = "ML",
                            size = 19.dp,
                            testTag = "flow_ml_icon_${flow.id}"
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${String.format(Locale.US, "%,.2f", flow.amount)} ML",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true,
                            modifier = Modifier
                        )
                    }

                    Text(
                        text = "($${String.format(Locale.US, "%,.2f", resolvedTotalUsd)})",
                        fontSize = 14.sp,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )

                    flow.destinationTag?.takeIf { it.isNotBlank() }?.let { tag ->
                        Text(
                            text = "• $tag",
                            fontSize = 14.sp,
                            color = PurpleAccent,
                            fontWeight = FontWeight.Medium,
                            softWrap = true,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }

                if (canInspectDest) {
                    IconButton(
                        onClick = { onToggleSaveWallet(flow.destinationAddress) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("save_exit_wallet_${flow.destinationAddress}")
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = if (isSaved) "Untrack Wallet" else "Save Wallet for Tracking",
                            tint = if (isSaved) WhaleGold else TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Row 3: Carved 3D Sunken FROM & TO Transfer Box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .appTheme3dSunkenWell(
                        accentColor = if (isSaved) WhaleGold else flowAccentColor,
                        cornerRadius = 7.dp
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Inline FROM Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(enabled = canInspectSource) { onInspectWallet(flow.sourceAddress) }
                            .padding(end = 6.dp, top = 2.dp, bottom = 2.dp)
                            .testTag("inspect_flow_source_${flow.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "FROM ($venueShort):",
                            fontSize = 14.sp,
                            color = TextMuted,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Medium,
                            softWrap = true
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        TapToCopyIdentifier(
                            rawValue = flow.sourceAddress,
                            copyLabel = "Source Address",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            isBech32m = canInspectSource,
                            modifier = Modifier.testTag("copy_flow_source_${flow.id}")
                        )
                    }
                }

                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)

                // Inline TO Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(enabled = canInspectDest) { onInspectWallet(flow.destinationAddress) }
                            .padding(end = 6.dp, top = 2.dp, bottom = 2.dp)
                            .testTag("inspect_flow_dest_${flow.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "TO (${effectiveDestLabel.shortLabel}):",
                            fontSize = 14.sp,
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            softWrap = true
                        )
                        if (canInspectDest) {
                            Icon(
                                imageVector = Icons.Outlined.Visibility,
                                contentDescription = "Surveil Wallet",
                                tint = NeonCyan,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        TapToCopyIdentifier(
                            rawValue = flow.destinationAddress,
                            copyLabel = "Target Address",
                            color = if (isSaved) WhaleGold else TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            isBech32m = canInspectDest,
                            modifier = Modifier.testTag("copy_flow_dest_${flow.id}")
                        )
                    }
                }
            }
        }
    }
}
