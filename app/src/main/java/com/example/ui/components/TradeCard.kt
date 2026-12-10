package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MintlayerNetwork
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletLabelType
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeChipShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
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
fun TradeCard(
    trade: Trade,
    isSaved: Boolean,
    effectiveWalletLabel: WalletLabelType = trade.walletLabel,
    nowMs: Long = System.currentTimeMillis(),
    onInspectWallet: (String) -> Unit,
    onToggleSaveWallet: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isBuy = trade.type == TradeType.BUY
    val typeColor = if (isBuy) MintlayerGreen else FieryRed
    val hasOnChainWallet = MintlayerNetwork.isMainnetAddress(trade.makerTakerWallet)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("trade_card_${trade.id}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            width = AppThemeBorderWidth,
            brush = SolidColor(
                if (trade.isWhale) WhaleGold.copy(alpha = 0.55f) else BorderSubtle
            )
        )
    ) {
        Column(
            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Row 1: Compact Badges (Side, Exchange, Entity Label, Whale, Verified) + Time
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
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
                                containerColor = typeColor.copy(alpha = 0.22f),
                                accentColor = typeColor,
                                cornerRadius = AppThemeChipCornerRadius,
                                isSelected = true
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = if (isBuy) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                            contentDescription = null,
                            tint = typeColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = trade.type.label,
                            color = typeColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true
                        )
                    }

                    if (trade.dexOrBridgeVenue != null) {
                        DexBridgeVenueBadge(
                            venue = trade.dexOrBridgeVenue,
                            modifier = Modifier.testTag("dex_bridge_badge_${trade.id}")
                        )
                    } else {
                        ExchangeBadge(exchange = trade.exchange)
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(enabled = hasOnChainWallet) { onInspectWallet(trade.makerTakerWallet) }
                    ) {
                        WalletLabelBadge(
                            labelType = effectiveWalletLabel,
                            compact = true
                        )
                    }

                    if (trade.isWhale) {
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

                    val isMempool = trade.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true)
                    val tierColor = when {
                        isMempool -> WhaleGold
                        trade.originProofTier.equals("CROSS_CHAIN_BRIDGE", ignoreCase = true) -> NeonCyan
                        trade.originProofTier.equals("AGGREGATE_MARKET_FEED", ignoreCase = true) -> MintlayerGreen
                        else -> MintlayerGreen
                    }
                    val tierShortLabel = when {
                        isMempool -> "MEMPOOL"
                        trade.originProofTier.equals("CROSS_CHAIN_BRIDGE", ignoreCase = true) -> "BRIDGE"
                        trade.originProofTier.equals("AGGREGATE_MARKET_FEED", ignoreCase = true) -> "ON-CHAIN DEX"
                        else -> "CONFIRMED"
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(AppThemeChipShape)
                            .appTheme3dGlossPill(
                                containerColor = tierColor.copy(alpha = 0.18f),
                                accentColor = tierColor,
                                cornerRadius = AppThemeChipCornerRadius,
                                isSelected = isMempool
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("proof_tier_badge_${trade.id}")
                    ) {
                        Text(
                            text = tierShortLabel,
                            color = tierColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true
                        )
                    }

                    val blockHeight = trade.confirmedBlockHeight
                    if (blockHeight != null && !isMempool) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(AppThemeChipShape)
                                .background(SurfaceDark)
                                .border(AppThemeBorderWidth, BorderSubtle, AppThemeChipShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("confirmed_block_height_${trade.id}")
                        ) {
                            Text(
                                text = "#$blockHeight",
                                color = TextSecondary,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                                fontFamily = RobotoMonoFontFamily,
                                softWrap = true
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.CenterEnd,
                    modifier = Modifier.requiredWidthIn(min = 56.dp)
                ) {
                    Text(
                        text = formatTimeAgo(trade.timestamp, nowMs),
                        fontSize = 14.sp,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true,
                        textAlign = TextAlign.End,
                        modifier = Modifier.requiredWidthIn(min = 56.dp)
                    )
                }
            }

            // Row 2: Compact Single-Row Amount + Price + Total USD
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    AssetPairIconBadge(
                        primarySymbol = "ML",
                        secondarySymbol = "USDT",
                        iconSize = 18.dp,
                        modifier = Modifier.testTag("trade_pair_icon_${trade.id}")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${String.format(Locale.US, "%,.2f", trade.amount)} ML",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true,
                        modifier = Modifier
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Text(
                        text = "@ $${String.format(Locale.US, "%.5f", trade.price)}",
                        fontSize = 14.sp,
                        color = typeColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        softWrap = true
                    )
                    Text(
                        text = "($${String.format(Locale.US, "%,.2f", trade.totalUsd)})",
                        fontSize = 14.sp,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        softWrap = true
                    )
                }
            }

            // Row 3: Carved 3D Sunken Wallet / Execution Source Strip + Inspect / Star Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .appTheme3dSunkenWell(
                        accentColor = if (isSaved && hasOnChainWallet) WhaleGold else typeColor,
                        cornerRadius = 6.dp
                    )
                    .padding(
                        start = 8.dp,
                        end = if (hasOnChainWallet) 2.dp else 8.dp,
                        top = if (hasOnChainWallet) 0.dp else 4.dp,
                        bottom = if (hasOnChainWallet) 0.dp else 4.dp
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    TapToCopyIdentifier(
                        rawValue = trade.makerTakerWallet,
                        copyLabel = if (hasOnChainWallet) "Wallet Address" else "Execution Venue",
                        color = if (isSaved && hasOnChainWallet) WhaleGold else TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = if (isSaved && hasOnChainWallet) FontWeight.Bold else FontWeight.Medium,
                        isBech32m = hasOnChainWallet,
                        modifier = Modifier.testTag("copy_trade_wallet_${trade.id}")
                    )
                }

                if (hasOnChainWallet) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onInspectWallet(trade.makerTakerWallet) }
                                .padding(horizontal = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Visibility,
                                contentDescription = "Inspect Wallet",
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { onToggleSaveWallet(trade.makerTakerWallet) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("star_wallet_${trade.makerTakerWallet}")
                        ) {
                            Icon(
                                imageVector = if (isSaved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = if (isSaved) "Untrack Wallet" else "Track Wallet",
                                tint = if (isSaved) WhaleGold else TextMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}