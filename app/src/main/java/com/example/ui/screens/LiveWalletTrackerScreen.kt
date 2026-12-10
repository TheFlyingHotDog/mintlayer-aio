package com.example.ui.screens
import androidx.compose.ui.text.style.TextOverflow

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.example.data.local.TrackedWalletEntity
import com.example.data.model.Bech32mValidationStatus
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.WalletLabelType
import com.example.data.model.computeNetworkStakingStats
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.WalletLiveFlowTrackerCard
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.fitToSingleLine
import com.example.ui.theme.BorderSubtle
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
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel

/**
 * Dedicated Live Wallet Tracking Tab:
 * Everything on this screen is driven by the wallet searched in the top search bar.
 * Also allows full editing (Add, Rename/Edit, Alert Toggle, Delete, Restore Defaults)
 * of the Monitored Wallets list directly inside the Tracker tab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveWalletTrackerScreen(
    viewModel: MintlayerSurveillanceViewModel,
    selectedSectionIndex: Int = 0,
    requestAddWalletCounter: Int = 0,
    requestManageWalletsCounter: Int = 0,
    requestLinkDerivedCounter: Int = 0,
    onAddWalletRequestConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bech32mMode = LocalBech32mDisplayMode.current
    val searchQuery by viewModel.walletTrackerSearchQuery.collectAsState()
    val focusedWalletSummary by viewModel.focusedWalletSummary.collectAsState()
    val trackedWallets by viewModel.trackedWallets.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsState()
    val isStreaming by viewModel.isStreaming.collectAsState()
    val notificationPrefs by viewModel.notificationPreferences.collectAsState()
    val delegationFilterConfig by viewModel.delegationFilterConfig.collectAsState()
    val walletScopeMode by viewModel.walletScopeMode.collectAsState()
    val networkStakingStats = remember(market, poolLeaderboard) {
        market.computeNetworkStakingStats(poolLeaderboard)
    }

    var showManageListDialog by remember { mutableStateOf(false) }
    var editingWalletEntity by remember { mutableStateOf<TrackedWalletEntity?>(null) }
    var showAddOrEditDialog by remember { mutableStateOf(false) }
    var prefillAddressForAdd by remember { mutableStateOf("") }
    var showLinkDerivedDialog by remember { mutableStateOf(false) }

    LaunchedEffect(requestAddWalletCounter) {
        if (requestAddWalletCounter > 0) {
            editingWalletEntity = null
            val currentAddr = focusedWalletSummary?.address ?: searchQuery.trim()
            val alreadySaved = trackedWallets.any { it.address.equals(currentAddr, ignoreCase = true) }
            prefillAddressForAdd = if (!alreadySaved && MintlayerNetwork.isMainnetAddress(currentAddr)) currentAddr else ""
            showAddOrEditDialog = true
            onAddWalletRequestConsumed()
        }
    }

    LaunchedEffect(requestManageWalletsCounter) {
        if (requestManageWalletsCounter > 0) {
            showManageListDialog = true
        }
    }

    LaunchedEffect(requestLinkDerivedCounter) {
        if (requestLinkDerivedCounter > 0) {
            showLinkDerivedDialog = true
        }
    }

    val isSearchingTestnet = remember(searchQuery) {
        viewModel.isTestnetAddress(searchQuery) || searchQuery.contains("testnet", ignoreCase = true)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("live_wallet_tracker_screen")
    ) {
        val spacing = currentCardSpacing()
        val isSyncingFocusedWallet by viewModel.isSyncingFocusedWallet.collectAsState()
        val rawSavedPrimary = notificationPrefs.primaryWalletAddress.trim()
        val isLegacyPlaceholder = rawSavedPrimary.isBlank() ||
            MintlayerNetwork.isLegacySyntheticPlaceholderAddress(rawSavedPrimary)

        val userCustomTrackedWallet = remember(trackedWallets) {
            trackedWallets.firstOrNull { entity ->
                !viewModel.isTestnetAddress(entity.address)
            }
        }
        val currentFocusedRealAddress = focusedWalletSummary
            ?.takeIf { summary -> !summary.isTestnetExcluded }
            ?.address
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val primaryAddress = remember(rawSavedPrimary, isLegacyPlaceholder, userCustomTrackedWallet, currentFocusedRealAddress, trackedWallets) {
            if (!isLegacyPlaceholder) {
                rawSavedPrimary
            } else {
                userCustomTrackedWallet?.address
                    ?: currentFocusedRealAddress
                    ?: trackedWallets.firstOrNull { !viewModel.isTestnetAddress(it.address) }?.address
                    ?: ""
            }
        }

        val primaryWalletEntity = remember(trackedWallets, primaryAddress) {
            if (primaryAddress.isBlank()) {
                null
            } else {
                trackedWallets.firstOrNull { it.address.equals(primaryAddress, ignoreCase = true) }
            }
        }
        val isFocusedPrimary = primaryAddress.isNotBlank() &&
            focusedWalletSummary?.address?.equals(primaryAddress, ignoreCase = true) == true &&
            !isLegacyPlaceholder

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("live_wallet_tracker_content_list"),
            contentPadding = PaddingValues(
                start = spacing.listContentPadding,
                end = spacing.listContentPadding,
                top = spacing.listContentPadding,
                bottom = 64.dp
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
        ) {
            // Pinned Primary Wallet Quick-Summary Banner (Shown on Overview section)
            if (selectedSectionIndex == 0) {
                item(key = "non_custodial_wallet_core") {
                    com.example.ui.components.NonCustodialWalletHost(viewModel = viewModel)
                }
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                            .testTag("pinned_primary_wallet_banner"),
                        shape = AppThemeFlushCardShape,
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(WhaleGold.copy(alpha = 0.65f))
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = spacing.subCardPadding,
                                    end = spacing.subCardPadding,
                                    top = spacing.subCardPadding,
                                    bottom = spacing.subCardPadding + 4.dp
                                ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (primaryAddress.isBlank()) {
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "★ MY WALLET (NOT CONFIGURED)",
                                        color = WhaleGold,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        softWrap = true,
                                        modifier = Modifier.padding(end = 6.dp)
                                    )

                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(6.dp))
                                            .appTheme3dGlossPill(
                                                containerColor = MintlayerGreen.copy(alpha = 0.22f),
                                                accentColor = MintlayerGreen,
                                                cornerRadius = 6.dp,
                                                isSelected = true
                                            )
                                            .clickable {
                                                editingWalletEntity = null
                                                prefillAddressForAdd = ""
                                                showAddOrEditDialog = true
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                            .testTag("add_primary_wallet_btn"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "+ ADD / PIN WALLET",
                                            color = MintlayerGreen,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                    }
                                }

                                Text(
                                    text = "No wallet address is bundled in this app. Add or search your own Mintlayer Mainnet address (mtc1...) to track balances, UTXOs, and staking delegations privately on this phone.",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    softWrap = true
                                )
                            } else {
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "★ PRIMARY: ${primaryWalletEntity?.nickname ?: "My Mainnet Wallet"}",
                                        color = WhaleGold,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        softWrap = true,
                                        modifier = Modifier.padding(end = 6.dp)
                                    )

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(6.dp))
                                                .appTheme3dGlossPill(
                                                    containerColor = NeonCyan.copy(alpha = 0.20f),
                                                    accentColor = NeonCyan,
                                                    cornerRadius = 6.dp,
                                                    isSelected = true
                                                )
                                                .clickable(enabled = !isSyncingFocusedWallet) {
                                                    viewModel.syncFocusedWalletNow()
                                                    Toast.makeText(
                                                        context,
                                                        "Safe on-chain sync triggered (snapshot locked)",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                                .testTag("sync_primary_wallet_btn"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (isSyncingFocusedWallet) "SYNC..." else "SYNC",
                                                color = NeonCyan,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                softWrap = true
                                            )
                                        }

                                        if (!isFocusedPrimary && focusedWalletSummary != null && !focusedWalletSummary!!.isTestnetExcluded) {
                                            Box(
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .appTheme3dGlossPill(
                                                        containerColor = NeonCyan.copy(alpha = 0.24f),
                                                        accentColor = NeonCyan,
                                                        cornerRadius = 6.dp,
                                                        isSelected = true
                                                    )
                                                    .clickable {
                                                        viewModel.setPrimaryWalletAddress(focusedWalletSummary!!.address)
                                                        Toast.makeText(
                                                            context,
                                                            "Pinned as Primary Default Wallet!",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                                    .testTag("set_primary_wallet_btn"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "PIN PRIMARY",
                                                    color = NeonCyan,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp,
                                                    softWrap = true
                                                )
                                            }
                                        }

                                        val loadAccent = if (isFocusedPrimary) MintlayerGreen else WhaleGold
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(6.dp))
                                                .appTheme3dGlossPill(
                                                    containerColor = loadAccent.copy(alpha = 0.24f),
                                                    accentColor = loadAccent,
                                                    cornerRadius = 6.dp,
                                                    isSelected = true
                                                )
                                                .clickable {
                                                    val targetToLoad = if (isLegacyPlaceholder && currentFocusedRealAddress != null) {
                                                        currentFocusedRealAddress
                                                    } else {
                                                        primaryAddress
                                                    }
                                                    viewModel.setPrimaryWalletAddress(targetToLoad)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                                .testTag("load_primary_wallet_btn"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (isFocusedPrimary) "ACTIVE" else "LOAD PRIMARY",
                                                color = loadAccent,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                softWrap = true
                                            )
                                        }

                                        if (!isLegacyPlaceholder) {
                                            Box(
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .appTheme3dGlossPill(
                                                        containerColor = SurfaceElevated,
                                                        accentColor = TextSecondary,
                                                        cornerRadius = 6.dp,
                                                        isSelected = false
                                                    )
                                                    .clickable {
                                                        viewModel.clearPrimaryWalletAddress()
                                                        Toast.makeText(
                                                            context,
                                                            "Primary wallet unpinned",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                                    .testTag("clear_primary_wallet_btn"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "UNPIN",
                                                    color = TextSecondary,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp,
                                                    softWrap = true
                                                )
                                            }
                                        }
                                    }
                                }

                                TapToCopyIdentifier(
                                    rawValue = primaryAddress,
                                    copyLabel = "Primary Wallet Address",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    showPillBackground = true,
                                    pillBackgroundColor = SurfaceElevated,
                                    pillBorderColor = WhaleGold.copy(alpha = 0.6f),
                                    modifier = Modifier.testTag("copy_pinned_primary_wallet_address")
                                )
                            }
                        }
                    }
                }
            }

            if (isSearchingTestnet) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeFlushCardShape),
                        shape = AppThemeFlushCardShape,
                        colors = CardDefaults.cardColors(containerColor = FieryRed.copy(alpha = 0.16f)),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(FieryRed.copy(alpha = 0.65f))
                        )
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "⚠️ TESTNET WALLET EXCLUDED FROM LIVE TRACKING",
                                style = MaterialTheme.typography.titleSmall,
                                color = FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Searched address: $searchQuery",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Mintlayer Testnet addresses (tmt1 / tmpool1 / tmdelg1 prefixes) are strictly excluded. Enter or select a Mintlayer Mainnet address (mtc1 or ml1 prefix) in the search bar above to view live coin flows, delegations, and wallet intelligence.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else if (focusedWalletSummary != null && !focusedWalletSummary!!.isTestnetExcluded) {
                val activeWallet = focusedWalletSummary!!
                item {
                    WalletLiveFlowTrackerCard(
                        wallet = activeWallet,
                        currentPriceUsd = market.price,
                        isStreaming = isStreaming,
                        onSelectCounterpartyWallet = { counterpartyAddress ->
                            viewModel.focusWalletForTracking(counterpartyAddress)
                        },
                        onToggleSaveWallet = { summary ->
                            if (summary.isSaved) {
                                val existing = trackedWallets.firstOrNull {
                                    it.address.equals(summary.address, ignoreCase = true)
                                }
                                if (existing != null) {
                                    editingWalletEntity = existing
                                    prefillAddressForAdd = existing.address
                                    showAddOrEditDialog = true
                                } else {
                                    viewModel.removeTrackedWallet(summary.address)
                                }
                            } else {
                                editingWalletEntity = null
                                prefillAddressForAdd = summary.address
                                showAddOrEditDialog = true
                            }
                        },
                        onRequestLinkDerivedAddress = {
                            showLinkDerivedDialog = true
                        },
                        focusedSection = selectedSectionIndex,
                        delegationFilterConfig = delegationFilterConfig,
                        onUpdateDelegationMinMl = { minMl -> viewModel.setDelegationMinAmountFilter(minMl) },
                        onSetHideZeroDelegations = { hideZero -> viewModel.setHideZeroBalanceDelegations(hideZero) },
                        onResetDelegationFilter = { viewModel.resetDelegationFilter() },
                        networkStakingStats = networkStakingStats,
                        walletScopeMode = walletScopeMode,
                        onSelectScopeMode = { viewModel.setWalletScopeMode(it) }
                    )
                }
            } else {
                // Empty / Unmatched search state: Show editable Monitored Wallets list
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeFlushCardShape),
                        shape = AppThemeFlushCardShape,
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        border = CardDefaults.outlinedCardBorder().copy(
                            brush = SolidColor(BorderSubtle)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(spacing.cardInternalPadding),
                            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "MONITORED WALLETS (${trackedWallets.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = {
                                            editingWalletEntity = null
                                            prefillAddressForAdd = ""
                                            showAddOrEditDialog = true
                                        }
                                    ) {
                                        Text("+ Add Wallet", color = MintlayerGreen, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            Text(
                                text = "Tap the floating search button to enter any Mintlayer Mainnet Bech32m address (mtc1 / mpool1 / mdelg1), or tap a monitored wallet below to load it:",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )

                            trackedWallets.forEach { entity ->
                                val labelType = WalletLabelType.fromCategoryString(entity.category)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .appTheme3dSunkenWell(
                                            containerColor = SurfaceElevated,
                                            accentColor = Color(labelType.colorHex),
                                            cornerRadius = 8.dp
                                        )
                                        .clickable {
                                            viewModel.focusWalletForTracking(entity.address)
                                        }
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = entity.nickname,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                softWrap = true
                                            )
                                            Text(
                                                text = labelType.shortLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(labelType.colorHex),
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                softWrap = true
                                            )
                                        }

                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    editingWalletEntity = entity
                                                    prefillAddressForAdd = entity.address
                                                    showAddOrEditDialog = true
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "Edit Wallet",
                                                    tint = NeonCyan,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    viewModel.removeTrackedWallet(entity.address)
                                                    Toast.makeText(context, "Removed ${entity.nickname}", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "Remove Wallet",
                                                    tint = FieryRed,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = formatBech32mIdentifier(entity.address, bech32mMode),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NeonCyan,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 14.sp,
                                        softWrap = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialog 1: Manage & Edit Monitored Wallets List
    if (showManageListDialog) {
        ManageMonitoredWalletsDialog(
            trackedWallets = trackedWallets,
            onDismiss = { showManageListDialog = false },
            onSelectWalletToTrack = { addr ->
                viewModel.focusWalletForTracking(addr)
                showManageListDialog = false
            },
            onAddNewWallet = {
                editingWalletEntity = null
                val currentAddr = focusedWalletSummary?.address ?: searchQuery.trim()
                val alreadySaved = trackedWallets.any { it.address.equals(currentAddr, ignoreCase = true) }
                prefillAddressForAdd = if (!alreadySaved && MintlayerNetwork.isMainnetAddress(currentAddr)) currentAddr else ""
                showAddOrEditDialog = true
            },
            onEditWallet = { entity ->
                editingWalletEntity = entity
                prefillAddressForAdd = entity.address
                showAddOrEditDialog = true
            },
            onToggleAlerts = { entity, enabled ->
                viewModel.setTrackedWalletAlertsEnabled(entity.address, enabled)
            },
            onDeleteWallet = { entity ->
                viewModel.removeTrackedWallet(entity.address)
                Toast.makeText(context, "Removed ${entity.nickname} from monitored wallets", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Dialog 2: Add or Edit a Single Monitored Wallet
    if (showAddOrEditDialog) {
        AddOrEditMonitoredWalletDialog(
            existingWallet = editingWalletEntity,
            prefillAddress = prefillAddressForAdd,
            currentSearchedAddress = focusedWalletSummary?.address ?: searchQuery.trim(),
            onDismiss = {
                showAddOrEditDialog = false
                editingWalletEntity = null
            },
            onSave = { originalAddr, newAddr, nickname, category, notes, alertsEnabled ->
                if (originalAddr != null) {
                    viewModel.updateTrackedWallet(
                        originalAddress = originalAddr,
                        newAddress = newAddr,
                        nickname = nickname,
                        category = category,
                        notes = notes,
                        alertsEnabled = alertsEnabled,
                        onSuccess = {
                            Toast.makeText(context, "Updated monitored wallet: $nickname", Toast.LENGTH_SHORT).show()
                            showAddOrEditDialog = false
                            editingWalletEntity = null
                        },
                        onError = { errMsg ->
                            Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
                        }
                    )
                } else {
                    viewModel.saveTrackedWallet(
                        address = newAddr,
                        nickname = nickname,
                        category = category,
                        notes = notes,
                        alertsEnabled = alertsEnabled,
                        onSuccess = {
                            viewModel.focusWalletForTracking(newAddr)
                            Toast.makeText(context, "Added monitored wallet: $nickname", Toast.LENGTH_SHORT).show()
                            showAddOrEditDialog = false
                            editingWalletEntity = null
                        },
                        onError = { errMsg ->
                            Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
                        }
                    )
                }
            },
            onDelete = editingWalletEntity?.let { entityToDelete ->
                {
                    viewModel.removeTrackedWallet(entityToDelete.address)
                    Toast.makeText(context, "Removed ${entityToDelete.nickname}", Toast.LENGTH_SHORT).show()
                    showAddOrEditDialog = false
                    editingWalletEntity = null
                }
            }
        )
    }

    // Dialog 3: Link Additional Derived HD Address(es) to Active Wallet Cluster
    if (showLinkDerivedDialog && focusedWalletSummary != null) {
        val activeSummary = focusedWalletSummary!!
        LinkDerivedHdAddressDialog(
            primaryAddress = activeSummary.address,
            existingDerivedCount = activeSummary.derivedAddresses.size.coerceAtLeast(1),
            onDismiss = { showLinkDerivedDialog = false },
            onLinkAddresses = { rawInput ->
                viewModel.linkDerivedAddressToWallet(
                    primaryAddress = activeSummary.address,
                    newDerivedAddress = rawInput,
                    onSuccess = {
                        Toast.makeText(
                            context,
                            "Linked derived HD address(es) & recalculated wallet totals",
                            Toast.LENGTH_SHORT
                        ).show()
                        showLinkDerivedDialog = false
                    },
                    onError = { errMsg ->
                        Toast.makeText(context, errMsg, Toast.LENGTH_LONG).show()
                    }
                )
            }
        )
    }
}

@Composable
private fun ManageMonitoredWalletsDialog(
    trackedWallets: List<TrackedWalletEntity>,
    onDismiss: () -> Unit,
    onSelectWalletToTrack: (String) -> Unit,
    onAddNewWallet: () -> Unit,
    onEditWallet: (TrackedWalletEntity) -> Unit,
    onToggleAlerts: (TrackedWalletEntity, Boolean) -> Unit,
    onDeleteWallet: (TrackedWalletEntity) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        modifier = Modifier.testTag("tracker_edit_monitored_wallets_dialog"),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        text = "EDIT MONITORED WALLETS",
                        style = MaterialTheme.typography.titleMedium,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        softWrap = true
                    )
                    Text(
                        text = "${trackedWallets.size} Wallets in Quick-Select Bar",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        softWrap = true
                    )
                }

                Button(
                    onClick = onAddNewWallet,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintlayerGreen,
                        contentColor = OnAccentSecondary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .testTag("dialog_add_new_monitored_wallet_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "ADD",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        softWrap = true
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (trackedWallets.isEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Your Monitored Wallets list is empty.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Tap '+ ADD' above to add any Mintlayer Mainnet Bech32m wallet (mtc1 / mpool1 / mdelg1).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                } else {
                    trackedWallets.forEach { entity ->
                        val labelType = WalletLabelType.fromCategoryString(entity.category)
                        val alertsEnabled = entity.alertOnWithdrawal || entity.alertOnTrade
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                            border = CardDefaults.outlinedCardBorder().copy(
                                brush = SolidColor(BorderSubtle)
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { onSelectWalletToTrack(entity.address) }
                                            .padding(end = 6.dp)
                                    ) {
                                        Text(
                                            text = entity.nickname,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            softWrap = true
                                        )
                                        Text(
                                            text = labelType.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(labelType.colorHex),
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        IconButton(
                                            onClick = { onToggleAlerts(entity, !alertsEnabled) },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (alertsEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                                                contentDescription = "Toggle Alerts",
                                                tint = if (alertsEnabled) MintlayerGreen else TextMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onEditWallet(entity) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("manage_edit_wallet_${entity.address}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "Edit ${entity.nickname}",
                                                tint = NeonCyan,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteWallet(entity) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("manage_delete_wallet_${entity.address}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = "Remove ${entity.nickname}",
                                                tint = FieryRed,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = formatBech32mIdentifier(entity.address, LocalBech32mDisplayMode.current),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = NeonCyan, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun AddOrEditMonitoredWalletDialog(
    existingWallet: TrackedWalletEntity?,
    prefillAddress: String,
    currentSearchedAddress: String,
    onDismiss: () -> Unit,
    onSave: (originalAddress: String?, newAddress: String, nickname: String, category: String, notes: String, alertsEnabled: Boolean) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isEditing = existingWallet != null

    var address by remember(existingWallet, prefillAddress) {
        mutableStateOf(existingWallet?.address ?: prefillAddress)
    }
    var nickname by remember(existingWallet) {
        mutableStateOf(existingWallet?.nickname ?: "")
    }
    var selectedLabelType by remember(existingWallet) {
        mutableStateOf(
            existingWallet?.let { WalletLabelType.fromCategoryString(it.category) }
                ?: WalletLabelType.RETAIL
        )
    }
    var notes by remember(existingWallet) {
        mutableStateOf(existingWallet?.notes ?: "")
    }
    var alertsEnabled by remember(existingWallet) {
        mutableStateOf(existingWallet?.let { it.alertOnWithdrawal || it.alertOnTrade } ?: true)
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        modifier = Modifier.testTag("tracker_add_or_edit_wallet_dialog"),
        title = {
            Text(
                text = if (isEditing) "EDIT MONITORED WALLET" else "ADD MONITORED WALLET",
                style = MaterialTheme.typography.titleMedium,
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = nickname,
                    onValueChange = { nickname = it },
                    label = { Text("Wallet Nickname (e.g., My Mainnet Staker)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monitored_wallet_nickname_input")
                )

                OutlinedTextField(
                    value = address,
                    onValueChange = {
                        address = it
                        errorText = null
                    },
                    label = { Text("Mainnet Bech32m Address (mtc1 / mpool1 / mdelg1)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clip = com.example.ui.components.safeReadClipboardText(context)
                                if (!clip.isNullOrBlank()) {
                                    address = clip
                                    errorText = null
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste Address",
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monitored_wallet_address_input")
                )

                if (!isEditing &&
                    currentSearchedAddress.isNotBlank() &&
                    MintlayerNetwork.isMainnetAddress(currentSearchedAddress) &&
                    !address.equals(currentSearchedAddress, ignoreCase = true)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                            .clickable {
                                address = currentSearchedAddress
                                errorText = null
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Use currently searched address",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = FieryRed
                    )
                }

                Text(
                    text = "WALLET CATEGORY",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WalletLabelType.entries.forEach { labelType ->
                        val isSelected = selectedLabelType == labelType
                        val chipColor = Color(labelType.colorHex)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) chipColor.copy(alpha = 0.22f) else SurfaceElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) chipColor else BorderSubtle,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { selectedLabelType = labelType }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = labelType.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) chipColor else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Surveillance Notes (Optional)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Phone Alerts for Wallet",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (alertsEnabled) "Notify on trades & transfers" else "Muted for this wallet",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (alertsEnabled) MintlayerGreen else TextMuted
                        )
                    }
                    Switch(
                        checked = alertsEnabled,
                        onCheckedChange = { alertsEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentSecondary,
                            checkedTrackColor = MintlayerGreen
                        )
                    )
                }

                if (isEditing && onDelete != null) {
                    Button(
                        onClick = onDelete,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FieryRed.copy(alpha = 0.18f),
                            contentColor = FieryRed
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_monitored_wallet_in_edit_dialog_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Remove from Monitored Wallets",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanAddr = address.trim()
                    val bech32Validation = MintlayerBech32mCodec.validate(cleanAddr)
                    when {
                        cleanAddr.isBlank() -> {
                            errorText = "Please enter a Mintlayer Mainnet Bech32m address (mtc1 / mpool1 / mdelg1)."
                        }
                        bech32Validation.status == Bech32mValidationStatus.TESTNET_REJECTED || MintlayerNetwork.isTestnetAddress(cleanAddr) -> {
                            errorText = "Testnet addresses (tmt1 / tmpool1 / tmdelg1) are excluded. Enter a Mainnet Bech32m address."
                        }
                        !bech32Validation.isValidMainnet -> {
                            errorText = bech32Validation.diagnosticMessage
                        }
                        else -> {
                            val finalNickname = nickname.trim().ifBlank {
                                "Monitored (${cleanAddr.take(8)})"
                            }
                            onSave(
                                existingWallet?.address,
                                cleanAddr,
                                finalNickname,
                                selectedLabelType.displayName,
                                notes.trim(),
                                alertsEnabled
                            )
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonCyan,
                    contentColor = OnAccentPrimary
                ),
                modifier = Modifier.testTag("save_monitored_wallet_btn")
            ) {
                Text(
                    text = if (isEditing) "Save Changes" else "Add Wallet",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}

@Composable
private fun LinkDerivedHdAddressDialog(
    primaryAddress: String,
    existingDerivedCount: Int,
    onDismiss: () -> Unit,
    onLinkAddresses: (String) -> Unit
) {
    val context = LocalContext.current
    var derivedInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        modifier = Modifier.testTag("link_derived_hd_address_dialog"),
        title = {
            Column {
                Text(
                    text = "LINK DERIVED HD ADDRESS(ES)",
                    style = MaterialTheme.typography.titleMedium,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Currently clustering $existingDerivedCount derived address(es)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Our UTXO HD Graph Engine automatically discovers change outputs, co-spent inputs, and delegation spend keys. If your HD wallet also generated a separate receiving address that has never co-spent with the seed address, paste it below (you can paste multiple mtc1... addresses separated by commas or spaces):",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceElevated)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "PRIMARY HD CLUSTER SEED",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily
                    )
                    TapToCopyIdentifier(
                        rawValue = primaryAddress,
                        copyLabel = "Primary HD Seed Address",
                        color = NeonCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                OutlinedTextField(
                    value = derivedInput,
                    onValueChange = { derivedInput = it },
                    label = { Text("Derived HD Address(es) (mtc1... / mptc1...)") },
                    placeholder = { Text("Paste mtc1q... address(es)") },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clip = com.example.ui.components.safeReadClipboardText(context)
                                if (!clip.isNullOrBlank()) {
                                    derivedInput = clip
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste Derived Address",
                                tint = NeonCyan
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("link_derived_hd_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onLinkAddresses(derivedInput) },
                enabled = derivedInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MintlayerGreen,
                    contentColor = OnAccentSecondary
                ),
                modifier = Modifier.testTag("confirm_link_derived_hd_btn")
            ) {
                Text(
                    text = "LINK & AGGREGATE TOTALS",
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextMuted)
            }
        }
    )
}
