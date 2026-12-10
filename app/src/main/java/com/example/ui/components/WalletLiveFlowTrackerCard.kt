package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.example.data.model.DelegationFilterConfig
import com.example.data.model.HdDerivedAddressInfo
import com.example.data.model.NetworkStakingStatusStats
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.data.model.WalletCoinFlowEvent
import com.example.data.model.WalletDelegationInfo
import com.example.data.model.WalletFlowCategory
import com.example.data.model.WalletScopeMode
import com.example.data.model.WalletSummary
import com.example.data.model.computeStakingStatusStats
import com.example.data.model.formatBech32mIdentifier
import com.example.data.model.formatEmbeddedBech32mInText
import com.example.data.model.projectForDelegationFilter
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceHighlight
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface

/**
 * Full live Wallet Tracking & Coin Flow Telemetry Panel:
 * - Total coins controlled across all derived addresses in the UTXO HD wallet cluster (Liquid + Staked + Locked)
 * - Complete per-derived-address breakdown (Liquid, Staked, Locked, Received, Sent)
 * - Staking status, exact staked ML amount, number of delegations (mdelg1...) & delegated pools (mpool1...)
 * - Live Canvas visual of ML coin flows when sending, receiving, and staking
 * - Full human-readable descriptions of where coins are coming from and going to (zero '...' truncation)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WalletLiveFlowTrackerCard(
    wallet: WalletSummary,
    currentPriceUsd: Double,
    isStreaming: Boolean,
    onSelectCounterpartyWallet: (String) -> Unit,
    onToggleSaveWallet: (WalletSummary) -> Unit,
    onRequestLinkDerivedAddress: (() -> Unit)? = null,
    focusedSection: Int = 0,
    delegationFilterConfig: DelegationFilterConfig = DelegationFilterConfig(),
    onUpdateDelegationMinMl: (Double) -> Unit = {},
    onSetHideZeroDelegations: (Boolean) -> Unit = {},
    onResetDelegationFilter: () -> Unit = {},
    networkStakingStats: NetworkStakingStatusStats? = null,
    walletScopeMode: WalletScopeMode = WalletScopeMode.HD_CLUSTER,
    onSelectScopeMode: (WalletScopeMode) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val totalUsdControl = wallet.totalControlledMl * currentPriceUsd
    val projection = remember(wallet, delegationFilterConfig) {
        wallet.projectForDelegationFilter(delegationFilterConfig)
    }
    val stakingStats = remember(wallet, currentPriceUsd) {
        wallet.computeStakingStatusStats(currentPriceUsd)
    }

    val receivingFlows = remember(projection.filteredLiveFlows) {
        projection.filteredLiveFlows.filter {
            it.flowCategory == WalletFlowCategory.RECEIVED ||
                it.flowCategory == WalletFlowCategory.UNSTAKED
        }
    }
    val externalSendingFlows = remember(projection.filteredLiveFlows) {
        projection.filteredLiveFlows.filter { it.flowCategory == WalletFlowCategory.SENT }
    }
    val stakingAndInternalFlows = remember(projection.filteredLiveFlows) {
        projection.filteredLiveFlows.filter {
            it.flowCategory == WalletFlowCategory.STAKED ||
                it.flowCategory == WalletFlowCategory.UNSTAKED ||
                it.flowCategory == WalletFlowCategory.INTERNAL_HD_CHANGE
        }
    }

    val totalReceivedMl = remember(wallet.totalReceivedMl, wallet.liveFlows) {
        if (wallet.totalReceivedMl > 0.0) {
            wallet.totalReceivedMl
        } else {
            wallet.liveFlows.filter {
                it.flowCategory == WalletFlowCategory.RECEIVED ||
                    it.flowCategory == WalletFlowCategory.UNSTAKED
            }.sumOf { it.amountMl }
        }
    }
    val totalSentMl = remember(wallet.totalSentMl, wallet.derivedAddresses, wallet.liveFlows) {
        if (wallet.totalSentMl > 0.0 || wallet.derivedAddresses.isNotEmpty()) {
            wallet.totalSentMl
        } else {
            wallet.liveFlows.filter { it.flowCategory == WalletFlowCategory.SENT }.sumOf { it.amountMl }
        }
    }

    var selectedHdNodeAddress by remember(wallet.address, projection.filteredDerivedAddresses) {
        val defaultSeed = projection.filteredDerivedAddresses.firstOrNull { it.hopDepth == 0 }?.address
            ?: projection.filteredDerivedAddresses.firstOrNull()?.address
            ?: wallet.address
        mutableStateOf(defaultSeed)
    }

    var selectedFlowFilter by remember { mutableStateOf(0) } // 0 = All, 1 = Received, 2 = Sent, 3 = Delegations/HD
    val displayedFlows = remember(
        projection.filteredLiveFlows,
        receivingFlows,
        externalSendingFlows,
        stakingAndInternalFlows,
        selectedFlowFilter
    ) {
        when (selectedFlowFilter) {
            1 -> receivingFlows
            2 -> externalSendingFlows
            3 -> stakingAndInternalFlows
            else -> projection.filteredLiveFlows
        }
    }

    val spacing = currentCardSpacing()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("wallet_live_flow_tracker_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(NeonCyan.copy(alpha = 0.45f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            // 1. Header: Active Tracked Wallet Identity & Full Bech32m Address
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Hub,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        if (focusedSection <= 0) {
                            Text(
                                text = "WALLET BALANCE & STAKING SUMMARY",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                        Text(
                            text = wallet.nickname ?: wallet.walletLabel.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            softWrap = true
                        )
                    }
                }

                IconButton(
                    onClick = { onToggleSaveWallet(wallet) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("toggle_save_focused_wallet_btn")
                ) {
                    Icon(
                        imageVector = if (wallet.isSaved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (wallet.isSaved) "Saved in Watchlist" else "Save to Watchlist",
                        tint = if (wallet.isSaved) WhaleGold else TextMuted,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            if (focusedSection <= 0) {
                // 1B. 1-Tap Wallet Scope Toggle: Carved 3D Sunken Track + Raised 3D Keycaps
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .appTheme3dSunkenWell(
                            containerColor = SurfaceElevated,
                            accentColor = NeonCyan,
                            cornerRadius = 8.dp
                        )
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WalletScopeMode.entries.forEach { scopeOption ->
                            val isSelected = walletScopeMode == scopeOption
                            val accent = if (scopeOption == WalletScopeMode.HD_CLUSTER) NeonCyan else WhaleGold
                            val btnTag = if (scopeOption == WalletScopeMode.HD_CLUSTER) {
                                "wallet_scope_hd_cluster_btn"
                            } else {
                                "wallet_scope_single_address_btn"
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .appTheme3dGlossPill(
                                        containerColor = if (isSelected) accent.copy(alpha = 0.24f) else SurfaceDark,
                                        accentColor = accent,
                                        cornerRadius = 7.dp,
                                        isSelected = isSelected
                                    )
                                    .clickable { onSelectScopeMode(scopeOption) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp)
                                    .testTag(btnTag)
                            ) {
                                Text(
                                    text = scopeOption.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) accent else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                            }
                        }
                    }
                    Text(
                        text = walletScopeMode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }

                if (!wallet.bech32mChecksumValid && !wallet.bech32mDiagnosticMessage.isNullOrBlank()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wallet_bech32m_invalid_banner"),
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = FieryRed.copy(alpha = 0.16f)),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(FieryRed.copy(alpha = 0.7f))
                        )
                    ) {
                        Text(
                            text = "⚠️ ${wallet.bech32mDiagnosticMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Full Readable Address Carved 3D Sunken Box (Zero Truncation)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .appTheme3dSunkenWell(
                            containerColor = SurfaceElevated,
                            accentColor = NeonCyan,
                            cornerRadius = 8.dp
                        )
                        .padding(spacing.subCardPadding)
                ) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WalletLabelBadge(
                            labelType = wallet.walletLabel,
                            compact = false
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val (reportCopied, triggerReportHighlight) = rememberCopyHighlightState()
                            val reportAccent = if (reportCopied) MintlayerGreen else WhaleGold
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .appTheme3dGlossPill(
                                        containerColor = reportAccent.copy(alpha = 0.24f),
                                        accentColor = reportAccent,
                                        cornerRadius = 6.dp,
                                        isSelected = true
                                    )
                                    .clickable {
                                        val report = buildString {
                                            appendLine("=== MINTLAYER MAINNET WALLET DOSSIER ===")
                                            appendLine("Entity: ${wallet.nickname ?: wallet.walletLabel.displayName} (${wallet.walletLabel.shortLabel})")
                                            appendLine("Scope: ${wallet.activeScopeMode.shortLabel}")
                                            appendLine("Primary Address: ${wallet.address}")
                                            appendLine("Total Controlled: ${String.format("%,.2f", wallet.totalControlledMl)} ML (≈ $${String.format("%,.2f", totalUsdControl)} USD)")
                                            appendLine("• Liquid Spendable: ${String.format("%,.2f", wallet.liquidBalanceMl)} ML (${wallet.spendableUtxoCount} Spendable UTXOs)")
                                            val filteredNote = if (projection.hiddenDelegationsCount > 0) " [${projection.hiddenDelegationsCount} filtered out]" else ""
                                            appendLine("• Delegated Balance: ${String.format("%,.2f", wallet.stakedBalanceMl)} ML (${projection.activeVisibleDelegationCount} Active Delegations)$filteredNote")
                                            appendLine("• Net Staking Rewards: +${String.format("%,.2f", wallet.netStakingRewardsMl)} ML")
                                            appendLine("• Time-Locked UTXO: ${String.format("%,.2f", wallet.lockedBalanceMl)} ML (${wallet.lockedUtxoCount} Locked UTXOs)")
                                            appendLine("• HD Cluster Addresses: ${projection.filteredDerivedAddresses.size.coerceAtLeast(1)}")
                                        }.trim()
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("Mintlayer Wallet Dossier", report))
                                        Toast.makeText(context, "Copied full wallet dossier report!", Toast.LENGTH_SHORT).show()
                                        triggerReportHighlight()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("copy_wallet_dossier_report_btn")
                            ) {
                                Text(
                                    text = if (reportCopied) "✓ REPORT COPIED" else "COPY REPORT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (reportCopied) MintlayerGreen else WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    TapToCopyIdentifier(
                        rawValue = wallet.address,
                        copyLabel = "Wallet Address",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        showPillBackground = true,
                        pillBackgroundColor = SurfaceElevated,
                        pillBorderColor = BorderSubtle,
                        modifier = Modifier.testTag("wallet_tracker_primary_address_text")
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = formatEmbeddedBech32mInText(wallet.classificationReason, bech32mMode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            } else {
                // Compact 1-Row Active Address Strip for Focused Sub-Views (Staking / HD Cluster / Live Flows)
                TapToCopyIdentifier(
                    rawValue = wallet.address,
                    copyLabel = "Wallet Address",
                    color = NeonCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    showPillBackground = true,
                    pillBackgroundColor = SurfaceElevated,
                    pillBorderColor = BorderSubtle,
                    modifier = Modifier.testTag("wallet_tracker_primary_address_text")
                )
            }

            // 2. TOTAL COINS IN CONTROL OF WALLET (Liquid + Staked + Locked)
            if (focusedSection == 0 || focusedSection < 0) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .appThemeTactileSurface(shape = AppThemeSubCardShape)
                    .testTag("wallet_total_controlled_card"),
                shape = AppThemeSubCardShape,
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(MintlayerGreen.copy(alpha = 0.5f))
                )
            ) {
                Column(
                    modifier = Modifier.padding(
                        start = spacing.subCardPadding,
                        end = spacing.subCardPadding,
                        top = spacing.subCardPadding,
                        bottom = spacing.subCardPadding + 4.dp
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = MintlayerGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "TOTAL COINS CONTROLLED BY WALLET",
                                style = MaterialTheme.typography.labelSmall,
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }

                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = "Verified Balance",
                            tint = NeonCyan,
                            modifier = Modifier.size(14.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CoinOrTokenIcon(
                            symbol = "ML",
                            size = 26.dp,
                            testTag = "wallet_total_ml_icon"
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${String.format("%,.2f", wallet.totalControlledMl)} ML",
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            softWrap = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("wallet_total_controlled_amount")
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "≈ $${String.format("%,.2f", totalUsdControl)} USD",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true
                        )
                        Text(
                            text = wallet.dataSourceLabel.substringBefore(" ("),
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            softWrap = true
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (wallet.utxoCrossChecked) {
                        val auditAccent = if (wallet.utxoZeroAtomDrift) MintlayerGreen else NeonCyan
                        val lockBreakdownParts = buildList {
                            add("${wallet.spendableUtxoCount} Spendable")
                            add("${wallet.lockedUtxoCount} Locked")
                            if (wallet.timelockUtxoCount > 0) add("${wallet.timelockUtxoCount} Timelock")
                            if (wallet.htlcUtxoCount > 0) add("${wallet.htlcUtxoCount} HTLC")
                        }.joinToString(" • ")

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .appTheme3dSunkenWell(
                                    containerColor = SurfaceDark,
                                    accentColor = auditAccent,
                                    cornerRadius = 7.dp
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .semantics(mergeDescendants = true) {}
                                .testTag("wallet_utxo_reconciliation_banner"),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "✓ ${wallet.utxoReconciliationBadge}",
                                style = MaterialTheme.typography.labelSmall,
                                color = auditAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                            Text(
                                text = "API v2 /spendable-utxos & /all-utxos: $lockBreakdownParts",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                    } else {
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    // Proportional Balance Bar (Liquid vs Staked vs Locked)
                    val total = wallet.totalControlledMl.coerceAtLeast(1.0)
                    val liquidRatio = if (wallet.liquidBalanceMl > 0.0) (wallet.liquidBalanceMl / total).toFloat().coerceIn(0.05f, 1f) else 0f
                    val stakedRatio = if (wallet.stakedBalanceMl > 0.0) (wallet.stakedBalanceMl / total).toFloat().coerceIn(0.05f, 1f) else 0f
                    val lockedRatio = if (wallet.lockedBalanceMl > 0.0) (wallet.lockedBalanceMl / total).toFloat().coerceIn(0.05f, 1f) else 0f

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .appTheme3dSunkenWell(
                                containerColor = SurfaceDark,
                                accentColor = MintlayerGreen,
                                cornerRadius = 5.dp
                            )
                    ) {
                        if (liquidRatio > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(liquidRatio.coerceAtLeast(0.05f))
                                    .fillMaxHeight()
                                    .background(NeonCyan)
                            )
                        }
                        if (stakedRatio > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(stakedRatio.coerceAtLeast(0.05f))
                                    .fillMaxHeight()
                                    .background(MintlayerGreen)
                            )
                        }
                        if (lockedRatio > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(lockedRatio.coerceAtLeast(0.05f))
                                    .fillMaxHeight()
                                    .background(WhaleGold)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Stacked Breakdown Rows
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val delegatedRowLabel = if (wallet.delegations.any { it.isPoolOperatorPledge }) {
                            "DELEGATED + POOL PLEDGE"
                        } else {
                            "DELEGATED BALANCE"
                        }
                        val allSummaryRows = listOf(
                            Triple("LIQUID SPENDABLE", "${String.format("%,.2f", wallet.liquidBalanceMl)} ML", NeonCyan),
                            Triple(delegatedRowLabel, "${String.format("%,.2f", wallet.stakedBalanceMl)} ML", MintlayerGreen),
                            Triple("NET STAKING REWARDS", "+${String.format("%,.2f", wallet.netStakingRewardsMl)} ML", MintlayerGreen),
                            Triple("LOCKED ML (MATURITY LOCK)", "${String.format("%,.2f", wallet.lockedBalanceMl)} ML", WhaleGold),
                            Triple("TOTAL RECEIVED", "+${String.format("%,.2f", totalReceivedMl)} ML", MintlayerGreen),
                            Triple("TOTAL SENT (EXT)", "-${String.format("%,.2f", totalSentMl)} ML", FieryRed),
                            Triple(
                                if (wallet.activeScopeMode == WalletScopeMode.SINGLE_ADDRESS) "UTXO SET VERIFIED" else "DERIVED HD ADDRS",
                                if (wallet.activeScopeMode == WalletScopeMode.SINGLE_ADDRESS) {
                                    "${wallet.spendableUtxoCount} Spendable • ${wallet.lockedUtxoCount} Locked"
                                } else {
                                    "${projection.filteredDerivedAddresses.size.coerceAtLeast(1)} Addrs • ${wallet.spendableUtxoCount} UTXOs"
                                },
                                PurpleAccent
                            )
                        )
                        allSummaryRows.forEachIndexed { idx, (rowTitle, rowValue, rowColor) ->
                            if (idx == 4) {
                                HorizontalDivider(
                                    color = BorderSubtle,
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .appTheme3dSunkenWell(
                                        containerColor = SurfaceDark,
                                        accentColor = rowColor,
                                        cornerRadius = 6.dp
                                    )
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(rowColor)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = rowTitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = rowColor,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = true,
                                        modifier = Modifier
                                    )
                                }
                                Text(
                                    text = rowValue,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (idx == 6) PurpleAccent else TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.5.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                            }
                        }
                    }

                    // Per-Address Liquid Spendable Breakdown Ledger
                    val liquidSourceNodes = remember(wallet.derivedAddresses, wallet.address, wallet.liquidBalanceMl) {
                        val baseNodes = if (wallet.derivedAddresses.isNotEmpty()) {
                            wallet.derivedAddresses
                        } else if (wallet.liquidBalanceMl > 0.0) {
                            listOf(
                                HdDerivedAddressInfo(
                                    address = wallet.address,
                                    roleLabel = "Primary Seed Address",
                                    liquidBalanceMl = wallet.liquidBalanceMl,
                                    hopDepth = 0,
                                    discoveryDirection = "SEED"
                                )
                            )
                        } else {
                            emptyList()
                        }
                        baseNodes
                            .filter { it.liquidBalanceMl > 0.0 }
                            .sortedByDescending { it.liquidBalanceMl }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .appTheme3dSunkenWell(
                                containerColor = SurfaceDark,
                                accentColor = NeonCyan,
                                cornerRadius = 8.dp
                            )
                            .padding(10.dp)
                            .testTag("wallet_per_address_liquid_breakdown"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "LIQUID SPENDABLE BY HD ADDRESS (${liquidSourceNodes.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                            Text(
                                text = "Sum: ${formatExactLiquidMl(wallet.liquidBalanceMl)} ML",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }

                        if (liquidSourceNodes.isEmpty()) {
                            Text(
                                text = "0.00 ML liquid spendable across ${projection.filteredDerivedAddresses.size.coerceAtLeast(1)} verified HD address(es).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        } else {
                            liquidSourceNodes.forEachIndexed { lIdx, lNode ->
                                val pctOfLiquid = if (wallet.liquidBalanceMl > 0.0) {
                                    ((lNode.liquidBalanceMl / wallet.liquidBalanceMl) * 100.0).coerceIn(0.0, 100.0)
                                } else {
                                    100.0
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(SurfaceElevated)
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("liquid_breakdown_row_${lIdx + 1}"),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = formatEmbeddedBech32mInText(lNode.roleLabel, bech32mMode).uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (lNode.hopDepth == 0) WhaleGold else NeonCyan,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                        Text(
                                            text = "${formatExactLiquidMl(lNode.liquidBalanceMl)} ML (${String.format(java.util.Locale.US, "%.1f", pctOfLiquid)}%)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextPrimary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                    }
                                    TapToCopyIdentifier(
                                        rawValue = lNode.address,
                                        copyLabel = "Liquid Spendable HD Address #${lIdx + 1}",
                                        color = TextSecondary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("copy_liquid_breakdown_addr_${lIdx + 1}")
                                    )
                                }
                            }
                        }
                    }

                    if (wallet.mls01Tokens.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceDark)
                                .border(1.dp, WhaleGold.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(10.dp)
                                .testTag("wallet_mls01_tokens_section"),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "MLS-01 TOKEN BALANCES (${wallet.mls01Tokens.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                            wallet.mls01Tokens.forEachIndexed { tIdx, token ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(SurfaceElevated)
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("mls01_token_row_$tIdx"),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            modifier = Modifier.padding(end = 8.dp)
                                        ) {
                                            CoinOrTokenIcon(
                                                symbol = token.symbol.ifBlank { "MLS-01" },
                                                tokenId = token.tokenId,
                                                iconUrl = token.iconUrl,
                                                size = 22.dp,
                                                testTag = "wallet_mls01_token_icon_$tIdx"
                                            )
                                            Text(
                                                text = token.symbol.ifBlank { "MLS-01" },
                                                color = WhaleGold,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp
                                            )
                                        }
                                        Text(
                                            text = "${String.format(java.util.Locale.US, "%,.4f", token.spendableBalance)} Spendable" +
                                                (if (token.lockedBalance > 0.0) " • ${String.format(java.util.Locale.US, "%,.4f", token.lockedBalance)} Locked" else ""),
                                            color = TextPrimary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                    }
                                    TapToCopyIdentifier(
                                        rawValue = token.tokenId,
                                        prefixLabel = "TOKEN ID:",
                                        copyLabel = "MLS-01 Token ID",
                                        color = NeonCyan,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            // 2B. UTXO HD WALLET ADDRESSES LIST
            if (focusedSection == 2 || focusedSection < 0) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .appThemeTactileSurface(shape = AppThemeSubCardShape)
                    .testTag("wallet_hd_derived_addresses_card"),
                shape = AppThemeSubCardShape,
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(NeonCyan.copy(alpha = 0.5f))
                )
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                            Text(
                                text = "HD WALLET ADDRESSES (${projection.filteredDerivedAddresses.size.coerceAtLeast(1)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Text(
                                text = "Linked wallet addresses, change outputs, and staking destinations",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (onRequestLinkDerivedAddress != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .appTheme3dGlossPill(
                                        containerColor = MintlayerGreen.copy(alpha = 0.22f),
                                        accentColor = MintlayerGreen,
                                        cornerRadius = 6.dp,
                                        isSelected = true
                                    )
                                    .clickable { onRequestLinkDerivedAddress() }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("link_derived_hd_address_btn")
                            ) {
                                Text(
                                    text = "+ LINK HD",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }

                    val derivedList = if (projection.filteredDerivedAddresses.isNotEmpty()) {
                        projection.filteredDerivedAddresses
                    } else {
                        listOf(
                            HdDerivedAddressInfo(
                                address = wallet.address,
                                roleLabel = "Primary Seed Address",
                                liquidBalanceMl = wallet.liquidBalanceMl,
                                lockedBalanceMl = wallet.lockedBalanceMl,
                                stakedBalanceMl = wallet.stakedBalanceMl,
                                totalReceivedMl = totalReceivedMl,
                                totalSentMl = totalSentMl,
                                txCount = projection.filteredLiveFlows.size,
                                hopDepth = 0,
                                discoveryDirection = "SEED"
                            )
                        )
                    }

                    val activeBalanceDerivedList = remember(derivedList) {
                        derivedList.filter {
                            it.liquidBalanceMl > 0.0 ||
                                it.lockedBalanceMl > 0.0 ||
                                it.stakedBalanceMl > 0.0 ||
                                it.hopDepth == 0
                        }
                    }
                    val hasHistoricalZeroBalanceNodes = activeBalanceDerivedList.isNotEmpty() &&
                        activeBalanceDerivedList.size < derivedList.size
                    var showOnlyActiveBalanceHdNodes by remember(wallet.address, derivedList.size, activeBalanceDerivedList.size) {
                        mutableStateOf(derivedList.size > 4 && hasHistoricalZeroBalanceNodes)
                    }
                    val displayedDerivedRows = if (showOnlyActiveBalanceHdNodes && hasHistoricalZeroBalanceNodes) {
                        activeBalanceDerivedList
                    } else {
                        derivedList
                    }

                    if (hasHistoricalZeroBalanceNodes) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val activeChipSelected = showOnlyActiveBalanceHdNodes
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (activeChipSelected) NeonCyan.copy(alpha = 0.2f) else SurfaceDark)
                                    .border(
                                        1.dp,
                                        if (activeChipSelected) NeonCyan else BorderSubtle,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .clickable { showOnlyActiveBalanceHdNodes = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("hd_cluster_active_only_chip")
                            ) {
                                Text(
                                    text = "ACTIVE BALANCE (${activeBalanceDerivedList.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activeChipSelected) NeonCyan else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }

                            val allChipSelected = !showOnlyActiveBalanceHdNodes
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (allChipSelected) PurpleAccent.copy(alpha = 0.2f) else SurfaceDark)
                                    .border(
                                        1.dp,
                                        if (allChipSelected) PurpleAccent else BorderSubtle,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .clickable { showOnlyActiveBalanceHdNodes = false }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("hd_cluster_all_nodes_chip")
                            ) {
                                Text(
                                    text = "ALL HD ADDRS (${derivedList.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (allChipSelected) PurpleAccent else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }

                    displayedDerivedRows.forEachIndexed { idx, derived ->
                        DerivedHdAddressRowItem(
                            index = idx + 1,
                            derived = derived,
                            clusterTotalControlledMl = wallet.totalControlledMl,
                            allDerivedNodes = derivedList,
                            isSelectedInTree = derived.address.equals(selectedHdNodeAddress, ignoreCase = true),
                            currentPriceUsd = currentPriceUsd,
                            onSelectInTree = {
                                selectedHdNodeAddress = derived.address
                            },
                            onSelectAddress = onSelectCounterpartyWallet,
                            onCopyAddress = { addr ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Derived HD Address", addr))
                                Toast.makeText(context, "Copied derived HD address #${idx + 1}", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }
            }

            // 3. STAKING & DELEGATIONS SECTION
            if (focusedSection == 1 || focusedSection < 0) {
            val rawHistoricalDelegations = remember(wallet.delegations) {
                wallet.delegations.filter { it.isHistoricalUnstaked || it.stakedAmountMl <= 0.0 }
            }
            val hasUnstakedHistory = rawHistoricalDelegations.isNotEmpty() || wallet.totalUnstakedMl > 0.0
            val presetThresholds = remember { setOf(0.0, 1.0, 10.0, 100.0, 1000.0) }
            val isNonPresetCustomAmount = delegationFilterConfig.minAmountMl > 0.0 &&
                delegationFilterConfig.minAmountMl !in presetThresholds
            var isCustomExpanded by remember(isNonPresetCustomAmount) {
                mutableStateOf(isNonPresetCustomAmount)
            }
            var customMinInput by remember(delegationFilterConfig.minAmountMl) {
                val initStr = if (delegationFilterConfig.minAmountMl > 0.0) {
                    if (delegationFilterConfig.minAmountMl % 1.0 == 0.0) {
                        delegationFilterConfig.minAmountMl.toLong().toString()
                    } else {
                        delegationFilterConfig.minAmountMl.toString()
                    }
                } else {
                    ""
                }
                mutableStateOf(initStr)
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wallet_staking_delegation_card"),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(
                        when {
                            wallet.hasStakedCoins -> PurpleAccent.copy(alpha = 0.55f)
                            hasUnstakedHistory -> WhaleGold.copy(alpha = 0.45f)
                            else -> BorderSubtle
                        }
                    )
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Layers,
                                contentDescription = null,
                                tint = when {
                                    wallet.hasStakedCoins -> MintlayerGreen
                                    hasUnstakedHistory -> WhaleGold
                                    else -> TextMuted
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "STAKING & DELEGATIONS",
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    wallet.hasStakedCoins -> MintlayerGreen
                                    hasUnstakedHistory -> WhaleGold
                                    else -> TextMuted
                                },
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    when {
                                        wallet.hasStakedCoins -> MintlayerGreen.copy(alpha = 0.2f)
                                        hasUnstakedHistory -> WhaleGold.copy(alpha = 0.2f)
                                        else -> SurfaceDark
                                    }
                                )
                                .border(
                                    1.dp,
                                    when {
                                        wallet.hasStakedCoins -> MintlayerGreen
                                        hasUnstakedHistory -> WhaleGold
                                        else -> BorderSubtle
                                    },
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = when {
                                    wallet.hasStakedCoins -> "DELEGATING ACTIVE"
                                    hasUnstakedHistory -> "WITHDRAWN HISTORY"
                                    else -> "0 DELEGATED"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    wallet.hasStakedCoins -> MintlayerGreen
                                    hasUnstakedHistory -> WhaleGold
                                    else -> TextMuted
                                },
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (networkStakingStats != null) {
                        NetworkStakingStatusStrip(stats = networkStakingStats)
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    WalletStakingStatusTelemetryCard(
                        stats = stakingStats,
                        projection = projection
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Persistent Small / Unused Delegation Filter Bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceDark)
                            .border(
                                1.dp,
                                if (delegationFilterConfig.isActive) NeonCyan.copy(alpha = 0.55f) else BorderSubtle,
                                RoundedCornerShape(8.dp)
                            )
                            .padding(10.dp)
                            .testTag("delegation_filter_bar"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FilterList,
                                    contentDescription = null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "FILTER SMALL / UNUSED DELEGATIONS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }

                            if (projection.hiddenDelegationsCount > 0 || delegationFilterConfig.isActive) {
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(WhaleGold.copy(alpha = 0.20f))
                                        .border(1.dp, WhaleGold.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
                                        .clickable {
                                            isCustomExpanded = false
                                            customMinInput = ""
                                            onResetDelegationFilter()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("delegation_hidden_notice_pill"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${projection.hiddenDelegationsCount} Hidden (${delegationFilterConfig.describeActiveRule()}) • SHOW ALL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = WhaleGold,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            }
                        }

                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val chipSpecs = listOf(
                                Triple(
                                    "ALL",
                                    !delegationFilterConfig.isActive && !isCustomExpanded,
                                    "delegation_filter_chip_all"
                                ) to {
                                    isCustomExpanded = false
                                    customMinInput = ""
                                    onResetDelegationFilter()
                                },
                                Triple(
                                    "HIDE 0 ML",
                                    delegationFilterConfig.hideZeroBalance && delegationFilterConfig.minAmountMl <= 0.0 && !isCustomExpanded,
                                    "delegation_filter_chip_hide_zero"
                                ) to {
                                    isCustomExpanded = false
                                    onSetHideZeroDelegations(true)
                                },
                                Triple(
                                    "< 1 ML",
                                    delegationFilterConfig.minAmountMl == 1.0 && !isCustomExpanded,
                                    "delegation_filter_chip_lt_1"
                                ) to {
                                    isCustomExpanded = false
                                    onUpdateDelegationMinMl(1.0)
                                },
                                Triple(
                                    "< 10 ML",
                                    delegationFilterConfig.minAmountMl == 10.0 && !isCustomExpanded,
                                    "delegation_filter_chip_lt_10"
                                ) to {
                                    isCustomExpanded = false
                                    onUpdateDelegationMinMl(10.0)
                                },
                                Triple(
                                    "< 100 ML",
                                    delegationFilterConfig.minAmountMl == 100.0 && !isCustomExpanded,
                                    "delegation_filter_chip_lt_100"
                                ) to {
                                    isCustomExpanded = false
                                    onUpdateDelegationMinMl(100.0)
                                },
                                Triple(
                                    "< 1,000 ML",
                                    delegationFilterConfig.minAmountMl == 1000.0 && !isCustomExpanded,
                                    "delegation_filter_chip_lt_1000"
                                ) to {
                                    isCustomExpanded = false
                                    onUpdateDelegationMinMl(1000.0)
                                },
                                Triple(
                                    if (isNonPresetCustomAmount) {
                                        "CUSTOM (< ${String.format(java.util.Locale.US, "%,.2f", delegationFilterConfig.minAmountMl).removeSuffix(".00")} ML)"
                                    } else {
                                        "CUSTOM"
                                    },
                                    isCustomExpanded || isNonPresetCustomAmount,
                                    "delegation_filter_chip_custom"
                                ) to {
                                    isCustomExpanded = !isCustomExpanded
                                }
                            )

                            chipSpecs.forEach { (meta, onClickAction) ->
                                val (chipLabel, isSelected, tag) = meta
                                val chipAccent = if (isSelected) NeonCyan else TextSecondary
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) NeonCyan.copy(alpha = 0.20f) else SurfaceElevated)
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) NeonCyan else BorderSubtle,
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable { onClickAction() }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag(tag),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSelected) TextPrimary else chipAccent,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            }
                        }

                        if (isCustomExpanded || isNonPresetCustomAmount) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customMinInput,
                                    onValueChange = { raw ->
                                        customMinInput = raw.filter { ch -> ch.isDigit() || ch == '.' }
                                    },
                                    label = {
                                        Text(
                                            text = "Min Delegated ML",
                                            fontSize = 14.sp,
                                            fontFamily = RobotoMonoFontFamily
                                        )
                                    },
                                    placeholder = {
                                        Text(
                                            text = "e.g. 250",
                                            fontSize = 14.sp,
                                            fontFamily = RobotoMonoFontFamily
                                        )
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            val parsed = customMinInput.trim().toDoubleOrNull()
                                            if (parsed != null && parsed > 0.0) {
                                                onUpdateDelegationMinMl(parsed)
                                                focusManager.clearFocus()
                                            }
                                        }
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = NeonCyan,
                                        unfocusedBorderColor = BorderSubtle,
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("delegation_custom_min_input")
                                )

                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(NeonCyan)
                                        .clickable {
                                            val parsed = customMinInput.trim().toDoubleOrNull()
                                            if (parsed != null && parsed > 0.0) {
                                                onUpdateDelegationMinMl(parsed)
                                                focusManager.clearFocus()
                                            } else if (parsed != null && parsed <= 0.0) {
                                                onResetDelegationFilter()
                                                focusManager.clearFocus()
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                        .testTag("delegation_custom_apply_btn"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "APPLY",
                                        color = Color(0xFF002229),
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Hides empty or small delegations from this list while keeping your total Staked Balance 100% accurate.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            fontSize = 13.sp,
                            softWrap = true
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Clean 2-Column Stacked Summary Cards (Zero horizontal clipping or mid-word truncation)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("staking_summary_staked_balance_tile"),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "STAKED BALANCE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "${String.format("%,.2f", wallet.stakedBalanceMl)} ML",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (wallet.hasStakedCoins) MintlayerGreen else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("staking_summary_active_delegations_tile"),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "ACTIVE DELEGATIONS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "${projection.activeVisibleDelegationCount} Active",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("staking_summary_lifetime_tile"),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "LIFETIME STAKED / WITHDRAWN",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "+${String.format("%,.1f", wallet.totalStakedHistoricalMl)} ML",
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "-${String.format("%,.1f", wallet.totalUnstakedMl)} ML withdrawn",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    softWrap = true
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("staking_summary_withdrawn_hidden_tile"),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "WITHDRAWN & HIDDEN",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "${projection.withdrawnVisibleDelegationCount} Withdrawn",
                                    color = PurpleAccent,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "${projection.hiddenDelegationsCount} Hidden",
                                    color = TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (wallet.delegations.isEmpty()) {
                        Text(
                            text = "This wallet currently has 0 ML staked across 0 active delegations. All ${String.format("%,.2f", wallet.totalControlledMl)} ML are available in your spendable balance.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                    } else if (projection.visibleDelegations.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceDark)
                                .border(1.dp, WhaleGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "All ${wallet.delegations.size} delegation(s) are below your active filter (${delegationFilterConfig.describeActiveRule()}). Your total Staked Balance (${String.format("%,.2f", wallet.stakedBalanceMl)} ML) remains accurate.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                fontSize = 14.sp
                            )
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(WhaleGold.copy(alpha = 0.22f))
                                    .border(1.dp, WhaleGold, RoundedCornerShape(8.dp))
                                    .clickable {
                                        isCustomExpanded = false
                                        customMinInput = ""
                                        onResetDelegationFilter()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                    .testTag("delegation_empty_filter_reset_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "SHOW ALL DELEGATIONS (${wallet.delegations.size})",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    } else {
                        Text(
                            text = if (wallet.hasStakedCoins) {
                                "This wallet has delegated ${String.format("%,.2f", wallet.stakedBalanceMl)} ML across ${projection.activeVisibleDelegationCount} visible active delegation(s) staked to ${projection.visiblePoolCount.coerceAtLeast(1)} Mintlayer Mainnet staking pool(s)" +
                                    (if (projection.withdrawnVisibleDelegationCount > 0) " (+${projection.withdrawnVisibleDelegationCount} withdrawn delegation(s))" else "") +
                                    (if (projection.hiddenDelegationsCount > 0) " [${projection.hiddenDelegationsCount} small/unused hidden]:" else ":")
                            } else {
                                "This wallet currently has 0.00 ML active delegated balance, with ${projection.withdrawnVisibleDelegationCount} withdrawn delegation(s) shown across ${projection.visiblePoolCount.coerceAtLeast(1)} Mintlayer Mainnet staking pool(s):"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 14.sp
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            projection.visibleDelegations.forEachIndexed { idx, dlg ->
                                DelegationRowItem(
                                    index = idx + 1,
                                    delegation = dlg,
                                    currentPriceUsd = currentPriceUsd
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val walletCalculatorPools = remember(wallet.delegations) {
                wallet.delegations
                    .filter { it.poolId.isNotBlank() }
                    .distinctBy { it.poolId.lowercase() }
                    .mapIndexed { idx, dlg ->
                        StakingPoolLeaderboardEntry(
                            rank = idx + 1,
                            poolId = dlg.poolId,
                            poolName = dlg.poolName.ifBlank { "Pool ${dlg.poolId.take(12)}" },
                            operatorAddress = dlg.spendDestination,
                            totalStakedMl = dlg.poolTotalStakedMl.coerceAtLeast(dlg.stakedAmountMl),
                            operatorPledgeMl = dlg.poolOperatorPledgeMl,
                            marginPercent = dlg.poolMarginPercent,
                            effectiveApyPercent = dlg.poolEffectiveApyPercent,
                            saturationPercent = dlg.poolSaturationPercent,
                            delegatorCount = null,
                            statusLabel = dlg.poolStatusLabel.ifBlank { "ACTIVE POOL" },
                            costPerBlockMl = dlg.poolCostPerBlockMl,
                            delegatedBalanceMl = (dlg.poolTotalStakedMl - dlg.poolOperatorPledgeMl).coerceAtLeast(0.0),
                            isDecommissioned = dlg.isPoolDecommissioned
                        )
                    }
            }
            if (walletCalculatorPools.isNotEmpty()) {
                StakingPoolLeaderboardAndCalculatorCard(
                    pools = walletCalculatorPools,
                    spotPriceUsd = currentPriceUsd,
                    initialStakeMl = (if (wallet.stakedBalanceMl >= 10_000.0) wallet.stakedBalanceMl else wallet.totalControlledMl).coerceAtLeast(40_000.0),
                    focusedWalletLabel = wallet.nickname?.takeIf { it.isNotBlank() } ?: "Focused Wallet",
                    onInspectWallet = onSelectCounterpartyWallet,
                    showLeaderboard = false
                )
            }
            }

            // 4. LIVE VISUALS OF ML COIN FLOW (SENDING & RECEIVING)
            if (focusedSection == 3 || focusedSection < 0) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wallet_live_coin_flow_visual_card"),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(NeonCyan.copy(alpha = 0.4f))
                )
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "LIVE COIN FLOW TOPOLOGY",
                            style = MaterialTheme.typography.labelMedium,
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )

                        Text(
                            text = if (isStreaming) "LIVE STREAM" else "SNAPSHOT",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isStreaming) MintlayerGreen else WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Interactive / Live Canvas Conduit Graph for this specific wallet
                    WalletCoinFlowCanvas(
                        incomingFlows = receivingFlows,
                        outgoingFlows = externalSendingFlows + stakingAndInternalFlows,
                        totalControlledMl = wallet.totalControlledMl,
                        isStreaming = isStreaming,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceDark)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Receiving vs External Sending vs Staked Totals (Stacked Full-Width Rows)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(MintlayerGreen.copy(alpha = 0.12f))
                                .border(1.dp, MintlayerGreen.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "RECEIVED (${receivingFlows.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "+${String.format("%,.2f", totalReceivedMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(FieryRed.copy(alpha = 0.12f))
                                .border(1.dp, FieryRed.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SENT (${externalSendingFlows.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "-${String.format("%,.2f", totalSentMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(PurpleAccent.copy(alpha = 0.14f))
                                .border(1.dp, PurpleAccent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "DELEGATED (${projection.activeVisibleDelegationCount})",
                                style = MaterialTheme.typography.labelMedium,
                                color = PurpleAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${String.format("%,.2f", wallet.stakedBalanceMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "WALLET COIN FLOWS LEDGER (ALL HD ADDRESSES)",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Flow Direction Filter Dropdown Menu (Replaces 4 horizontal buttons)
                    val filterItems = listOf(
                        Triple(0, "ALL FLOWS (${projection.filteredLiveFlows.size})", NeonCyan),
                        Triple(1, "RECEIVED IN (${receivingFlows.size})", MintlayerGreen),
                        Triple(2, "SENT OUT (${externalSendingFlows.size})", FieryRed),
                        Triple(3, "DELEGATIONS & HD (${stakingAndInternalFlows.size})", PurpleAccent)
                    )
                    val (_, activeFlowLabel, activeFlowColor) = filterItems.firstOrNull { it.first == selectedFlowFilter } ?: filterItems.first()
                    var showFlowFilterDropdown by remember { mutableStateOf(false) }

                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(activeFlowColor.copy(alpha = 0.16f))
                                .border(1.dp, activeFlowColor.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                .clickable { showFlowFilterDropdown = true }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("wallet_flow_filter_dropdown_btn"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "FILTER: $activeFlowLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = activeFlowColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Default.ExpandMore,
                                contentDescription = "Select Flow Filter",
                                tint = activeFlowColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showFlowFilterDropdown,
                            onDismissRequest = { showFlowFilterDropdown = false },
                            modifier = Modifier
                                .widthIn(min = 280.dp, max = 364.dp)
                                .background(SurfaceElevated)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        ) {
                            filterItems.forEach { (idx, label, color) ->
                                val isSel = selectedFlowFilter == idx
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            color = if (isSel) color else TextPrimary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                    },
                                    trailingIcon = if (isSel) {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = color,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        selectedFlowFilter = idx
                                        showFlowFilterDropdown = false
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (displayedFlows.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "No matching on-chain transactions found for this filter across the discovered HD wallet addresses.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    fontSize = 14.sp
                                )
                            }
                        } else {
                            displayedFlows.forEach { flowEvent ->
                                WalletCoinFlowEventRow(
                                    event = flowEvent,
                                    onSelectCounterparty = onSelectCounterpartyWallet
                                )
                            }
                        }
                    }
                }
            }
            }

            // 5. COMPLETE WALLET INTELLIGENCE & ON-CHAIN TELEMETRY DOSSIER
            if (focusedSection == 0 || focusedSection < 0) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wallet_complete_intelligence_card"),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(WhaleGold.copy(alpha = 0.45f))
                )
            ) {
                val supplySharePct = (wallet.totalControlledMl / 218_360_000.0) * 100.0
                val netWalletFlowMl = totalReceivedMl - totalSentMl
                val verifiedCexWithdrawalsMl = wallet.totalWithdrawnFromExchanges.coerceAtLeast(0.0)
                val verifiedCexDepositsMl = wallet.totalDepositedToExchanges.coerceAtLeast(0.0)
                val netVerifiedExchangeFlowMl = verifiedCexWithdrawalsMl - verifiedCexDepositsMl
                val hasVerifiedCexActivity = verifiedCexWithdrawalsMl > 0.0 ||
                    verifiedCexDepositsMl > 0.0 ||
                    wallet.associatedExchanges.isNotEmpty() ||
                    wallet.associatedVenueLabels.isNotEmpty()
                val annualEstimatedYieldMl = stakingStats.estimatedAnnualYieldMl
                val annualEstimatedYieldUsd = stakingStats.estimatedAnnualYieldUsd
                val totalRecordedEvents = maxOf(
                    wallet.tradeCount,
                    wallet.liveFlows.size,
                    wallet.derivedAddresses.sumOf { it.txCount }
                )
                val totalFlowExitsAndInflows = maxOf(
                    wallet.withdrawalCount,
                    receivingFlows.size + externalSendingFlows.size + wallet.delegationCount
                )

                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "WALLET INTELLIGENCE & EXCHANGE TELEMETRY",
                        style = MaterialTheme.typography.labelSmall,
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // SECTION A: ON-CHAIN WALLET FLOWS (ALL EXTERNAL CLUSTER TRANSFERS)
                    Text(
                        text = "ON-CHAIN WALLET FLOWS (EXCL. INTERNAL HD CHANGE)",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                                .testTag("wallet_intel_onchain_inflows_box")
                        ) {
                            Text(
                                text = "VERIFIED INFLOWS",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "+${String.format(java.util.Locale.US, "%,.2f", totalReceivedMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Text(
                                text = "≈ $${String.format(java.util.Locale.US, "%,.2f", totalReceivedMl * currentPriceUsd)} USD",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                                .testTag("wallet_intel_onchain_outflows_box")
                        ) {
                            Text(
                                text = "VERIFIED OUTFLOWS",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "-${String.format(java.util.Locale.US, "%,.2f", totalSentMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (totalSentMl > 0.0) FieryRed else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Text(
                                text = "≈ $${String.format(java.util.Locale.US, "%,.2f", totalSentMl * currentPriceUsd)} USD",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceDark)
                            .padding(8.dp)
                            .testTag("wallet_intel_net_wallet_flow_box")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "NET WALLET FLOW",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            )
                            Text(
                                text = if (netWalletFlowMl >= 0.0) "Net Self-Custody" else "Net Outflow",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${if (netWalletFlowMl >= 0.0) "+" else ""}${String.format(java.util.Locale.US, "%,.2f", netWalletFlowMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (netWalletFlowMl >= 0.0) MintlayerGreen else FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            )
                            Text(
                                text = "≈ $${String.format(java.util.Locale.US, "%,.2f", kotlin.math.abs(netWalletFlowMl) * currentPriceUsd)} USD",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }

                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

                    // SECTION B: VERIFIED EXCHANGE & SWAP TELEMETRY (CEX VAULTS • DEX • HTLC • BRIDGE)
                    Text(
                        text = "ON-CHAIN SWAP & TRANSFER ACTIVITY",
                        style = MaterialTheme.typography.labelSmall,
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        softWrap = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                                .testTag("wallet_intel_cex_withdrawals_box")
                        ) {
                            Text(
                                text = "INCOMING TRANSFERS",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                softWrap = true
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${if (verifiedCexWithdrawalsMl > 0.0) "+" else ""}${String.format(java.util.Locale.US, "%,.2f", verifiedCexWithdrawalsMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (verifiedCexWithdrawalsMl > 0.0) MintlayerGreen else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                softWrap = true
                            )
                            Text(
                                text = if (verifiedCexWithdrawalsMl > 0.0) {
                                    "≈ $${String.format(java.util.Locale.US, "%,.2f", verifiedCexWithdrawalsMl * currentPriceUsd)} USD"
                                } else {
                                    "No recent inflows"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                softWrap = true
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                                .testTag("wallet_intel_cex_deposits_box")
                        ) {
                            Text(
                                text = "OUTGOING TRANSFERS",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                softWrap = true
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${if (verifiedCexDepositsMl > 0.0) "-" else ""}${String.format(java.util.Locale.US, "%,.2f", verifiedCexDepositsMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (verifiedCexDepositsMl > 0.0) FieryRed else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                softWrap = true
                            )
                            Text(
                                text = if (verifiedCexDepositsMl > 0.0) {
                                    "≈ $${String.format(java.util.Locale.US, "%,.2f", verifiedCexDepositsMl * currentPriceUsd)} USD"
                                } else {
                                    "No verified CEX sends"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceDark)
                            .padding(8.dp)
                            .testTag("wallet_intel_net_exchange_flow_box")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "NET EXCHANGE FLOW",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            )
                            Text(
                                text = when {
                                    !hasVerifiedCexActivity -> "0 Verified Venue Txs"
                                    netVerifiedExchangeFlowMl >= 0.0 -> "Net Venue Inflow"
                                    else -> "Net Venue Outflow"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${if (netVerifiedExchangeFlowMl > 0.0) "+" else ""}${String.format(java.util.Locale.US, "%,.2f", netVerifiedExchangeFlowMl)} ML",
                                style = MaterialTheme.typography.labelLarge,
                                color = when {
                                    !hasVerifiedCexActivity -> TextSecondary
                                    netVerifiedExchangeFlowMl >= 0.0 -> MintlayerGreen
                                    else -> FieryRed
                                },
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            )
                            Text(
                                text = "≈ $${String.format(java.util.Locale.US, "%,.2f", kotlin.math.abs(netVerifiedExchangeFlowMl) * currentPriceUsd)} USD",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }

                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

                    // SECTION C: STAKING YIELD, RECORDED ACTIVITY & CIRCULATING SHARE
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "DELEGATION YIELD (${String.format(java.util.Locale.US, "%.1f%%", stakingStats.effectiveNetApyPercent)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "+${String.format(java.util.Locale.US, "%,.2f", annualEstimatedYieldMl)} ML/yr",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (wallet.hasStakedCoins) MintlayerGreen else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Text(
                                text = "≈ $${String.format(java.util.Locale.US, "%,.2f", annualEstimatedYieldUsd)} USD/yr",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "RECORDED ACTIVITY",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (wallet.address.startsWith("ml1", ignoreCase = true)) {
                                    "${totalRecordedEvents} Trades • ${totalFlowExitsAndInflows} Exits"
                                } else {
                                    "${totalRecordedEvents} Txs • ${totalFlowExitsAndInflows} Flows"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Text(
                                text = "Active: ${formatTimeAgo(wallet.lastActiveTimestamp)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceDark)
                            .padding(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "CIRCULATING SHARE",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            )
                            Text(
                                text = "${projection.filteredDerivedAddresses.size.coerceAtLeast(1)} HD Addrs • ${projection.activeVisibleDelegationCount} Dlgs",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${String.format(java.util.Locale.US, "%.4f", supplySharePct)}% of Circulating Supply",
                            style = MaterialTheme.typography.labelLarge,
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier
                        )
                    }

                    val exDisplaySet = wallet.associatedExchanges
                        .flatMap { listOf(it.displayName.lowercase(), it.shortName.lowercase()) }
                        .toSet()
                    val extraVenuePills = wallet.associatedVenueLabels.filter { lbl ->
                        lbl.isNotBlank() && lbl.lowercase() !in exDisplaySet
                    }
                    if (wallet.associatedExchanges.isNotEmpty() || extraVenuePills.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                                .testTag("wallet_intel_associated_venues_box")
                        ) {
                            Text(
                                text = "ASSOCIATED EXCHANGES & VENUES",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                wallet.associatedExchanges.forEach { ex ->
                                    ExchangeBadge(exchange = ex)
                                }
                                extraVenuePills.forEach { venueLabel ->
                                    androidx.compose.material3.Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = WhaleGold.copy(alpha = 0.14f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, WhaleGold.copy(alpha = 0.45f))
                                    ) {
                                        Text(
                                            text = venueLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = WhaleGold,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            softWrap = true,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (wallet.notes.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "WALLET NOTES",
                                style = MaterialTheme.typography.labelSmall,
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = wallet.notes,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun DelegationRowItem(
    index: Int,
    delegation: WalletDelegationInfo,
    currentPriceUsd: Double
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val isHistorical = delegation.isHistoricalUnstaked || delegation.stakedAmountMl <= 0.0
    val badgeColor = when {
        delegation.isPoolOperatorPledge -> WhaleGold
        isHistorical -> WhaleGold
        else -> PurpleAccent
    }
    val badgeText = when {
        delegation.isPoolOperatorPledge -> "STAKING POOL PLEDGE #$index"
        isHistorical -> "WITHDRAWN DELEGATION #$index"
        else -> "ACTIVE DELEGATION #$index"
    }
    val cardTitle = when {
        delegation.isPoolOperatorPledge -> "Staking Pool Pledge #$index"
        isHistorical -> "Withdrawn Delegation #$index"
        else -> "Delegation #$index"
    }
    val formattedPoolId = formatBech32mIdentifier(delegation.poolId, bech32mMode)
    val hasDistinctPoolLabel = delegation.poolName.isNotBlank() &&
        !delegation.poolName.startsWith("Staking Pool #", ignoreCase = true) &&
        !delegation.poolName.equals("Staking Pool Pledge", ignoreCase = true) &&
        !delegation.isPoolOperatorPledge
    val stakedToPoolDisplay = if (hasDistinctPoolLabel) {
        "${delegation.poolName} • $formattedPoolId"
    } else {
        formattedPoolId
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceDark)
            .border(1.dp, if (isHistorical) WhaleGold.copy(alpha = 0.35f) else BorderSubtle, RoundedCornerShape(8.dp))
            .padding(10.dp)
            .testTag("delegation_row_item_$index")
    ) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(badgeColor.copy(alpha = 0.2f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Text(
                text = "Margin Ratio ${delegation.poolMarginPercent}% • Cost ${delegation.poolCostPerBlockMl.toInt()} ML/blk",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = cardTitle,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 14.5.sp,
            softWrap = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("delegation_card_title_$index")
        )

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isHistorical) {
                    val histAmt = maxOf(delegation.historicalUnstakedMl, delegation.historicalStakedMl)
                    if (histAmt > 0.0) {
                        "0.00 ML Delegated (Withdrawn ${String.format("%,.2f", histAmt)} ML)"
                    } else {
                        "0.00 ML Delegated (Withdrawn)"
                    }
                } else {
                    "${String.format("%,.2f", delegation.stakedAmountMl)} ML Delegated"
                },
                style = MaterialTheme.typography.titleSmall,
                color = if (isHistorical) WhaleGold else MintlayerGreen,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            )

            Text(
                text = if (isHistorical) {
                    val histAmt = maxOf(delegation.historicalUnstakedMl, delegation.historicalStakedMl)
                    "Hist ≈ $${String.format("%,.2f", histAmt * currentPriceUsd)}"
                } else {
                    "≈ $${String.format("%,.2f", delegation.stakedAmountMl * currentPriceUsd)} USD"
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        DelegationTargetPoolStatusBox(
            delegation = delegation,
            spotPriceUsd = currentPriceUsd
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = if (delegation.isPoolOperatorPledge) "POOL ID" else "DELEGATION ID",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            softWrap = true
        )
        TapToCopyIdentifier(
            rawValue = delegation.delegationId,
            copyLabel = if (delegation.isPoolOperatorPledge) "Staking Pool ID" else "Delegation ID",
            color = NeonCyan,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag("copy_delegation_id_${delegation.delegationId}")
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "STAKED TO POOL (POOL ID)",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            softWrap = true
        )
        TapToCopyIdentifier(
            rawValue = delegation.poolId,
            displayValue = stakedToPoolDisplay,
            copyLabel = "Staking Pool ID",
            color = TextSecondary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag("copy_delegation_pool_${delegation.delegationId}")
        )

        if (delegation.spendDestination.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (delegation.isPoolOperatorPledge) "DECOMMISSION ADDRESS" else "SPEND DESTINATION",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true
            )
            TapToCopyIdentifier(
                rawValue = delegation.spendDestination,
                copyLabel = if (delegation.isPoolOperatorPledge) "Decommission Address" else "Spend Destination",
                color = MintlayerGreen,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun DerivedHdAddressRowItem(
    index: Int,
    derived: HdDerivedAddressInfo,
    clusterTotalControlledMl: Double,
    allDerivedNodes: List<HdDerivedAddressInfo>,
    isSelectedInTree: Boolean,
    currentPriceUsd: Double,
    onSelectInTree: () -> Unit,
    onSelectAddress: (String) -> Unit,
    onCopyAddress: (String) -> Unit
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val usdVal = derived.totalControlledMl * currentPriceUsd
    val sharePct = calculateHdNodeClusterSharePct(
        nodeControlledMl = derived.totalControlledMl,
        clusterTotalControlledMl = clusterTotalControlledMl,
        allNodes = allDerivedNodes
    )
    val roleColor = when {
        derived.discoveryDirection == "SEED" || derived.roleLabel.contains("Primary", ignoreCase = true) -> NeonCyan
        derived.roleLabel.contains("Delegation", ignoreCase = true) ||
            derived.roleLabel.contains("Pool", ignoreCase = true) ||
            derived.roleLabel.contains("Stak", ignoreCase = true) -> MintlayerGreen
        derived.roleLabel.contains("Linked", ignoreCase = true) -> WhaleGold
        else -> PurpleAccent
    }

    val hopLabel = when {
        derived.hopDepth == 0 -> "● SEED HOP 0"
        else -> "↓ HOP +${derived.hopDepth}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelectedInTree) roleColor.copy(alpha = 0.12f) else SurfaceDark)
            .border(
                width = if (isSelectedInTree) 1.5.dp else 1.dp,
                color = if (isSelectedInTree) roleColor else roleColor.copy(alpha = 0.45f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onSelectInTree() }
            .padding(10.dp)
            .testTag("derived_hd_address_row_$index"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(roleColor.copy(alpha = 0.20f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "$hopLabel • ${String.format("%.1f", sharePct)}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = roleColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
                Text(
                    text = formatEmbeddedBech32mInText(derived.roleLabel, bech32mMode).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = roleColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(PurpleAccent.copy(alpha = 0.18f))
                        .border(1.dp, PurpleAccent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .clickable { onSelectAddress(derived.address) }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("focus_derived_hd_address_btn_$index")
                ) {
                    Text(
                        text = "FOCUS",
                        style = MaterialTheme.typography.labelSmall,
                        color = PurpleAccent,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        softWrap = true
                    )
                }
            }
        }

        // Bech32m derived address (tap directly to copy full raw address; respects FULL vs COMPACT toggle)
        TapToCopyIdentifier(
            rawValue = derived.address,
            copyLabel = "Derived HD Address #$index",
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag("copy_derived_hd_address_$index")
        )

        // Parent / Child Lineage Connector Row (tap linked address or proof TX hash to copy)
        if (derived.linkedViaAddress.isNotBlank()) {
            TapToCopyIdentifier(
                rawValue = derived.linkedViaAddress,
                prefixLabel = "↳ Linked via:",
                copyLabel = "Linked HD Address",
                color = TextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal
            )
        }
        if (derived.discoveryTxHash.isNotBlank()) {
            TapToCopyIdentifier(
                rawValue = derived.discoveryTxHash,
                prefixLabel = "Proof TX:",
                copyLabel = "Discovery Transaction Hash",
                color = TextMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                isBech32m = false
            )
        }

        // Total Controlled on this Derived Address + USD + Tx Count
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "CONTROLLED (${derived.txCount} TXS)",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            )
            Text(
                text = "${String.format("%,.2f", derived.totalControlledMl)} ML ($${String.format("%,.2f", usdVal)})",
                style = MaterialTheme.typography.labelMedium,
                color = if (derived.totalControlledMl > 0.0) NeonCyan else TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
        }

        // Row 1 of Per-Address Totals: LIQUID vs STAKED
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(5.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIQUID",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "${String.format("%,.2f", derived.liquidBalanceMl)} ML",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(5.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DELEGATED",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "${String.format("%,.2f", derived.stakedBalanceMl)} ML",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }

        // Row 2 of Per-Address Totals: RECEIVED vs SENT (EXTERNAL)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(5.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RECEIVED",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "+${String.format("%,.2f", derived.totalReceivedMl)} ML",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(5.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SENT (EXT)",
                    style = MaterialTheme.typography.labelSmall,
                    color = FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "-${String.format("%,.2f", derived.totalSentMl)} ML",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }

        if (derived.lockedBalanceMl > 0.0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(5.dp))
                    .background(SurfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "TIME-LOCKED UTXO",
                    style = MaterialTheme.typography.labelSmall,
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "${String.format("%,.2f", derived.lockedBalanceMl)} ML",
                    style = MaterialTheme.typography.labelSmall,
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

@Composable
private fun WalletCoinFlowCanvas(
    incomingFlows: List<WalletCoinFlowEvent>,
    outgoingFlows: List<WalletCoinFlowEvent>,
    totalControlledMl: Double,
    isStreaming: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "walletFlowConduit")
    val pulseProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "walletPulseProgress"
    )

    val inCount = incomingFlows.size.coerceIn(0, 3)
    val outCount = outgoingFlows.size.coerceIn(0, 3)

    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val centerNode = Offset(w * 0.5f, h * 0.5f)
            val leftX = w * 0.14f
            val rightX = w * 0.86f

            // Draw incoming conduits (Left -> Center Wallet)
            for (i in 0 until inCount) {
                val yFraction = when (inCount) {
                    1 -> 0.5f
                    2 -> if (i == 0) 0.32f else 0.68f
                    else -> 0.24f + (i * 0.26f)
                }
                val startPt = Offset(leftX, h * yFraction)
                val ctrl1 = Offset(w * 0.30f, startPt.y)
                val ctrl2 = Offset(w * 0.36f, centerNode.y)

                val path = Path().apply {
                    moveTo(startPt.x, startPt.y)
                    cubicTo(ctrl1.x, ctrl1.y, ctrl2.x, ctrl2.y, centerNode.x, centerNode.y)
                }

                drawPath(
                    path = path,
                    color = MintlayerGreen.copy(alpha = 0.35f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )

                // Source node circle
                drawCircle(
                    color = MintlayerGreen.copy(alpha = 0.25f),
                    radius = 12f,
                    center = startPt
                )
                drawCircle(
                    color = MintlayerGreen,
                    radius = 6f,
                    center = startPt
                )

                // Animated packet along cubic Bezier (Source -> Tracked Wallet)
                if (isStreaming) {
                    val t = (pulseProgress + i * 0.33f) % 1f
                    val px = cubicBezier(t, startPt.x, ctrl1.x, ctrl2.x, centerNode.x)
                    val py = cubicBezier(t, startPt.y, ctrl1.y, ctrl2.y, centerNode.y)
                    drawCircle(
                        color = MintlayerGreen.copy(alpha = 0.4f),
                        radius = 10f,
                        center = Offset(px, py)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 4.5f,
                        center = Offset(px, py)
                    )
                }
            }

            // Draw outgoing conduits (Center Wallet -> Right)
            for (i in 0 until outCount) {
                val yFraction = when (outCount) {
                    1 -> 0.5f
                    2 -> if (i == 0) 0.32f else 0.68f
                    else -> 0.24f + (i * 0.26f)
                }
                val endPt = Offset(rightX, h * yFraction)
                val ctrl1 = Offset(w * 0.64f, centerNode.y)
                val ctrl2 = Offset(w * 0.70f, endPt.y)

                val path = Path().apply {
                    moveTo(centerNode.x, centerNode.y)
                    cubicTo(ctrl1.x, ctrl1.y, ctrl2.x, ctrl2.y, endPt.x, endPt.y)
                }

                drawPath(
                    path = path,
                    color = FieryRed.copy(alpha = 0.35f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )

                // Destination node circle
                drawCircle(
                    color = FieryRed.copy(alpha = 0.25f),
                    radius = 12f,
                    center = endPt
                )
                drawCircle(
                    color = FieryRed,
                    radius = 6f,
                    center = endPt
                )

                // Animated packet along cubic Bezier (Tracked Wallet -> Destination)
                if (isStreaming) {
                    val t = (pulseProgress + i * 0.28f) % 1f
                    val px = cubicBezier(t, centerNode.x, ctrl1.x, ctrl2.x, endPt.x)
                    val py = cubicBezier(t, centerNode.y, ctrl1.y, ctrl2.y, endPt.y)
                    drawCircle(
                        color = FieryRed.copy(alpha = 0.45f),
                        radius = 10f,
                        center = Offset(px, py)
                    )
                    drawCircle(
                        color = WhaleGold,
                        radius = 4.5f,
                        center = Offset(px, py)
                    )
                }
            }

            // Center Tracked Wallet Hub Node (DPI-scaled)
            val hubW = 114.dp.toPx()
            val hubH = 52.dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(NeonCyan.copy(alpha = 0.35f), Color.Transparent),
                    center = centerNode,
                    radius = 56.dp.toPx()
                ),
                radius = 56.dp.toPx(),
                center = centerNode
            )
            drawRoundRect(
                color = SurfaceElevated,
                topLeft = Offset(centerNode.x - hubW / 2f, centerNode.y - hubH / 2f),
                size = Size(hubW, hubH),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )
            drawRoundRect(
                color = NeonCyan,
                topLeft = Offset(centerNode.x - hubW / 2f, centerNode.y - hubH / 2f),
                size = Size(hubW, hubH),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                style = Stroke(width = 1.8.dp.toPx())
            )
        }

        // Overlay Labels for Left (Incoming), Center (Tracked Wallet), Right (Outgoing)
        Row(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Column Labels
            Column(
                verticalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(end = 4.dp)
            ) {
                Text(
                    text = "INCOMING",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                )
                if (incomingFlows.isEmpty()) {
                    Text(
                        text = "0 Incoming",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                    )
                } else {
                    incomingFlows.take(2).forEach { inFlow ->
                        Column {
                            Text(
                                text = "+${String.format("%,.0f", inFlow.amountMl)} ML",
                                style = MaterialTheme.typography.labelSmall,
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Text(
                                text = inFlow.exchange?.shortName ?: "UTXO",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }
                }
            }

            // Center Hub Label
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .width(114.dp)
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = "WALLET",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                )
                Text(
                    text = "${String.format("%,.0f", totalControlledMl)} ML",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                )
            }

            // Right Column Labels
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 4.dp)
            ) {
                Text(
                    text = "OUTGOING",
                    style = MaterialTheme.typography.labelSmall,
                    color = FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                )
                if (outgoingFlows.isEmpty()) {
                    Text(
                        text = "0 Outgoing",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                    )
                } else {
                    outgoingFlows.take(2).forEach { outFlow ->
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "-${String.format("%,.0f", outFlow.amountMl)} ML",
                                style = MaterialTheme.typography.labelSmall,
                                color = FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                            Text(
                                text = outFlow.exchange?.shortName
                                    ?: if (outFlow.counterpartyAddress.startsWith("mdelg", ignoreCase = true) || outFlow.counterpartyAddress.startsWith("mdlg", ignoreCase = true) || outFlow.counterpartyAddress.startsWith("mpool", ignoreCase = true) || outFlow.counterpartyAddress.startsWith("mpo", ignoreCase = true)) "Delegation" else "UTXO",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun cubicBezier(t: Float, p0: Float, p1: Float, p2: Float, p3: Float): Float {
    val u = 1f - t
    return (u * u * u * p0) +
        (3f * u * u * t * p1) +
        (3f * u * t * t * p2) +
        (t * t * t * p3)
}

@Composable
internal fun WalletCoinFlowEventRow(
    event: WalletCoinFlowEvent,
    onSelectCounterparty: (String) -> Unit
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val accentColor = when (event.flowCategory) {
        WalletFlowCategory.RECEIVED -> MintlayerGreen
        WalletFlowCategory.UNSTAKED -> WhaleGold
        WalletFlowCategory.STAKED -> PurpleAccent
        WalletFlowCategory.INTERNAL_HD_CHANGE -> NeonCyan
        WalletFlowCategory.SENT -> FieryRed
    }
    val directionText = when (event.flowCategory) {
        WalletFlowCategory.RECEIVED -> "RECEIVED INFLOW"
        WalletFlowCategory.UNSTAKED -> "WITHDRAWN FROM DELEGATION"
        WalletFlowCategory.STAKED -> "DELEGATED (IN WALLET)"
        WalletFlowCategory.INTERNAL_HD_CHANGE -> "INTERNAL HD UTXO HOP"
        WalletFlowCategory.SENT -> "EXTERNAL SENT OUTFLOW"
    }
    val signPrefix = when (event.flowCategory) {
        WalletFlowCategory.RECEIVED, WalletFlowCategory.UNSTAKED -> "+"
        WalletFlowCategory.SENT -> "-"
        WalletFlowCategory.STAKED, WalletFlowCategory.INTERNAL_HD_CHANGE -> ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceDark)
            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(end = 6.dp)
                    .horizontalScroll(rememberScrollState())
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(accentColor.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (event.isIncoming) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = directionText,
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                val fallbackVenueBadge = event.resolvedVenueBadgeText()
                when {
                    event.exchange != null -> {
                        ExchangeBadge(exchange = event.exchange)
                    }
                    !fallbackVenueBadge.isNullOrBlank() -> {
                        androidx.compose.material3.Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = WhaleGold.copy(alpha = 0.14f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, WhaleGold.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = fallbackVenueBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                val evIsMempool = event.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true)
                val evTierColor = when {
                    evIsMempool -> WhaleGold
                    event.originProofTier.equals("CROSS_CHAIN_BRIDGE", ignoreCase = true) -> NeonCyan
                    event.originProofTier.equals("AGGREGATE_MARKET_FEED", ignoreCase = true) -> TextSecondary
                    else -> MintlayerGreen
                }
                val evTierLabel = when {
                    evIsMempool -> "MEMPOOL"
                    event.originProofTier.equals("CROSS_CHAIN_BRIDGE", ignoreCase = true) -> "BRIDGE"
                    event.originProofTier.equals("AGGREGATE_MARKET_FEED", ignoreCase = true) -> "MARKET FEED"
                    else -> "CONFIRMED"
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(evTierColor.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("wallet_flow_proof_tier_badge_${event.id}")
                ) {
                    Text(
                        text = evTierLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = evTierColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        softWrap = true
                    )
                }

                val evBlockHeight = event.confirmedBlockHeight
                if (evBlockHeight != null && !evIsMempool) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("wallet_flow_block_height_${event.id}")
                    ) {
                        Text(
                            text = "#$evBlockHeight",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                            softWrap = true
                        )
                    }
                }
            }

            Text(
                text = formatTimeAgo(event.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Strictly non-wrapping ML coin amount & USD value
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$signPrefix${String.format("%,.2f", event.amountMl)} ML",
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                softWrap = true,
                modifier = Modifier.weight(1f).padding(end = 6.dp)
            )

            Text(
                text = "≈ $${String.format("%,.2f", event.totalUsd)} USD",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                softWrap = true,
                modifier = Modifier
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = event.flowTitle,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            softWrap = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(3.dp))

        // Full description of where coins are coming from and going to (Zero truncation)
        Text(
            text = formatEmbeddedBech32mInText(event.flowDescription, bech32mMode),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            fontSize = 14.sp
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Counterparty Address & Derived HD Address Used (Clickable to focus/inspect raw address)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceElevated)
                .clickable {
                    if (event.counterpartyAddress.startsWith("ml1") || event.counterpartyAddress.startsWith("mtc1") || event.counterpartyAddress.startsWith("mptc1")) {
                        onSelectCounterparty(event.counterpartyAddress)
                    }
                }
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            if (event.derivedAddressUsed.isNotBlank()) {
                Text(
                    text = "DERIVED HD WALLET ADDRESS",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    softWrap = true
                )
                TapToCopyIdentifier(
                    rawValue = event.derivedAddressUsed,
                    copyLabel = "Derived HD Address",
                    color = MintlayerGreen,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            Text(
                text = if (event.isIncoming) "ORIGIN • ${event.counterpartyName}" else "DESTINATION • ${event.counterpartyName}",
                style = MaterialTheme.typography.labelSmall,
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(2.dp))
            TapToCopyIdentifier(
                rawValue = event.counterpartyAddress,
                copyLabel = "Counterparty Address",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "TX HASH",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true
            )
            TapToCopyIdentifier(
                rawValue = event.txHash,
                copyLabel = "Transaction Hash",
                color = TextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                isBech32m = false
            )
        }
    }
}

internal fun formatExactLiquidMl(amountMl: Double): String {
    if (!amountMl.isFinite() || amountMl <= 0.0) return "0.00"
    val raw = String.format(java.util.Locale.US, "%,.6f", amountMl)
    val dotIdx = raw.indexOf('.')
    if (dotIdx < 0) return raw
    val intPart = raw.substring(0, dotIdx)
    var fracPart = raw.substring(dotIdx + 1)
    while (fracPart.length > 2 && fracPart.endsWith('0')) {
        fracPart = fracPart.dropLast(1)
    }
    return "$intPart.$fracPart"
}

internal fun calculateHdNodeClusterSharePct(
    nodeControlledMl: Double,
    clusterTotalControlledMl: Double,
    allNodes: List<HdDerivedAddressInfo>
): Double {
    val sumNodesMl = allNodes.sumOf { it.totalControlledMl }
    val denominator = maxOf(clusterTotalControlledMl, sumNodesMl)
    if (denominator <= 0.0) {
        return if (allNodes.isNotEmpty()) 100.0 / allNodes.size else 100.0
    }
    return ((nodeControlledMl / denominator) * 100.0).coerceIn(0.0, 100.0)
}


