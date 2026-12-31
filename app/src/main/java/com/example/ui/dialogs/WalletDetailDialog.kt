package com.example.ui.dialogs
import androidx.compose.ui.text.style.TextOverflow

import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.data.model.DelegationFilterConfig
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletScopeMode
import com.example.data.model.WalletSummary
import com.example.data.model.computeStakingStatusStats
import com.example.data.model.formatBech32mIdentifier
import com.example.data.model.formatEmbeddedBech32mInText
import com.example.data.model.projectForDelegationFilter
import com.example.ui.components.DelegationTargetPoolStatusBox
import com.example.ui.components.ExchangeBadge
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.SimpleConfirmDialog
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.WalletLabelBadge
import com.example.ui.components.WalletStakingStatusTelemetryCard
import com.example.ui.components.fitToSingleLine
import com.example.ui.components.formatShortMl
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceHighlight
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold

/**
 * Concise Quick Wallet Dossier & Watchlist Editor BottomSheet.
 * Avoids duplicating the full Tracker tab (`WalletLiveFlowTrackerCard`) inside the modal;
 * instead shows key balance/staking KPIs, classification, and watchlist/alert settings,
 * with a 1-tap button to open the full live flow & staking deep-dive in the Tracker tab.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletDetailBottomSheet(
    wallet: WalletSummary,
    currentPriceUsd: Double = 0.00825,
    isStreaming: Boolean = true,
    isSyncing: Boolean = false,
    onSyncNow: () -> Unit = {},
    onDismiss: () -> Unit,
    onOpenInTracker: ((address: String) -> Unit)? = null,
    onSaveWallet: (address: String, nickname: String, category: String, notes: String, alertsEnabled: Boolean) -> Unit,
    onToggleWalletAlerts: (address: String, enabled: Boolean) -> Unit = { _, _ -> },
    isPinned: Boolean = false,
    onToggleWalletPinned: (address: String, pinned: Boolean) -> Unit = { _, _ -> },
    onSaveWalletWithPin: ((address: String, nickname: String, category: String, notes: String, alertsEnabled: Boolean, isPinned: Boolean) -> Unit)? = null,
    onRemoveWallet: (address: String) -> Unit,
    delegationFilterConfig: DelegationFilterConfig = DelegationFilterConfig(),
    onResetDelegationFilter: () -> Unit = {},
    walletScopeMode: WalletScopeMode = WalletScopeMode.HD_CLUSTER,
    onSelectScopeMode: (WalletScopeMode) -> Unit = {},
    poolNamesById: Map<String, String> = emptyMap(),
    onInspectUnbondingTx: ((String) -> Unit)? = null,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val projection = remember(wallet, delegationFilterConfig) {
        wallet.projectForDelegationFilter(delegationFilterConfig)
    }
    val stakingStats = remember(wallet, currentPriceUsd) {
        wallet.computeStakingStatusStats(currentPriceUsd)
    }

    var isEditing by remember(wallet.address) { mutableStateOf(!wallet.isSaved) }
    var nickname by remember(wallet.address) { mutableStateOf(wallet.nickname ?: "") }
    var selectedLabelType by remember(wallet.address) { mutableStateOf(wallet.walletLabel) }
    var notes by remember(wallet.address) { mutableStateOf(wallet.notes) }
    var alertsEnabled by remember(wallet.address, wallet.alertEnabled) { mutableStateOf(wallet.alertEnabled) }
    var pinnedState by remember(wallet.address, isPinned) { mutableStateOf(isPinned) }
    var showRemoveWatchlistConfirm by remember(wallet.address) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        dragHandle = null,
        modifier = modifier.testTag("wallet_detail_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header: Title, Sync Now & Close
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (wallet.isSaved) WhaleGold else NeonCyan)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "WALLET OVERVIEW",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (wallet.isSaved) WhaleGold else NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        softWrap = true
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!wallet.isTestnetExcluded) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NeonCyan.copy(alpha = if (isSyncing) 0.28f else 0.16f))
                                .border(1.dp, NeonCyan.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .clickable(enabled = !isSyncing) { onSyncNow() }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                .testTag("sync_inspected_wallet_btn")
                        ) {
                            Text(
                                text = if (isSyncing) "SYNCING..." else "↻ SYNC",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp).testTag("close_wallet_sheet")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = TextMuted
                        )
                    }
                }
            }

            if (!wallet.isTestnetExcluded && wallet.dataSourceLabel.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "SOURCE: ${wallet.dataSourceLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (!wallet.isTestnetExcluded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WalletScopeMode.entries.forEach { scopeOption ->
                        val isSelected = walletScopeMode == scopeOption
                        val accent = if (scopeOption == WalletScopeMode.HD_CLUSTER) NeonCyan else WhaleGold
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) accent.copy(alpha = 0.2f) else SurfaceElevated)
                                .border(1.dp, if (isSelected) accent else BorderSubtle, RoundedCornerShape(8.dp))
                                .clickable { onSelectScopeMode(scopeOption) }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                .testTag("sheet_scope_${scopeOption.name.lowercase()}")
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
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Testnet Exclusion Notice Banner
            if (wallet.isTestnetExcluded) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = FieryRed.copy(alpha = 0.22f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(FieryRed)
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "⚠️ TESTNET ADDRESS DETECTED",
                            style = MaterialTheme.typography.labelMedium,
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = wallet.testnetWarningMessage ?: "Mintlayer testnet transactions (t1ml / tmt1 prefixes) are excluded from this dashboard. Only live Mainnet exchange trades and withdrawals are tracked.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }

            // Entity Classification Verdict Banner
            val labelColor = Color(wallet.walletLabel.colorHex)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = labelColor.copy(alpha = 0.12f)),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(labelColor.copy(alpha = 0.55f))
                )
            ) {
                @OptIn(ExperimentalLayoutApi::class)
                Column(modifier = Modifier.padding(12.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        WalletLabelBadge(
                            labelType = wallet.walletLabel,
                            compact = false
                        )
                        Text(
                            text = "${wallet.classificationConfidence}% CONFIDENCE",
                            style = MaterialTheme.typography.labelSmall,
                            color = labelColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            softWrap = true
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = formatEmbeddedBech32mInText(wallet.classificationReason, bech32mMode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Wallet Address Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = SolidColor(BorderSubtle)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "PUBLIC MAINNET ADDRESS (TAP TO COPY)",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    TapToCopyIdentifier(
                        rawValue = wallet.address,
                        copyLabel = "Wallet Address",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("copy_inspected_address")
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Exact Full-Precision Ledger Breakdown (Liquid + Locked + Staked = Total Controlled)
            if (!wallet.isTestnetExcluded) {
                val exactControlledMl = String.format(java.util.Locale.US, "%,.2f", wallet.totalControlledMl)
                val exactControlledUsd = String.format(java.util.Locale.US, "%,.2f", wallet.totalControlledMl * currentPriceUsd)
                val exactLiquidMl = String.format(java.util.Locale.US, "%,.2f", wallet.liquidBalanceMl)
                val exactLockedMl = String.format(java.util.Locale.US, "%,.2f", wallet.lockedBalanceMl)
                val exactStakedMl = String.format(java.util.Locale.US, "%,.2f", wallet.stakedBalanceMl)
                val exactHistStakedMl = String.format(java.util.Locale.US, "%,.2f", wallet.totalStakedHistoricalMl)
                val exactUnstakedMl = String.format(java.util.Locale.US, "%,.2f", wallet.totalUnstakedMl)
                val cleanWalletAddress = wallet.address.trim()
                val isPoolEntity = cleanWalletAddress.startsWith("mpool1", ignoreCase = true) ||
                    cleanWalletAddress.startsWith("mpo1", ignoreCase = true)
                val fundedPoolPledgesMl = if (!isPoolEntity && wallet.totalPoolPledgesFundedMl.isFinite() && wallet.totalPoolPledgesFundedMl > 0.0) {
                    wallet.totalPoolPledgesFundedMl
                } else {
                    0.0
                }
                val exactPoolPledgesMl = String.format(java.util.Locale.US, "%,.2f", fundedPoolPledgesMl)
                val exactReceivedMl = String.format(java.util.Locale.US, "%,.2f", wallet.totalReceivedMl)
                val exactSentMl = String.format(java.util.Locale.US, "%,.2f", wallet.totalSentMl)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickDossierMetricBox(
                        label = "TOTAL CONTROLLED ML",
                        value = "$exactControlledMl ML",
                        subValue = "$$exactControlledUsd USD • Liquid + Locked + Delegated",
                        valueColor = NeonCyan,
                        leadingIcon = {
                            com.example.ui.components.CoinOrTokenIcon(symbol = "ML", size = 18.dp)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("deep_dive_total_controlled_box")
                    )
                    QuickDossierMetricBox(
                        label = "LIQUID ML (SPENDABLE)",
                        value = "$exactLiquidMl ML",
                        subValue = "${wallet.spendableUtxoCount} Spendable UTXO(s) across ${projection.filteredDerivedAddresses.size.coerceAtLeast(1)} Address(es)",
                        valueColor = NeonCyan,
                        leadingIcon = {
                            com.example.ui.components.CoinOrTokenIcon(symbol = "ML", size = 18.dp)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("deep_dive_liquid_box")
                    )
                    QuickDossierMetricBox(
                        label = "LOCKED ML (MATURITY LOCK)",
                        value = "$exactLockedMl ML",
                        subValue = "${wallet.lockedUtxoCount} Locked UTXO(s) (~7,200 Block Cooldown)",
                        valueColor = WhaleGold,
                        leadingIcon = {
                            com.example.ui.components.CoinOrTokenIcon(symbol = "ML", size = 18.dp)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("deep_dive_locked_box")
                    )
                    QuickDossierMetricBox(
                        label = "STAKED BALANCE",
                        value = "$exactStakedMl ML",
                        subValue = "${projection.activeVisibleDelegationCount} Active Delegation(s) • Rewards: +${String.format(java.util.Locale.US, "%,.2f", wallet.netStakingRewardsMl)} ML",
                        valueColor = MintlayerGreen,
                        leadingIcon = {
                            com.example.ui.components.CoinOrTokenIcon(symbol = "ML", size = 18.dp)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("deep_dive_staked_box")
                    )
                    if (wallet.mls01Tokens.isNotEmpty()) {
                        val tokenTriples = remember(wallet.mls01Tokens) {
                            wallet.mls01Tokens.map { Triple(it.symbol.ifBlank { "MLS-01" }, it.tokenId, it.iconUrl) }
                        }
                        QuickDossierMetricBox(
                            label = "TOKENS HELD",
                            value = "${wallet.mls01Tokens.size} Token(s)",
                            subValue = wallet.mls01Tokens.joinToString(" • ") { "${it.symbol.ifBlank { "MLS-01" }}: ${String.format(java.util.Locale.US, "%,.2f", it.totalBalance)}" },
                            valueColor = WhaleGold,
                            leadingIcon = {
                                com.example.ui.components.TokenTickerIconStack(
                                    tokens = tokenTriples,
                                    iconSize = 18.dp,
                                    maxVisible = 4,
                                    modifier = Modifier.testTag("deep_dive_mls01_token_icons")
                                )
                            },
                            modifier = Modifier.fillMaxWidth().testTag("deep_dive_mls01_box")
                        )
                    }
                    QuickDossierMetricBox(
                        label = "LIFETIME STAKING",
                        value = "Staked: $exactHistStakedMl ML",
                        subValue = "Withdrawn: $exactUnstakedMl ML • ${projection.visibleDelegations.size} Shown" +
                            (if (projection.hiddenDelegationsCount > 0) " (${projection.hiddenDelegationsCount} Hidden)" else ""),
                        valueColor = if (wallet.totalStakedHistoricalMl > 0.0) MintlayerGreen else TextSecondary,
                        modifier = Modifier.fillMaxWidth().testTag("deep_dive_staking_history_box")
                    )
                    if (fundedPoolPledgesMl > 0.0) {
                        val poolCountLabel = if (wallet.fundedPoolPledgeCount > 0) {
                            "${wallet.fundedPoolPledgeCount} Pool(s) Launched"
                        } else {
                            "CreateStakePool"
                        }
                        QuickDossierMetricBox(
                            label = "POOL PLEDGES FUNDED",
                            value = "$exactPoolPledgesMl ML",
                            subValue = "$poolCountLabel • Held by mpool1 / Cold Decomm (excl. from Controlled)",
                            valueColor = WhaleGold,
                            leadingIcon = {
                                com.example.ui.components.CoinOrTokenIcon(symbol = "ML", size = 18.dp)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("deep_dive_pool_pledges_funded_box")
                        )
                    }
                    QuickDossierMetricBox(
                        label = "WALLET ADDRESSES",
                        value = "${projection.filteredDerivedAddresses.size.coerceAtLeast(1)} Addresses",
                        subValue = "${projection.filteredLiveFlows.size} Verified Transactions",
                        valueColor = WhaleGold,
                        modifier = Modifier.fillMaxWidth()
                    )
                    QuickDossierMetricBox(
                        label = "TOTAL RECEIVED ML",
                        value = "+$exactReceivedMl ML",
                        subValue = "Across all wallet addresses",
                        valueColor = MintlayerGreen,
                        modifier = Modifier.fillMaxWidth()
                    )
                    QuickDossierMetricBox(
                        label = "TOTAL SENT ML",
                        value = "-$exactSentMl ML",
                        subValue = "Excl. ${wallet.internalChangeHopsCount} internal change transfers",
                        valueColor = FieryRed,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                val watchedPoolNamesById = remember(wallet.delegations, poolNamesById) {
                    buildMap {
                        wallet.delegations
                            .filter { it.poolId.isNotBlank() && it.poolName.isNotBlank() }
                            .forEach { put(it.poolId.trim().lowercase(java.util.Locale.US), it.poolName) }
                        poolNamesById.forEach { (id, name) ->
                            val key = id.trim().lowercase(java.util.Locale.US)
                            if (key.isNotBlank() && name.isNotBlank()) put(key, name)
                        }
                    }
                }
                WalletStakingStatusTelemetryCard(
                    stats = stakingStats,
                    projection = projection,
                    poolNamesById = watchedPoolNamesById,
                    onInspectUnbondingTx = onInspectUnbondingTx,
                    currentChainHeight = currentChainHeight,
                    observedBlockTimeSec = observedBlockTimeSec
                )

                // Inline Verified Delegations Breakdown inside Deep Dive
                if (wallet.delegations.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("deep_dive_delegations_section"),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(MintlayerGreen.copy(alpha = 0.45f))
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "VERIFIED DELEGATIONS (${projection.visibleDelegations.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                                if (projection.hiddenDelegationsCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(WhaleGold.copy(alpha = 0.20f))
                                            .border(1.dp, WhaleGold, RoundedCornerShape(6.dp))
                                            .clickable { onResetDelegationFilter() }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                            .testTag("deep_dive_reset_delegation_filter_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${projection.hiddenDelegationsCount} Hidden • SHOW ALL",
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
                            if (projection.visibleDelegations.isEmpty()) {
                                Text(
                                    text = "All ${wallet.delegations.size} delegation(s) are currently hidden by your active Delegation Filter (${delegationFilterConfig.describeActiveRule()}). Exact Delegated Balance ($exactStakedMl ML) remains preserved.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    fontSize = 14.sp
                                )
                            } else {
                                projection.visibleDelegations.forEachIndexed { idx, dlg ->
                                    val isHist = dlg.isHistoricalUnstaked || dlg.stakedAmountMl <= 0.0
                                    val dlgAmtStr = if (!isHist) {
                                        "${String.format(java.util.Locale.US, "%,.2f", dlg.stakedAmountMl)} ML DELEGATED"
                                    } else {
                                        "0.00 ML (Withdrawn: ${String.format(java.util.Locale.US, "%,.2f", maxOf(dlg.historicalUnstakedMl, dlg.historicalStakedMl))} ML)"
                                    }
                                    val dlgTitle = when {
                                        dlg.isPoolOperatorPledge -> "Staking Pool Pledge"
                                        isHist -> "Withdrawn Delegation"
                                        else -> "Delegation"
                                    }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(SurfaceDark)
                                            .border(
                                                1.dp,
                                                if (!isHist) MintlayerGreen.copy(alpha = 0.4f) else BorderSubtle,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 8.dp)
                                    ) {
                                        @OptIn(ExperimentalLayoutApi::class)
                                        FlowRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "#${idx + 1} • $dlgTitle",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                softWrap = true,
                                                modifier = Modifier.padding(end = 8.dp)
                                            )
                                            Text(
                                                text = dlgAmtStr,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (!isHist) MintlayerGreen else WhaleGold,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                softWrap = true
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        DelegationTargetPoolStatusBox(
                                            delegation = dlg,
                                            spotPriceUsd = currentPriceUsd
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        TapToCopyIdentifier(
                                            rawValue = dlg.delegationId,
                                            prefixLabel = if (dlg.isPoolOperatorPledge) "Pool ID:" else "Delegation ID:",
                                            copyLabel = if (dlg.isPoolOperatorPledge) "Staking Pool ID" else "Delegation ID",
                                            color = NeonCyan,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        TapToCopyIdentifier(
                                            rawValue = dlg.poolId,
                                            prefixLabel = "Staked To Pool:",
                                            copyLabel = "Staking Pool ID",
                                            color = TextSecondary,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Normal
                                        )
                                        if (dlg.spendDestination.isNotBlank()) {
                                            val destPrefix = if (dlg.isPoolOperatorPledge) "Decommission Address:" else "Spend Destination:"
                                            TapToCopyIdentifier(
                                                rawValue = dlg.spendDestination,
                                                prefixLabel = destPrefix,
                                                copyLabel = if (dlg.isPoolOperatorPledge) "Decommission Address" else "Spend Destination",
                                                color = TextMuted,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Inline HD Cluster Addresses Breakdown inside Deep Dive
                if (projection.filteredDerivedAddresses.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("deep_dive_hd_cluster_section"),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(WhaleGold.copy(alpha = 0.45f))
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "HD CLUSTER ADDRESSES (${projection.filteredDerivedAddresses.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            projection.filteredDerivedAddresses.take(12).forEach { node ->
                                val nodeTotal = node.liquidBalanceMl + node.lockedBalanceMl + node.stakedBalanceMl
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SurfaceDark)
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Hop ${node.hopDepth} • ${formatEmbeddedBech32mInText(node.roleLabel, bech32mMode)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = WhaleGold,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            softWrap = true,
                                            modifier = Modifier.padding(end = 8.dp)
                                        )
                                        Text(
                                            text = "${String.format(java.util.Locale.US, "%,.2f", nodeTotal)} ML",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NeonCyan,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    TapToCopyIdentifier(
                                        rawValue = node.address,
                                        copyLabel = "HD Cluster Address",
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Liq: ${String.format(java.util.Locale.US, "%,.2f", node.liquidBalanceMl)} • Lock: ${String.format(java.util.Locale.US, "%,.2f", node.lockedBalanceMl)} • Del: ${String.format(java.util.Locale.US, "%,.2f", node.stakedBalanceMl)} ML",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 14.sp,
                                        softWrap = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                if (onOpenInTracker != null) {
                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = {
                            onDismiss()
                            onOpenInTracker(wallet.address)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan.copy(alpha = 0.18f),
                            contentColor = NeonCyan
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, NeonCyan.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                            .testTag("open_wallet_in_tracker_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Hub,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "OPEN FULL FLOW & DELEGATIONS TRACKER",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }

            // Associated Exchanges & Venues
            val dialogExSet = wallet.associatedExchanges
                .flatMap { listOf(it.displayName.lowercase(), it.shortName.lowercase()) }
                .toSet()
            val dialogExtraVenues = wallet.associatedVenueLabels.filter { lbl ->
                lbl.isNotBlank() && lbl.lowercase() !in dialogExSet
            }
            if (wallet.associatedExchanges.isNotEmpty() || dialogExtraVenues.isNotEmpty()) {
                Text(
                    text = "ASSOCIATED EXCHANGES & VENUES",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Spacer(modifier = Modifier.height(6.dp))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    wallet.associatedExchanges.forEach { ex ->
                        ExchangeBadge(exchange = ex)
                    }
                    dialogExtraVenues.forEach { venueLabel ->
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
                Spacer(modifier = Modifier.height(14.dp))
            }

            HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

            Spacer(modifier = Modifier.height(14.dp))

            // Quick Tracking / Watchlist Management Section
            if (wallet.isTestnetExcluded) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(FieryRed.copy(alpha = 0.5f))
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "WATCHLIST RESTRICTION: TESTNET EXCLUDED",
                            style = MaterialTheme.typography.labelSmall,
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Testnet addresses are not supported on Mainnet. Enter a valid Mainnet address (mtc1 prefix).",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (wallet.isSaved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = null,
                            tint = if (wallet.isSaved) WhaleGold else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (wallet.isSaved) "SAVED IN MONITORED WALLETS" else "ADD TO MONITORED WALLETS",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (wallet.isSaved) WhaleGold else TextMuted,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (wallet.isSaved && !isEditing) {
                        IconButton(
                            onClick = { isEditing = true },
                            modifier = Modifier.size(48.dp).testTag("edit_wallet_details")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit Tracking",
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (isEditing) {
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = { Text("Custom Nickname") },
                        placeholder = { Text("e.g. Exchange Outflow Wallet or Staker") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("wallet_nickname_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "Entity Classification Label (Retail / Exchange)",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WalletLabelType.entries.forEach { labelOption ->
                            val isSelected = selectedLabelType == labelOption
                            val optionColor = Color(labelOption.colorHex)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) optionColor.copy(alpha = 0.22f) else SurfaceElevated)
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) optionColor else BorderSubtle,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable { selectedLabelType = labelOption }
                                    .padding(horizontal = 6.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = labelOption.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) optionColor else TextSecondary,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontFamily = RobotoMonoFontFamily,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes & Surveillance Intel") },
                        placeholder = { Text("e.g. Track staking payouts, DEX fills, or cold storage address") },
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeonCyan,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("wallet_notes_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Per-Wallet Alert Toggle in Edit Mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, if (alertsEnabled) MintlayerGreen.copy(alpha = 0.5f) else BorderSubtle, RoundedCornerShape(8.dp))
                            .clickable { alertsEnabled = !alertsEnabled }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Phone & In-App Alerts for this Wallet",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (alertsEnabled) MintlayerGreen else TextSecondary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (alertsEnabled) "Alerts ON — notify when this wallet transacts" else "Alerts OFF — muted in watchlist",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        Switch(
                            checked = alertsEnabled,
                            onCheckedChange = { alertsEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OnAccentSecondary,
                                checkedTrackColor = MintlayerGreen,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = SurfaceDark
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Pin to Top & Search Shortcuts Toggle in Edit Mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, if (pinnedState) WhaleGold.copy(alpha = 0.6f) else BorderSubtle, RoundedCornerShape(8.dp))
                            .clickable { pinnedState = !pinnedState }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("wallet_detail_edit_pin_toggle"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Pin to Top & Search Shortcuts",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (pinnedState) WhaleGold else TextSecondary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (pinnedState) "Pinned at top of Address Book and in Search shortcuts" else "Keep in normal Address Book order",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        Switch(
                            checked = pinnedState,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OnAccentWarning,
                                checkedTrackColor = WhaleGold,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = SurfaceDark
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val resolvedNickname = nickname.ifBlank { selectedLabelType.displayName }
                                if (onSaveWalletWithPin != null) {
                                    onSaveWalletWithPin(
                                        wallet.address,
                                        resolvedNickname,
                                        selectedLabelType.displayName,
                                        notes,
                                        alertsEnabled,
                                        pinnedState
                                    )
                                } else {
                                    onSaveWallet(
                                        wallet.address,
                                        resolvedNickname,
                                        selectedLabelType.displayName,
                                        notes,
                                        alertsEnabled
                                    )
                                }
                                isEditing = false
                                Toast.makeText(context, "Saved as ${selectedLabelType.displayName}", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan),
                            modifier = Modifier.weight(1f).testTag("save_wallet_button")
                        ) {
                            Text(
                                text = if (wallet.isSaved) "UPDATE TRACKING" else "SAVE TO WATCHLIST",
                                color = OnAccentPrimary,
                                fontWeight = FontWeight.Bold,
                                fontFamily = RobotoMonoFontFamily
                            )
                        }

                        if (wallet.isSaved) {
                            Button(
                                onClick = { showRemoveWatchlistConfirm = true },
                                colors = ButtonDefaults.buttonColors(containerColor = FieryRed.copy(alpha = 0.2f)),
                                modifier = Modifier.testTag("remove_wallet_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete",
                                    tint = FieryRed,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                } else {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = SurfaceHighlight)
                    ) {
                        @OptIn(ExperimentalLayoutApi::class)
                        Column(modifier = Modifier.padding(12.dp)) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = wallet.nickname ?: "Tracked Wallet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                                WalletLabelBadge(
                                    labelType = wallet.walletLabel,
                                    compact = true
                                )
                            }

                            if (wallet.notes.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = wallet.notes,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Quick Alert Toggle Row on Saved Dossier View
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceDark)
                                    .border(
                                        1.dp,
                                        if (alertsEnabled) MintlayerGreen.copy(alpha = 0.55f) else BorderSubtle,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        val next = !alertsEnabled
                                        alertsEnabled = next
                                        onToggleWalletAlerts(wallet.address, next)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (alertsEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                                        contentDescription = null,
                                        tint = if (alertsEnabled) MintlayerGreen else TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (alertsEnabled) "Alerts & Phone Push: ON" else "Alerts: OFF (Muted)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (alertsEnabled) MintlayerGreen else TextMuted,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = true,
                                        modifier = Modifier
                                    )
                                }
                                Switch(
                                    checked = alertsEnabled,
                                    onCheckedChange = { next ->
                                        alertsEnabled = next
                                        onToggleWalletAlerts(wallet.address, next)
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = OnAccentSecondary,
                                        checkedTrackColor = MintlayerGreen,
                                        uncheckedThumbColor = TextMuted,
                                        uncheckedTrackColor = SurfaceElevated
                                    )
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Quick Pin Toggle Row on Saved Dossier View
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(SurfaceDark)
                                    .border(
                                        1.dp,
                                        if (pinnedState) WhaleGold.copy(alpha = 0.6f) else BorderSubtle,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        val next = !pinnedState
                                        pinnedState = next
                                        onToggleWalletPinned(wallet.address, next)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("wallet_detail_view_pin_toggle"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (pinnedState) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                        contentDescription = null,
                                        tint = if (pinnedState) WhaleGold else TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (pinnedState) "Pinned to Top & Search: ON" else "Pin to Top & Search Shortcuts",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (pinnedState) WhaleGold else TextMuted,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = true,
                                        modifier = Modifier
                                    )
                                }
                                Switch(
                                    checked = pinnedState,
                                    onCheckedChange = null,
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = OnAccentWarning,
                                        checkedTrackColor = WhaleGold,
                                        uncheckedThumbColor = TextMuted,
                                        uncheckedTrackColor = SurfaceElevated
                                    )
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showRemoveWatchlistConfirm) {
        val label = wallet.nickname?.takeIf { it.isNotBlank() } ?: wallet.address.take(18)
        SimpleConfirmDialog(
            title = "REMOVE FROM WATCHLIST?",
            body = "Remove \"$label\" from tracked watchlist addresses and mute its tracking notes/alerts? This does not affect any on-chain funds or non-custodial wallet keys.",
            confirmLabel = "Remove",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "confirm_remove_watchlist_wallet_btn",
            onConfirm = {
                showRemoveWatchlistConfirm = false
                onRemoveWallet(wallet.address)
                isEditing = true
                Toast.makeText(context, "Removed from tracking", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showRemoveWatchlistConfirm = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickDossierMetricBox(
    label: String,
    value: String,
    subValue: String,
    valueColor: Color,
    leadingIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                leadingIcon?.invoke()
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    softWrap = true
                )
            }
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = valueColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            softWrap = true
        )
    }
}
