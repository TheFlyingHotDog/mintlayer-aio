package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.MintlayerNetwork
import com.example.data.model.Trade
import com.example.data.model.WalletLabelType
import com.example.ui.components.DexBridgeVenueBadge
import com.example.ui.components.ExchangeBadge
import com.example.ui.components.MobileBlockExplorerHost
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.WalletLabelBadge
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.formatTimeAgo
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeChipShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import java.util.Locale

@Composable
fun SurveillanceFeedScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val intelHubSubTab by viewModel.intelHubSubTab.collectAsStateWithLifecycle()
    var explorerMode by rememberSaveable { mutableIntStateOf(0) } // 0: Built-In Block Explorer, 2: Core Releases
    var explorerRbbSection by rememberSaveable { mutableIntStateOf(0) } // 0: Live GitHub & Progress, 2: Protocol Deliverables

    LaunchedEffect(intelHubSubTab) {
        if (intelHubSubTab == 2) {
            explorerMode = 2
            viewModel.setIntelHubSubTab(0)
        }
    }

    LaunchedEffect(explorerMode) {
        if (explorerMode == 2) {
            viewModel.syncRoadmapAndCoreReleases()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("surveillance_feed_screen")
    ) {
        // Clean 2-tab inline mode bar matching MY WALLET | ADDRESS BOOK and DELEGATE & POOLS | POOL OPERATOR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(0, "BLOCK EXPLORER", "feed_explorer_mode_btn"),
                Triple(2, "CORE RELEASES", "feed_rbb_github_mode_btn")
            ).forEach { (idx, label, tag) ->
                val selected = explorerMode == idx
                val accent = if (idx == 2) WhaleGold else NeonCyan
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) accent else SurfaceDark)
                        .border(
                            width = 1.dp,
                            color = if (selected) accent else BorderSubtle,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { explorerMode = idx }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag(tag)
                ) {
                    Text(
                        text = label,
                        color = if (selected) OnAccentPrimary else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        softWrap = true
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.7f))

        if (explorerMode == 2) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    Triple(0, "LIVE GITHUB & PROGRESS", "explorer_rbb_live_btn"),
                    Triple(2, "PROTOCOL DELIVERABLES", "explorer_rbb_deliverables_btn")
                ).forEach { (sec, lbl, tag) ->
                    val active = explorerRbbSection == sec
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 38.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (active) WhaleGold.copy(alpha = 0.22f) else SurfaceElevated)
                            .border(
                                width = 1.dp,
                                color = if (active) WhaleGold else BorderSubtle,
                                shape = RoundedCornerShape(7.dp)
                            )
                            .clickable { explorerRbbSection = sec }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag(tag)
                    ) {
                        Text(
                            text = lbl,
                            color = if (active) WhaleGold else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = if (active) FontWeight.Black else FontWeight.Bold,
                            fontSize = 11.sp,
                            maxLines = Int.MAX_VALUE
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.6f))
            RoadmapAndTeamScreen(
                viewModel = viewModel,
                selectedSection = explorerRbbSection,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("explorer_tab_scroll_container")
            ) {
                MobileBlockExplorerHost(viewModel = viewModel)
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }
}

@Composable
internal fun CompactSideBySideOrderCard(
    trade: Trade,
    isBuyColumn: Boolean,
    savedWalletMap: Map<String, TrackedWalletEntity>,
    nowMs: Long,
    onInspectWallet: (String) -> Unit
) {
    val accentColor = if (isBuyColumn) MintlayerGreen else FieryRed
    val savedEntity = savedWalletMap[trade.makerTakerWallet.lowercase()]
    val effectiveLabel = if (savedEntity != null) {
        WalletLabelType.fromCategoryString(savedEntity.category)
    } else {
        trade.walletLabel
    }

    val canInspectTradeWallet = MintlayerNetwork.isMainnetAddress(trade.makerTakerWallet)
    val spacing = currentCardSpacing()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .clickable(enabled = canInspectTradeWallet) { onInspectWallet(trade.makerTakerWallet) }
            .testTag("split_trade_card_${trade.id}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
        border = CardDefaults.outlinedCardBorder().copy(
            width = AppThemeBorderWidth,
            brush = SolidColor(
                if (trade.isWhale) WhaleGold.copy(alpha = 0.65f)
                else accentColor.copy(alpha = 0.4f)
            )
        )
    ) {
        @OptIn(ExperimentalLayoutApi::class)
        Column(
            modifier = Modifier.padding(
                start = spacing.subCardPadding,
                end = spacing.subCardPadding,
                top = spacing.subCardPadding,
                bottom = spacing.subCardPadding + 4.dp
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.itemRowVerticalPadding)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (trade.dexOrBridgeVenue != null) {
                        DexBridgeVenueBadge(venue = trade.dexOrBridgeVenue)
                    } else {
                        ExchangeBadge(exchange = trade.exchange)
                    }
                }
                Text(
                    text = "$${String.format(Locale.US, "%.4f", trade.price)}",
                    color = accentColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "${if (isBuyColumn) "+" else "-"}${String.format(Locale.US, "%,.0f", trade.amount)} ML",
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "$${String.format(Locale.US, "%,.0f", trade.totalUsd)}",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                WalletLabelBadge(
                    labelType = effectiveLabel,
                    compact = true,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (trade.isWhale) {
                        Text(
                            text = "WHALE",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                    Text(
                        text = formatTimeAgo(trade.timestamp, nowMs),
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.widthIn(min = 56.dp)
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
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
                        .testTag("compact_proof_tier_${trade.id}")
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
                            .testTag("compact_block_height_${trade.id}")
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

            TapToCopyIdentifier(
                rawValue = trade.makerTakerWallet,
                copyLabel = if (canInspectTradeWallet) "Wallet Address" else "Execution Venue",
                color = NeonCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                isBech32m = canInspectTradeWallet,
                showPillBackground = true,
                pillBackgroundColor = SurfaceElevated,
                pillBorderColor = accentColor.copy(alpha = 0.55f)
            )
        }
    }
}
