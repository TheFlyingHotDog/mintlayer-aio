package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.example.data.local.SavedAddressFolder
import com.example.data.local.SavedAddressFolderStore
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.Bech32mValidationStatus
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.WalletLabelType
import com.example.data.model.WalletSummary
import com.example.data.model.computeNetworkStakingStats
import com.example.data.model.computeStakeAnalyticsSummary
import com.example.data.model.formatBech32mIdentifier
import com.example.data.model.formatEmbeddedBech32mInText
import com.example.data.repository.MintlayerRepository
import com.example.ui.components.ActiveStakingPositionsHost
import com.example.ui.components.DropdownMenu
import com.example.ui.components.DropdownMenuItem
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.NetworkStakingStatusStrip
import com.example.ui.components.StakingPoolLeaderboardAndCalculatorCard
import com.example.ui.components.StakingPoolStatusExplorerCard
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.TrackedWalletYieldBenchmarkCard
import com.example.ui.components.WalletLabelBadge
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.fitToSingleLine
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel

private enum class AddressBookTypeFilter {
    ALL,
    WALLETS,
    POOLS
}

@Composable
fun WalletExplorerScreen(
    viewModel: MintlayerSurveillanceViewModel,
    selectedSectionIndex: Int = 0,
    selectedEntityFilter: WalletLabelType? = null,
    onClearEntityFilter: () -> Unit = {},
    requestAddWalletCounter: Int = 0,
    onAddWalletRequestConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val trackedWallets by viewModel.trackedWallets.collectAsState()
    val topExitWallets by viewModel.topExitWallets.collectAsState()
    val focusedWalletSummary by viewModel.focusedWalletSummary.collectAsState()
    val verifiedSummaries by viewModel.verifiedSummariesFlow.collectAsState()
    val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val allMainnetWithdrawals by viewModel.allMainnetWithdrawals.collectAsState()
    val bech32mMode = LocalBech32mDisplayMode.current
    val networkStakingStats = remember(market, poolLeaderboard) {
        market.computeNetworkStakingStats(poolLeaderboard)
    }
    val stakeAnalyticsSummary = remember(market, poolLeaderboard, focusedWalletSummary, allMainnetWithdrawals) {
        computeStakeAnalyticsSummary(
            market = market,
            pools = poolLeaderboard,
            focusedWallet = focusedWalletSummary,
            observedFlows = allMainnetWithdrawals
        )
    }

    var showAddDialog by remember { mutableStateOf(false) }
    var selectedCalculatorPoolId by remember { mutableStateOf<String?>(null) }
    var typeFilter by remember { mutableStateOf(AddressBookTypeFilter.ALL) }

    val poolCount = remember(trackedWallets) {
        trackedWallets.count { it.address.trim().startsWith("mpool1", ignoreCase = true) }
    }
    val walletCount = (trackedWallets.size - poolCount).coerceAtLeast(0)

    LaunchedEffect(poolCount, walletCount) {
        if ((typeFilter == AddressBookTypeFilter.POOLS && poolCount == 0) ||
            (typeFilter == AddressBookTypeFilter.WALLETS && walletCount == 0)
        ) {
            typeFilter = AddressBookTypeFilter.ALL
        }
    }

    LaunchedEffect(requestAddWalletCounter) {
        if (requestAddWalletCounter > 0) {
            showAddDialog = true
            onAddWalletRequestConsumed()
        }
    }

    val filteredSavedWallets = remember(trackedWallets, selectedEntityFilter, typeFilter) {
        trackedWallets.filter { wallet ->
            val walletLabel = WalletLabelType.fromCategoryString(wallet.category)
            val matchesEntity = selectedEntityFilter == null || walletLabel == selectedEntityFilter
            val isPool = wallet.address.trim().startsWith("mpool1", ignoreCase = true)
            val matchesType = when (typeFilter) {
                AddressBookTypeFilter.ALL -> true
                AddressBookTypeFilter.POOLS -> isPool
                AddressBookTypeFilter.WALLETS -> !isPool
            }
            matchesEntity && matchesType
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("wallet_explorer_screen")
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            val spacing = currentCardSpacing()

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("wallets_list"),
                contentPadding = PaddingValues(
                    start = spacing.listContentPadding,
                    end = spacing.listContentPadding,
                    top = spacing.listContentPadding,
                    bottom = 64.dp
                ),
                verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
            ) {
                // Section 1: Clean Flat Address Book & Watched Pools (Zero Duplicate Wallet Card, Zero Folders)
                if (selectedSectionIndex == 0) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceElevated)
                    ) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = WhaleGold,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "ADDRESS BOOK (${filteredSavedWallets.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true
                                )
                            }

                            Text(
                                text = "+ Save Address",
                                style = MaterialTheme.typography.labelSmall,
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { showAddDialog = true }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                    .testTag("address_book_inline_add_btn")
                            )
                        }

                        if (poolCount > 0 && walletCount > 0) {
                            HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceDark)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    Triple(AddressBookTypeFilter.ALL, "All (${trackedWallets.size})", NeonCyan),
                                    Triple(AddressBookTypeFilter.WALLETS, "Wallets ($walletCount)", MintlayerGreen),
                                    Triple(AddressBookTypeFilter.POOLS, "Pools ($poolCount)", WhaleGold)
                                ).forEach { (filterOption, label, accent) ->
                                    val isSel = typeFilter == filterOption
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSel) accent.copy(alpha = 0.22f) else SurfaceElevated)
                                            .border(1.dp, if (isSel) accent else BorderSubtle, RoundedCornerShape(8.dp))
                                            .clickable { typeFilter = filterOption }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                            .testTag("address_book_filter_${filterOption.name}")
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (isSel) accent else TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = if (isSel) FontWeight.Black else FontWeight.SemiBold,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                    }
                }

                if (filteredSavedWallets.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .appThemeTactileSurface(shape = AppThemeFlushCardShape),
                            shape = AppThemeFlushCardShape,
                            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                            border = CardDefaults.outlinedCardBorder().copy(
                                width = AppThemeBorderWidth,
                                brush = SolidColor(BorderSubtle)
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.StarBorder,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "No saved addresses or pools yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Tap + above to save frequently used Mintlayer addresses (mtc1...) or watched staking pools (mpool1...) for quick access and optional alerts.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(filteredSavedWallets, key = { it.address }) { wallet ->
                        val liveVerified = verifiedSummaries[wallet.address.trim().lowercase()]
                            ?: focusedWalletSummary?.takeIf { it.address.equals(wallet.address, ignoreCase = true) }
                        val openInspection: () -> Unit = {
                            val cleanAddr = wallet.address.trim()
                            if (cleanAddr.startsWith("mpool1", ignoreCase = true)) {
                                val matchingPool = poolLeaderboard.firstOrNull {
                                    it.poolId.equals(cleanAddr, ignoreCase = true)
                                }
                                if (matchingPool != null) {
                                    viewModel.inspectStakingPool(matchingPool)
                                } else {
                                    viewModel.inspectWallet(cleanAddr)
                                }
                            } else {
                                viewModel.inspectWallet(cleanAddr)
                            }
                        }
                        SavedWalletCard(
                            wallet = wallet,
                            verifiedSummary = liveVerified,
                            isFocused = focusedWalletSummary?.address?.equals(wallet.address, ignoreCase = true) == true,
                            onFocusFlow = openInspection,
                            onToggleAlerts = { enabled ->
                                viewModel.setTrackedWalletAlertsEnabled(wallet.address, enabled)
                                Toast.makeText(
                                    context,
                                    if (enabled) "Alerts ENABLED for ${wallet.nickname}" else "Alerts MUTED for ${wallet.nickname}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onInspect = openInspection,
                            onDelete = { viewModel.removeTrackedWallet(wallet.address) }
                        )
                    }
                }
                }

                // Section 2: Top Exchange Exit Wallets (Classified by Entity Type, Zero Truncation)
                if (selectedSectionIndex == 1) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceElevated)
                    ) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MintlayerGreen)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "NOTABLE ADDRESSES",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true
                                )
                            }

                            Text(
                                text = "Standard / Pool",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                softWrap = true
                            )
                        }
                        HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
                    }
                }

                items(topExitWallets) { (address, volume) ->
                    val savedEntity = trackedWallets.firstOrNull { it.address.equals(address, ignoreCase = true) }
                    val isAlreadySaved = savedEntity != null
                    val classification = remember(address, savedEntity?.category) {
                        MintlayerRepository.classifyAddressHeuristically(address, savedEntity?.category)
                    }

                    if (selectedEntityFilter == null || classification.labelType == selectedEntityFilter) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                                .clickable { viewModel.openWalletInLiveTracker(address) },
                            shape = AppThemeFlushCardShape,
                            colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                            border = CardDefaults.outlinedCardBorder().copy(
                                width = AppThemeBorderWidth,
                                brush = SolidColor(BorderSubtle)
                            )
                        ) {
                            @OptIn(ExperimentalLayoutApi::class)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(spacing.cardInternalPadding)
                            ) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    WalletLabelBadge(
                                        labelType = classification.labelType,
                                        compact = false
                                    )

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "+${String.format("%,.2f", volume)} ML",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MintlayerGreen,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            softWrap = true
                                        )

                                        IconButton(
                                            onClick = {
                                                if (isAlreadySaved) {
                                                    viewModel.removeTrackedWallet(address)
                                                } else {
                                                    viewModel.saveTrackedWallet(
                                                        address = address,
                                                        nickname = classification.subTag,
                                                        category = classification.labelType.displayName,
                                                        notes = classification.reason
                                                    )
                                                }
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isAlreadySaved) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                                contentDescription = "Track",
                                                tint = if (isAlreadySaved) WhaleGold else TextMuted,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                TapToCopyIdentifier(
                                    rawValue = address,
                                    copyLabel = "Sinkhole Wallet Address",
                                    color = if (isAlreadySaved) WhaleGold else NeonCyan,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("copy_sinkhole_wallet_$address")
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = "${classification.subTag} • ${formatEmbeddedBech32mInText(classification.reason, bech32mMode)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
                }

                // Section 3: Mainnet Staking Pools, Yield Benchmark, Calculator & Status Explorer
                if (selectedSectionIndex == 2) {
                    item {
                        NetworkStakingStatusStrip(stats = networkStakingStats)
                    }
                    item {
                        ActiveStakingPositionsHost(
                            viewModel = viewModel,
                            pools = poolLeaderboard
                        )
                    }
                    item {
                        TrackedWalletYieldBenchmarkCard(
                            benchmark = stakeAnalyticsSummary.walletBenchmark,
                            onInspectOptimalPool = {
                                val optId = stakeAnalyticsSummary.walletBenchmark.topOptimalPoolId
                                poolLeaderboard.firstOrNull { it.poolId.equals(optId, ignoreCase = true) }
                                    ?.let { viewModel.inspectStakingPool(it) }
                            },
                            onOpenFullAnalytics = { viewModel.openStakingPoolsAnalyticsHub() }
                        )
                    }
                    item {
                        val hideBalances by viewModel.hideBalances.collectAsState()
                        StakingPoolLeaderboardAndCalculatorCard(
                            pools = poolLeaderboard,
                            spotPriceUsd = market.price,
                            initialStakeMl = (focusedWalletSummary?.totalControlledMl ?: 120_000.0).coerceAtLeast(40_000.0),
                            focusedWalletLabel = focusedWalletSummary?.nickname,
                            onInspectWallet = { viewModel.inspectWallet(it) },
                            showLeaderboard = false,
                            networkStakingStats = null,
                            selectedPoolIdOverride = selectedCalculatorPoolId,
                            onSelectPoolId = { selectedCalculatorPoolId = it },
                            hideBalances = hideBalances
                        )
                    }
                    item {
                        val watchedPoolIds by viewModel.watchedStakingPoolIds.collectAsState()
                        val vaultProfile by viewModel.nonCustodialVaultProfile.collectAsState()
                        StakingPoolStatusExplorerCard(
                            pools = poolLeaderboard,
                            spotPriceUsd = market.price,
                            selectedCalculatorPoolId = selectedCalculatorPoolId,
                            onInspectPool = { viewModel.inspectStakingPool(it) },
                            onTrackOperatorWallet = { viewModel.openWalletInLiveTracker(it) },
                            onSelectForCalculator = { selectedCalculatorPoolId = it.poolId },
                            onRefreshPools = { viewModel.refreshStakingPoolsNow() },
                            watchedPoolIds = watchedPoolIds,
                            onToggleWatchPool = { viewModel.toggleWatchedStakingPool(it) },
                            onCreateDelegation = { pool ->
                                if (!viewModel.openCreateDelegationSheet(pool)) {
                                    val msg = if (vaultProfile == null) {
                                        "Create or import a non-custodial wallet in the Wallet tab to delegate ML."
                                    } else {
                                        "Syncing HD wallet UTXOs… tap Create Delegation again in a moment."
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddWalletDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { address, nickname, category, notes, alertsEnabled ->
                viewModel.saveTrackedWallet(
                    address = address,
                    nickname = nickname,
                    category = category,
                    notes = notes,
                    alertsEnabled = alertsEnabled
                )
                showAddDialog = false
                Toast.makeText(
                    context,
                    "Saved • Alerts ${if (alertsEnabled) "ON" else "OFF"}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }
}

@Composable
fun SavedWalletCard(
    wallet: TrackedWalletEntity,
    verifiedSummary: WalletSummary? = null,
    isFocused: Boolean = false,
    onFocusFlow: () -> Unit = {},
    onToggleAlerts: (Boolean) -> Unit = {},
    onInspect: () -> Unit,
    onDelete: () -> Unit
) {
    val bech32mMode = LocalBech32mDisplayMode.current
    val alertsEnabled = wallet.alertOnWithdrawal || wallet.alertOnTrade
    val cleanAddr = wallet.address.trim()
    val (typeBadgeLabel, typeBadgeColor) = when {
        cleanAddr.startsWith("mpool1", ignoreCase = true) -> "STAKING POOL" to WhaleGold
        cleanAddr.startsWith("mdelg1", ignoreCase = true) -> "DELEGATION" to NeonCyan
        else -> "WALLET" to MintlayerGreen
    }

    val spacing = currentCardSpacing()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .clickable { onFocusFlow() }
            .testTag("saved_wallet_card_${wallet.address}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            width = AppThemeBorderWidth,
            brush = SolidColor(
                if (isFocused) NeonCyan else typeBadgeColor.copy(alpha = 0.4f)
            )
        )
    ) {
        @OptIn(ExperimentalLayoutApi::class)
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            // Row 1: Clean Address Type Pill on left, Alert Toggle + Delete on right
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(typeBadgeColor.copy(alpha = 0.16f))
                        .border(1.dp, typeBadgeColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("saved_wallet_type_badge_${wallet.address}")
                ) {
                    Text(
                        text = typeBadgeLabel,
                        color = typeBadgeColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Per-Wallet Alert Toggle Pill Button
                    val alertColor = if (alertsEnabled) MintlayerGreen else TextMuted
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (alertsEnabled) MintlayerGreen.copy(alpha = 0.18f) else SurfaceElevated
                            )
                            .border(
                                1.dp,
                                if (alertsEnabled) MintlayerGreen.copy(alpha = 0.6f) else BorderSubtle,
                                RoundedCornerShape(6.dp)
                            )
                        .clickable { onToggleAlerts(!alertsEnabled) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("toggle_wallet_alerts_${wallet.address}")
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (alertsEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                                contentDescription = if (alertsEnabled) "Disable Alerts" else "Enable Alerts",
                                tint = alertColor,
                                modifier = Modifier
                                    .size(15.dp)
                                    .align(Alignment.CenterVertically)
                            )
                            Text(
                                text = if (alertsEnabled) "ALERTS ON" else "ALERTS OFF",
                                style = MaterialTheme.typography.labelSmall,
                                color = alertColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }

                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove",
                            tint = FieryRed.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Row 2: Full-width Wallet Nickname (Wraps cleanly if needed)
            Text(
                text = wallet.nickname,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                softWrap = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Row 3: Wallet Address (tap address to copy; tap card/buttons to inspect; respects FULL vs COMPACT toggle)
            TapToCopyIdentifier(
                rawValue = wallet.address,
                copyLabel = "Saved Wallet Address",
                color = NeonCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.testTag("copy_saved_wallet_address_${wallet.address}")
            )

            if (wallet.notes.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = formatEmbeddedBech32mInText(wallet.notes, bech32mMode),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            val effectiveControlledMl = if (verifiedSummary != null && (verifiedSummary.isAuthoritativeLiveScan || verifiedSummary.totalControlledMl > 0.0)) {
                verifiedSummary.totalControlledMl
            } else {
                wallet.cachedBalance
            }
            val effectiveLiquidMl = verifiedSummary?.liquidBalanceMl ?: 0.0
            val effectiveLockedMl = verifiedSummary?.lockedBalanceMl ?: 0.0
            val effectiveStakedMl = verifiedSummary?.stakedBalanceMl ?: 0.0
            val effectiveDlgCount = verifiedSummary?.delegationCount ?: 0
            val effectiveAddrCount = verifiedSummary?.derivedAddressCount?.coerceAtLeast(1) ?: 1

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Total Controlled: ${String.format(java.util.Locale.US, "%,.2f", effectiveControlledMl)} ML",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .align(Alignment.CenterVertically)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceElevated)
                        .border(1.dp, NeonCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .clickable { onInspect() }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("deep_dive_btn_${wallet.address}")
                ) {
                    Text(
                        text = "Inspect",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            if (verifiedSummary != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Liq: ${String.format(java.util.Locale.US, "%,.2f", effectiveLiquidMl)} • Lock: ${String.format(java.util.Locale.US, "%,.2f", effectiveLockedMl)} • Stk: ${String.format(java.util.Locale.US, "%,.2f", effectiveStakedMl)} ML ($effectiveDlgCount Dlg • $effectiveAddrCount Addrs)",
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

@Composable
fun AddWalletDialog(
    onDismiss: () -> Unit,
    onAdd: (address: String, nickname: String, category: String, notes: String, alertsEnabled: Boolean) -> Unit
) {
    val context = LocalContext.current
    var address by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var alertsEnabled by remember { mutableStateOf(true) }

    val bech32mResult = remember(address) {
        MintlayerBech32mCodec.validate(address)
    }
    val isTestnet = remember(address, bech32mResult) {
        bech32mResult.status == Bech32mValidationStatus.TESTNET_REJECTED ||
            MintlayerNetwork.isTestnetAddress(address) ||
            address.contains("testnet", ignoreCase = true)
    }
    val isMainnetValid = remember(address, bech32mResult, isTestnet) {
        !isTestnet && bech32mResult.isValidMainnet &&
            bech32mResult.hrp in setOf("mtc", "mpkc", "mshc", "mptc", "mpool", "mdelg")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            securePolicy = com.example.ui.components.LocalSecureDialogPolicy.current
        ),
        title = {
            Text(
                text = "SAVE ADDRESS OR POOL",
                style = MaterialTheme.typography.titleMedium,
                fontFamily = RobotoMonoFontFamily,
                color = NeonCyan,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Mintlayer Address or Pool (mtc1 / mpool1 / mdelg1)") },
                    placeholder = { Text("Paste Mainnet address or pool ID") },
                    trailingIcon = {
                        IconButton(onClick = {
                            val clip = com.example.ui.components.safeReadClipboardText(context)
                            if (!clip.isNullOrBlank()) address = clip
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Paste", tint = NeonCyan)
                        }
                    },
                    isError = isTestnet || (address.isNotBlank() && !isMainnetValid),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (isTestnet || (address.isNotBlank() && !isMainnetValid)) FieryRed else NeonCyan,
                        unfocusedBorderColor = if (isTestnet || (address.isNotBlank() && !isMainnetValid)) FieryRed.copy(alpha = 0.7f) else BorderSubtle,
                        errorBorderColor = FieryRed,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("add_dialog_address")
                )

                if (isTestnet) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = FieryRed.copy(alpha = 0.18f)),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(FieryRed.copy(alpha = 0.6f))
                        )
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "TESTNET ADDRESS NOT SUPPORTED",
                                style = MaterialTheme.typography.labelSmall,
                                color = FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Mintlayer Testnet addresses (tmt1 / tmpool1 / tmdelg1) cannot be saved. Enter a Mintlayer Mainnet address (mtc1 / mpool1 / mdelg1).",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                        }
                    }
                } else if (address.isNotBlank() && !isMainnetValid) {
                    Text(
                        text = bech32mResult.diagnosticMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = FieryRed
                    )
                } else if (address.isNotBlank() && isMainnetValid) {
                    Text(
                        text = "✓ ${bech32mResult.diagnosticMessage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily
                    )
                }

                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    label = { Text("Name / Label") },
                    placeholder = { Text("e.g. Desktop Wallet, Cold Storage, My Pool") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("add_dialog_nickname")
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Note (Optional)") },
                    placeholder = { Text("Optional memo") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("add_dialog_notes")
                )

                // Per-Address Alert Toggle in Add Dialog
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
                            text = "Activity Alerts",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (alertsEnabled) MintlayerGreen else TextSecondary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (alertsEnabled) "Notify on transactions or pool status changes" else "Saved without notifications",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = alertsEnabled,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentSecondary,
                            checkedTrackColor = MintlayerGreen,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = SurfaceDark
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isMainnetValid) {
                        val cleanAddr = address.trim()
                        val isPool = cleanAddr.startsWith("mpool1", ignoreCase = true)
                        val autoCategory = if (isPool) "Staking Pool" else "Personal"
                        val defaultName = if (isPool) "Pool ${cleanAddr.take(10)}" else "Wallet ${cleanAddr.take(10)}"
                        onAdd(
                            cleanAddr,
                            nickname.trim().ifBlank { defaultName },
                            autoCategory,
                            notes.trim(),
                            alertsEnabled
                        )
                    }
                },
                enabled = isMainnetValid,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonCyan,
                    disabledContainerColor = SurfaceElevated
                ),
                modifier = Modifier.testTag("confirm_add_wallet_btn")
            ) {
                Text(
                    "SAVE",
                    color = if (isMainnetValid) OnAccentPrimary else TextMuted,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", color = TextMuted)
            }
        },
        containerColor = SurfaceDark
    )
}
