package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import com.example.data.model.WalletSummary
import com.example.data.model.formatEmbeddedBech32mInText
import com.example.ui.components.LocalBech32mDisplayMode
import com.example.ui.components.Mintlayer3dIconKind
import com.example.ui.components.Recessed3dWell
import com.example.ui.components.SimpleConfirmDialog
import com.example.ui.components.Tactile3dPill
import com.example.ui.components.Tactile3dSectionHeader
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.rememberLiveTickerNowMs
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel

private enum class AddressBookTypeFilter {
    ALL,
    PINNED,
    WALLETS,
    POOLS
}

@Composable
fun WalletExplorerScreen(
    viewModel: MintlayerSurveillanceViewModel,
    selectedEntityFilter: WalletLabelType? = null,
    requestAddWalletCounter: Int = 0,
    onAddWalletRequestConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val trackedWallets by viewModel.trackedWallets.collectAsState()
    val focusedWalletSummary by viewModel.focusedWalletSummary.collectAsState()
    val verifiedSummaries by viewModel.verifiedSummariesFlow.collectAsState()
    val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val observedBlockTimeSec by viewModel.poolOpsObservedBlockTimeSec.collectAsState()

    var showAddDialog by remember { mutableStateOf(false) }
    var typeFilter by remember { mutableStateOf(AddressBookTypeFilter.ALL) }
    var pendingDeleteWallet by remember { mutableStateOf<TrackedWalletEntity?>(null) }

    val poolCount = remember(trackedWallets) {
        trackedWallets.count { it.address.trim().startsWith("mpool1", ignoreCase = true) }
    }
    val walletCount = (trackedWallets.size - poolCount).coerceAtLeast(0)
    val pinnedCount = remember(trackedWallets) {
        trackedWallets.count { it.isPinned }
    }

    LaunchedEffect(poolCount, walletCount, pinnedCount) {
        if ((typeFilter == AddressBookTypeFilter.POOLS && poolCount == 0) ||
            (typeFilter == AddressBookTypeFilter.WALLETS && walletCount == 0) ||
            (typeFilter == AddressBookTypeFilter.PINNED && pinnedCount == 0)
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
                AddressBookTypeFilter.PINNED -> wallet.isPinned
                AddressBookTypeFilter.POOLS -> isPool
                AddressBookTypeFilter.WALLETS -> !isPool
            }
            matchesEntity && matchesType
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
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
                    top = 2.dp,
                    bottom = 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
            ) {
                // Sculpted 3D Address Book & Watched Pools Header
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = WhaleGold),
                        shape = AppThemeCardShape,
                        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                        border = CardDefaults.outlinedCardBorder().copy(
                            width = AppThemeBorderWidth,
                            brush = SolidColor(WhaleGold.copy(alpha = 0.45f))
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(spacing.cardInternalPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Tactile3dSectionHeader(
                                title = "ADDRESS BOOK (${filteredSavedWallets.size})",
                                subtitle = "Saved mtc1 wallets & watched mpool1 staking pools",
                                iconKind = Mintlayer3dIconKind.ADDRESS_BOOK,
                                accentColor = WhaleGold,
                                trailing = {
                                    Text(
                                        text = "+ Save",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MintlayerGreen,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        modifier = Modifier
                                            .clickable { showAddDialog = true }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                            .testTag("address_book_inline_add_btn")
                                    )
                                }
                            )

                            if ((poolCount > 0 && walletCount > 0) || pinnedCount > 0) {
                                Recessed3dWell(
                                    containerColor = SurfaceRecessed,
                                    accentColor = NeonCyan,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val filterOptions = buildList {
                                            add(Triple(AddressBookTypeFilter.ALL, "All (${trackedWallets.size})", NeonCyan to OnAccentPrimary))
                                            if (pinnedCount > 0) {
                                                add(Triple(AddressBookTypeFilter.PINNED, "Pinned ($pinnedCount)", WhaleGold to OnAccentWarning))
                                            }
                                            if (poolCount > 0 && walletCount > 0) {
                                                add(Triple(AddressBookTypeFilter.WALLETS, "Wallets ($walletCount)", MintlayerGreen to OnAccentSecondary))
                                                add(Triple(AddressBookTypeFilter.POOLS, "Pools ($poolCount)", WhaleGold to OnAccentWarning))
                                            }
                                        }
                                        filterOptions.forEach { (filterOption, label, colors) ->
                                            val (accent, onAccent) = colors
                                            val isSel = typeFilter == filterOption
                                            Tactile3dPill(
                                                label = label,
                                                selected = isSel,
                                                onClick = { typeFilter = filterOption },
                                                accentColor = accent,
                                                selectedContentColor = onAccent,
                                                unselectedContainerColor = SurfaceDark,
                                                cornerRadius = 8.dp,
                                                minHeight = 38.dp,
                                                fontSize = 12.sp,
                                                modifier = Modifier.testTag("address_book_filter_${filterOption.name}")
                                            )
                                        }
                                    }
                                }
                            }
                        }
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
                            onTogglePin = { pinned ->
                                viewModel.setTrackedWalletPinned(wallet.address, pinned)
                                Toast.makeText(
                                    context,
                                    if (pinned) "Pinned ${wallet.nickname} to top & Search" else "Unpinned ${wallet.nickname}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onToggleAlerts = { enabled ->
                                viewModel.setTrackedWalletAlertsEnabled(wallet.address, enabled)
                                Toast.makeText(
                                    context,
                                    if (enabled) "Alerts ENABLED for ${wallet.nickname}" else "Alerts MUTED for ${wallet.nickname}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onInspect = openInspection,
                            onDelete = { pendingDeleteWallet = wallet },
                            currentChainHeight = market.latestBlockHeight,
                            observedBlockTimeSec = observedBlockTimeSec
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
            },
            onAddWithPin = { address, nickname, category, notes, alertsEnabled, isPinned ->
                viewModel.saveTrackedWallet(
                    address = address,
                    nickname = nickname,
                    category = category,
                    notes = notes,
                    alertsEnabled = alertsEnabled,
                    isPinned = isPinned
                )
                showAddDialog = false
                val pinSuffix = if (isPinned) " • Pinned" else ""
                Toast.makeText(
                    context,
                    "Saved • Alerts ${if (alertsEnabled) "ON" else "OFF"}$pinSuffix",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    pendingDeleteWallet?.let { target ->
        SimpleConfirmDialog(
            title = "REMOVE SAVED ADDRESS?",
            body = "Remove \"${target.nickname.ifBlank { target.address.take(18) }}\" from your Address Book and stop its custom tracking alerts? This does not delete any non-custodial wallet keys.",
            confirmLabel = "Remove",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "confirm_remove_saved_wallet_btn",
            onConfirm = {
                pendingDeleteWallet = null
                viewModel.removeTrackedWallet(target.address)
            },
            onDismiss = { pendingDeleteWallet = null }
        )
    }
}

@Composable
fun SavedWalletCard(
    wallet: TrackedWalletEntity,
    verifiedSummary: WalletSummary? = null,
    isFocused: Boolean = false,
    onFocusFlow: () -> Unit = {},
    onTogglePin: (Boolean) -> Unit = {},
    onToggleAlerts: (Boolean) -> Unit = {},
    onInspect: () -> Unit,
    onDelete: () -> Unit,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0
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
                when {
                    isFocused -> NeonCyan
                    wallet.isPinned -> WhaleGold.copy(alpha = 0.72f)
                    else -> typeBadgeColor.copy(alpha = 0.4f)
                }
            )
        )
    ) {
        @OptIn(ExperimentalLayoutApi::class)
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            // Row 1: Address Type & Pinned Badges on left, Pin + Alert Toggle + Delete on right
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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

                    if (wallet.isPinned) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(WhaleGold.copy(alpha = 0.18f))
                                .border(1.dp, WhaleGold.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("saved_wallet_pinned_badge_${wallet.address}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = null,
                                tint = WhaleGold,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "PINNED",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { onTogglePin(!wallet.isPinned) },
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("toggle_wallet_pin_${wallet.address}")
                    ) {
                        Icon(
                            imageVector = if (wallet.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (wallet.isPinned) "Unpin" else "Pin to top",
                            tint = if (wallet.isPinned) WhaleGold else TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }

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

                val rawSummaryUnbondingLocks = remember(verifiedSummary.unbondingLocks) {
                    verifiedSummary.unbondingLocks.filter {
                        it.lockType != com.example.data.remote.MintlayerLockType.POOL_STAKER_LOCK
                    }
                }
                val summaryUnbondingLocks = remember(rawSummaryUnbondingLocks, currentChainHeight) {
                    if (currentChainHeight > 0L) {
                        rawSummaryUnbondingLocks.map { it.withLiveChainHeight(currentChainHeight) }
                    } else {
                        rawSummaryUnbondingLocks
                    }
                }
                val safeBlockSec = if (observedBlockTimeSec.isFinite() && observedBlockTimeSec in 30.0..600.0) {
                    observedBlockTimeSec
                } else {
                    120.0
                }
                if (summaryUnbondingLocks.isNotEmpty()) {
                    val lockAnchorKey = remember(summaryUnbondingLocks) {
                        summaryUnbondingLocks.joinToString("|") {
                            "${it.sourceTxId}:${it.outputIndex}:${it.lockType.name}:${it.lockValue}:${it.remainingBlocksEstimate}:${it.fundingBlockTimestampSec}:${it.isPendingMempool}"
                        }
                    }
                    var lockTickerEnabled by remember { mutableStateOf(summaryUnbondingLocks.any { !it.isMatured() }) }
                    val lockNowMs = rememberLiveTickerNowMs(intervalMs = 30_000L, enabled = lockTickerEnabled)
                    val hasActiveUnbonding = summaryUnbondingLocks.any { !it.isMatured(lockNowMs) }
                    if (lockTickerEnabled != hasActiveUnbonding) {
                        SideEffect { lockTickerEnabled = hasActiveUnbonding }
                    }
                    val lockAnchorMs = remember(lockAnchorKey) { lockNowMs }
                    val lockElapsedSec = ((lockNowMs - lockAnchorMs) / 1000L).coerceAtLeast(0L)
                    val activeLocks = summaryUnbondingLocks
                        .filter { !it.isMatured(lockNowMs) }
                        .sortedWith(
                            compareBy<com.example.wallet.WalletUnbondingLockPosition> { it.isPendingMempool }
                                .thenBy {
                                    it.remainingSecondsEstimate(
                                        nowMs = lockNowMs,
                                        blockTimeSec = safeBlockSec,
                                        elapsedSinceAnchorSec = lockElapsedSec
                                    ) ?: Long.MAX_VALUE
                                }
                                .thenByDescending { it.amountAtoms }
                        )
                    val nextLock = activeLocks.firstOrNull()
                    val allMatured = activeLocks.isEmpty() && summaryUnbondingLocks.any { it.isMatured(lockNowMs) }
                    if (nextLock != null || allMatured) {
                        val badgeAccent = if (nextLock != null) WhaleGold else MintlayerGreen
                        val badgeLabel = if (nextLock != null) {
                            val remSec = nextLock.remainingSecondsEstimate(
                                nowMs = lockNowMs,
                                blockTimeSec = safeBlockSec,
                                elapsedSinceAnchorSec = lockElapsedSec
                            )
                            val etaText = nextLock.formattedEtaShort(
                                nowMs = lockNowMs,
                                blockTimeSec = safeBlockSec,
                                elapsedSinceAnchorSec = lockElapsedSec
                            )
                            val blocksSuffix = nextLock.remainingBlocksEstimate
                                ?.takeIf { it > 0L }
                                ?.let { blks ->
                                    val unit = if (blks == 1L) "blk" else "blks"
                                    " (${String.format(java.util.Locale.US, "%,d", blks)} $unit)"
                                }
                                .orEmpty()
                            val extraSuffix = if (activeLocks.size > 1) {
                                " • +${activeLocks.size - 1} more"
                            } else {
                                ""
                            }
                            when {
                                nextLock.isPendingMempool -> "Next unlock: Mempool ($etaText)$extraSuffix"
                                remSec != null && remSec > 0L -> "Next unlock: $etaText left$blocksSuffix$extraSuffix"
                                else -> "Next unlock: $etaText$extraSuffix"
                            }
                        } else {
                            "Unbonding matured • Ready to spend"
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(badgeAccent.copy(alpha = 0.14f))
                                .border(1.dp, badgeAccent.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("saved_wallet_unbonding_countdown_${wallet.address}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockClock,
                                contentDescription = null,
                                tint = badgeAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = badgeLabel,
                                color = badgeAccent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                softWrap = true
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddWalletDialog(
    onDismiss: () -> Unit,
    onAdd: (address: String, nickname: String, category: String, notes: String, alertsEnabled: Boolean) -> Unit,
    onAddWithPin: ((address: String, nickname: String, category: String, notes: String, alertsEnabled: Boolean, isPinned: Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    var address by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var alertsEnabled by remember { mutableStateOf(true) }
    var isPinned by remember { mutableStateOf(false) }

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
            bech32mResult.hrp in setOf("mtc", "mpkc", "mshc", "mstc", "mmtc", "mptc", "mpool", "mdelg")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Mintlayer Address or Pool (mtc1 / mpool1 / mdelg1)") },
                    placeholder = { Text("Paste Mainnet address or pool ID") },
                    trailingIcon = {
                        IconButton(onClick = {
                            val clip = com.example.ui.components.safeReadClipboardText(context)
                            if (!clip.isNullOrBlank()) {
                                address = clip
                            } else {
                                android.widget.Toast.makeText(context, "Clipboard is empty", android.widget.Toast.LENGTH_SHORT).show()
                            }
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
                                text = "Mintlayer Testnet addresses (tmt1 / tpool1 / tdelg1) cannot be saved. Enter a Mintlayer Mainnet address (mtc1 / mpool1 / mdelg1).",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                        }
                    }
                } else if (address.isNotBlank() && !isMainnetValid) {
                    val errorLabel = if (bech32mResult.isValidMainnet) {
                        "Only wallet (mtc1 / mptc1 / mmtc1 / mstc1), pool (mpool1), or delegation (mdelg1) addresses can be saved to Watchlist."
                    } else {
                        bech32mResult.diagnosticMessage
                    }
                    Text(
                        text = errorLabel,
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

                // Pin to Top & Search Shortcuts Toggle in Add Dialog
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .border(1.dp, if (isPinned) WhaleGold.copy(alpha = 0.6f) else BorderSubtle, RoundedCornerShape(8.dp))
                        .clickable { isPinned = !isPinned }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("add_dialog_pin_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Pin to Top & Search Shortcuts",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isPinned) WhaleGold else TextSecondary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isPinned) "Pinned at top of Address Book and in Search shortcuts" else "Keep in normal Address Book order",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = isPinned,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccentWarning,
                            checkedTrackColor = WhaleGold,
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
                        val isDelegation = cleanAddr.startsWith("mdelg1", ignoreCase = true)
                        val autoCategory = when {
                            isPool -> "Staking Pool"
                            isDelegation -> "Staking"
                            else -> "Personal"
                        }
                        val defaultName = when {
                            isPool -> "Pool ${cleanAddr.take(10)}"
                            isDelegation -> "Delegation ${cleanAddr.take(12)}"
                            else -> "Wallet ${cleanAddr.take(10)}"
                        }
                        val resolvedName = nickname.trim().ifBlank { defaultName }
                        val resolvedNotes = notes.trim()
                        if (onAddWithPin != null) {
                            onAddWithPin(
                                cleanAddr,
                                resolvedName,
                                autoCategory,
                                resolvedNotes,
                                alertsEnabled,
                                isPinned
                            )
                        } else {
                            onAdd(
                                cleanAddr,
                                resolvedName,
                                autoCategory,
                                resolvedNotes,
                                alertsEnabled
                            )
                        }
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
