package com.example.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.dialogs.ActiveTradeSheetRequest
import com.example.ui.dialogs.BitcoinHtlcBottomSheet
import com.example.ui.dialogs.TradeActionBottomSheet
import com.example.ui.dialogs.TransactionDetailBottomSheet
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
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
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.BridgeAssetFeeSchedule
import com.example.wallet.BridgeDirection
import com.example.wallet.BridgeSettlementStage
import com.example.wallet.HtlcSwapChainLeg
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.TrackedBridgeTransfer
import com.example.wallet.WalletAssetHolding
import com.example.wallet.WalletDexLockedOrder
import com.example.wallet.WalletHtlcPosition
import java.util.Locale

/**
 * Phase 4 Trade Execution Desk mounted inside the Trade / Chart Hub:
 *  - Tab 0: Native `mordr1` DEX (Create Limit Order, Manage & Conclude Own Open Orders)
 *  - Tab 1: Native BTC-ML HTLC Atomic Swaps (Initiate, Claim via Secret, Refund after Timelock)
 *  - Tab 2: Permanent EVM Bridge (`docs.mintlayer.org/docs/build/bridge/` ML ↔ EVM + Live Settlement Tracker)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TradeDexHtlcBridgeCard(
    profile: NonCustodialVaultProfile?,
    snapshot: NonCustodialWalletSnapshot?,
    bridgeFees: List<BridgeAssetFeeSchedule>,
    trackedBridgeTransfers: List<TrackedBridgeTransfer>,
    isSyncingBridgeFees: Boolean,
    onCreateDexOrder: () -> Unit,
    onConcludeDexOrder: (WalletDexLockedOrder) -> Unit,
    onInitiateHtlc: () -> Unit,
    onClaimHtlc: (WalletHtlcPosition) -> Unit,
    onRefundHtlc: (WalletHtlcPosition) -> Unit,
    onStartBridge: (BridgeDirection) -> Unit,
    onRefreshBridgeFees: () -> Unit,
    onRefreshBridgeTransfer: (String) -> Unit,
    onOpenBtcHtlcLeg: (() -> Unit)? = null,
    hideBalances: Boolean = false,
    modifier: Modifier = Modifier,
    persistedHtlcSwaps: List<PersistedHtlcSwapRecord> = emptyList(),
    onRecoverBtcHtlcSwap: ((PersistedHtlcSwapRecord, Int) -> Unit)? = null,
    onRemoveConfirmedHtlcSwap: ((String) -> Unit)? = null,
    onActivateBitcoinWallet: (() -> Unit)? = null,
    isActivatingBitcoinWallet: Boolean = false,
    externalSelectedTab: Int? = null,
    onExternalSelectTab: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val spacing = currentCardSpacing()
    val bech32mMode = LocalBech32mDisplayMode.current
    var localSelectedTab by rememberSaveable { mutableIntStateOf(externalSelectedTab ?: 0) }
    val selectedTab = externalSelectedTab ?: localSelectedTab
    fun selectTab(idx: Int) {
        val clean = idx.coerceIn(0, 2)
        localSelectedTab = clean
        onExternalSelectTab?.invoke(clean)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var revealedSecretIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isAuthenticatingSecret by remember { mutableStateOf(false) }
    var screenOffDuringAuth by remember { mutableStateOf(false) }
    var pendingCopySecretSwap by remember { mutableStateOf<PersistedHtlcSwapRecord?>(null) }
    var pendingDismissSwap by remember { mutableStateOf<PersistedHtlcSwapRecord?>(null) }
    SecretScreenLifecycleEffect(
        onPause = {
            revealedSecretIds = emptySet()
            pendingCopySecretSwap = null
        },
        onStop = {
            revealedSecretIds = emptySet()
            pendingCopySecretSwap = null
        },
        onScreenOff = {
            revealedSecretIds = emptySet()
            pendingCopySecretSwap = null
            if (isAuthenticatingSecret || InAppAuthPromptGuard.isPromptActive()) {
                screenOffDuringAuth = true
            }
        }
    )

    val ownOrders = snapshot?.dexLockedOrders.orEmpty()
    val htlcs = snapshot?.htlcPositions.orEmpty()

    Surface(
        color = SurfaceDark,
        shape = AppThemeCardShape,
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.48f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = NeonCyan)
            .testTag("trade_dex_htlc_bridge_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            Tactile3dSectionHeader(
                title = "TRADE, SWAP & BRIDGE",
                subtitle = "Native DEX mordr1 • BTC ↔ ML HTLC • EVM Bridge",
                iconKind = Mintlayer3dIconKind.DEX_SWAP_BRIDGE,
                accentColor = MintlayerGreen
            )

            // Recessed 3D Mode Selector Dock
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .appTheme3dSunkenWell(
                        containerColor = SurfaceRecessed,
                        accentColor = NeonCyan,
                        cornerRadius = 12.dp
                    )
                    .padding(6.dp)
            ) {
                val tabs = listOf(
                    Triple(0, "ORDERS", Triple(MintlayerGreen, OnAccentSecondary, Mintlayer3dIconKind.DEX_NATIVE_ORDERBOOK)),
                    Triple(1, "BTC ↔ ML", Triple(WhaleGold, OnAccentWarning, Mintlayer3dIconKind.BTC_HTLC_SWAP)),
                    Triple(2, "BRIDGE", Triple(NeonCyan, OnAccentPrimary, Mintlayer3dIconKind.CROSS_CHAIN_BRIDGE))
                )
                tabs.forEach { (idx, label, styleTriple) ->
                    val (accent, onAccent, iconKind) = styleTriple
                    val active = selectedTab == idx
                    Tactile3dPill(
                        label = label,
                        selected = active,
                        onClick = { selectTab(idx) },
                        accentColor = accent,
                        selectedContentColor = onAccent,
                        unselectedContainerColor = SurfaceDark,
                        cornerRadius = 9.dp,
                        minHeight = 44.dp,
                        fontSize = 12.sp,
                        leadingIcon = iconKind,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("trade_desk_tab_$idx")
                    )
                }
            }

            when (selectedTab) {
                // =========================================================================
                // TAB 0: NATIVE MORDR1 DEX (CREATE + MANAGE / CONCLUDE OWN ORDERS)
                // =========================================================================
                0 -> {
                    if (snapshot != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("trade_dex_balance_partition_row")
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                                    .appTheme3dSunkenWell(
                                        containerColor = SurfaceRecessed,
                                        accentColor = MintlayerGreen,
                                        cornerRadius = AppThemeSubCardCornerRadius
                                    )
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("SPENDABLE ML", color = TextMuted, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, softWrap = true)
                                TabularKpiText(
                                    text = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.4f", snapshot.spendableMl)} ML",
                                    color = MintlayerGreen,
                                    fontSize = 13.5.sp,
                                    modifier = Modifier.testTag("trade_dex_spendable_ml")
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                                    .appTheme3dSunkenWell(
                                        containerColor = SurfaceRecessed,
                                        accentColor = WhaleGold,
                                        cornerRadius = AppThemeSubCardCornerRadius
                                    )
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text("LOCKED IN ORDERS", color = TextMuted, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, softWrap = true)
                                TabularKpiText(
                                    text = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.4f", snapshot.dexLockedMl)} ML",
                                    color = WhaleGold,
                                    fontSize = 13.5.sp,
                                    modifier = Modifier.testTag("trade_dex_locked_ml")
                                )
                            }
                        }
                    }

                    Tactile3dButton(
                        onClick = onCreateDexOrder,
                        containerColor = MintlayerGreen,
                        contentColor = OnAccentSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dex_create_order_btn")
                    ) {
                        Mintlayer3dIcon(kind = Mintlayer3dIconKind.DEX_NATIVE_ORDERBOOK, size = 18.dp, accentColor = OnAccentSecondary)
                        Text("CREATE LIMIT ORDER", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    }

                    Text(
                        text = "Tip: Tap Fill on any open order below to swap immediately.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )

                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                    Text(
                        text = "MY OPEN ORDERS (${ownOrders.size})",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )

                    if (profile == null) {
                        Text(
                            text = "Create or import a wallet in the Wallet tab to place, fill, or cancel limit orders.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    } else if (ownOrders.isEmpty()) {
                        Text(
                            text = "No open orders yet.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ownOrders.forEach { own ->
                                val isFilledReadyToConclude = !own.isFrozen && (
                                    (own.initiallyAskedAtoms > java.math.BigInteger.ZERO &&
                                        own.remainingAskAtoms <= java.math.BigInteger.ZERO) ||
                                    (own.initiallyGivenAtoms > java.math.BigInteger.ZERO &&
                                        own.remainingGiveAtoms <= java.math.BigInteger.ZERO)
                                )
                                Surface(
                                    color = ObsidianBackground,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (own.isFrozen) FieryRed.copy(alpha = 0.7f) else MintlayerGreen.copy(alpha = 0.5f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                                ProtocolStatusPill(kind = ProtocolStatusPillKind.ON_CHAIN_DEX)
                                                Text(
                                                    text = formatBech32mIdentifier(own.orderId, bech32mMode),
                                                    color = NeonCyan,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp
                                                )
                                            }
                                            Text(
                                                text = when {
                                                    own.isFrozen -> "FROZEN"
                                                    isFilledReadyToConclude -> "100% FILLED"
                                                    else -> "${String.format(Locale.US, "%.1f%%", own.fillPercent)} FILLED"
                                                },
                                                color = when {
                                                    own.isFrozen -> FieryRed
                                                    isFilledReadyToConclude -> MintlayerGreen
                                                    else -> WhaleGold
                                                },
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp
                                            )
                                        }
                                        if (own.isFrozen) {
                                            Text(
                                                text = "Order is frozen on-chain (cannot be filled). Conclude to reclaim locked balances.",
                                                color = FieryRed,
                                                fontSize = 11.sp
                                            )
                                        } else if (isFilledReadyToConclude) {
                                            Text(
                                                text = "Order is fully filled and awaiting conclusion. Tap Conclude to claim proceeds.",
                                                color = MintlayerGreen,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Text(
                                            text = if (hideBalances) {
                                                "Unfilled Locked: •••• ${own.giveSymbol} → Asking ${own.askSymbol}"
                                            } else {
                                                "Unfilled Locked: ${WalletAssetHolding.formatAtomsWithDecimals(own.remainingGiveAtoms, own.giveDecimals)} ${own.giveSymbol} → Asking ${own.askSymbol}"
                                            },
                                            color = TextPrimary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 12.sp
                                        )
                                        OutlinedButton(
                                            onClick = { onConcludeDexOrder(own) },
                                            border = BorderStroke(1.dp, FieryRed),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 44.dp)
                                                .testTag("dex_conclude_order_btn_${own.orderId}")
                                        ) {
                                            Icon(Icons.Default.Cancel, contentDescription = null, tint = FieryRed, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("CONCLUDE / CANCEL & RECLAIM", color = FieryRed, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // TAB 1: NATIVE BTC-ML HTLC ATOMIC SWAPS
                // =========================================================================
                1 -> {
                    Button(
                        onClick = onInitiateHtlc,
                        colors = ButtonDefaults.buttonColors(containerColor = WhaleGold, contentColor = OnAccentWarning),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("htlc_initiate_btn")
                    ) {
                        Icon(Icons.Default.LockClock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("START ML SWAP LEG", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    }

                    val needsBtcActivation = profile != null &&
                        (profile.btcSegwitZpub.isBlank() || profile.btcNestedSegwitYpub.isBlank())
                    if (needsBtcActivation && onActivateBitcoinWallet != null) {
                        Button(
                            enabled = !isActivatingBitcoinWallet,
                            onClick = onActivateBitcoinWallet,
                            colors = ButtonDefaults.buttonColors(containerColor = WhaleGold, contentColor = OnAccentWarning),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp)
                                .testTag("trade_btc_activate_wallet_btn")
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isActivatingBitcoinWallet) "ACTIVATING BITCOIN WALLET…" else "ACTIVATE BITCOIN (BTC) WALLET",
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                        }
                    }
                    onOpenBtcHtlcLeg?.let { openBtcHtlc ->
                        OutlinedButton(
                            onClick = openBtcHtlc,
                            border = BorderStroke(1.dp, WhaleGold),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp)
                                .testTag("htlc_btc_leg_btn")
                        ) {
                            Icon(Icons.Default.CurrencyBitcoin, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (needsBtcActivation) "ACTIVATE BTC FOR SWAP LEG" else "BITCOIN SWAP LEG (FUND / CLAIM / REFUND)",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Text(
                        text = "Direct cross-chain BTC ↔ ML swaps secured by time-locked contracts. Lock funds, claim with your swap secret, or refund automatically after the lock period expires.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )

                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                    Text(
                        text = "ACTIVE SWAPS (${htlcs.size})",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )

                    if (htlcs.isEmpty()) {
                        Text(
                            text = "No active swaps yet.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            htlcs.forEach { htlc ->
                                Surface(
                                    color = ObsidianBackground,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.55f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            ProtocolStatusPill(kind = ProtocolStatusPillKind.ATOMIC_SWAP)
                                            val htlcLockLabel = com.example.wallet.MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(
                                                lockKind = htlc.refundLockKind,
                                                lockValue = htlc.refundTimelockBlocks
                                            )
                                            Text(
                                                text = if (hideBalances) {
                                                    "•••• ${htlc.assetSymbol} • $htlcLockLabel"
                                                } else {
                                                    "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(htlc.amountAtoms, htlc.decimals)} ${htlc.assetSymbol} • $htlcLockLabel"
                                                },
                                                color = WhaleGold,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            )
                                        }
                                        Text(
                                            text = "Outpoint: ${htlc.sourceTxId.take(14)}…:${htlc.outputIndex}",
                                            color = TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = { onClaimHtlc(htlc) },
                                                colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 44.dp)
                                                    .testTag("htlc_claim_btn_${htlc.sourceTxId}_${htlc.outputIndex}")
                                            ) {
                                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("CLAIM", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                                            }
                                            OutlinedButton(
                                                onClick = { onRefundHtlc(htlc) },
                                                border = BorderStroke(1.dp, WhaleGold),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .defaultMinSize(minHeight = 44.dp)
                                                    .testTag("htlc_refund_btn_${htlc.sourceTxId}_${htlc.outputIndex}")
                                            ) {
                                                Text("REFUND", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // P0-2: Durable Encrypted Swap Recovery Vault (survives backgrounding, dismissal & restarts)
                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                    Text(
                        text = "SAVED SWAP RECOVERY VAULT (${persistedHtlcSwaps.size})",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("htlc_recovery_vault_section")
                    )
                    if (persistedHtlcSwaps.isEmpty()) {
                        Text(
                            text = "Swap secrets and Bitcoin P2WSH witness scripts are encrypted and saved here BEFORE broadcast, and retained until confirmed claim or refund.",
                            color = TextSecondary,
                            fontSize = 11.5.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            persistedHtlcSwaps.forEach { rec ->
                                val isSecretRevealed = rec.swapId in revealedSecretIds
                                val statusAccent = when {
                                    rec.status == com.example.wallet.HtlcSwapLifecycleStatus.CLAIMED_CONFIRMED ||
                                        rec.status == com.example.wallet.HtlcSwapLifecycleStatus.REFUNDED_CONFIRMED -> MintlayerGreen
                                    rec.status == com.example.wallet.HtlcSwapLifecycleStatus.BROADCAST_FAILED -> FieryRed
                                    else -> WhaleGold
                                }
                                Surface(
                                    color = ObsidianBackground,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("htlc_recovery_item_${rec.swapId}")
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${if (rec.chainLeg == HtlcSwapChainLeg.BITCOIN) "BTC P2WSH" else "ML HTLC"} • ${rec.role.name} • ${if (hideBalances) "••••" else rec.amountDisplay.ifBlank { rec.assetSymbol }}",
                                                color = TextPrimary,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.5.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = rec.status.label,
                                                color = statusAccent,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        Text(
                                            text = "Hash: ${rec.secretHashHex.take(20)}…",
                                            color = NeonCyan,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp
                                        )
                                        if (rec.fundingOutpoint.isNotBlank()) {
                                            Text(
                                                text = "Outpoint: ${rec.fundingTxId.take(14)}…:${rec.fundingVout}",
                                                color = TextSecondary,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontSize = 11.sp
                                            )
                                        }
                                        if (rec.p2wshAddress.isNotBlank()) {
                                            Text(
                                                text = "P2WSH: ${rec.p2wshAddress}",
                                                color = WhaleGold,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        if (rec.secretPreimageHex.isNotBlank()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (isSecretRevealed) "Secret: ${rec.secretPreimageHex}" else "Secret: ••••••••••••••••••••••••••••••••",
                                                    color = if (isSecretRevealed) FieryRed else TextMuted,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontSize = 10.5.sp,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .then(if (isSecretRevealed) Modifier.semantics { password() } else Modifier)
                                                )
                                                IconButton(
                                                    enabled = !isAuthenticatingSecret,
                                                    onClick = {
                                                        if (isSecretRevealed) {
                                                            revealedSecretIds = revealedSecretIds - rec.swapId
                                                        } else {
                                                            if (isAuthenticatingSecret) return@IconButton
                                                            isAuthenticatingSecret = true
                                                            screenOffDuringAuth = false
                                                            InAppAuthPromptGuard.authenticateGuarded(
                                                                context = context,
                                                                title = "Reveal HTLC Secret Preimage",
                                                                subtitle = "Authenticate to view your 32-byte atomic swap secret",
                                                                onSuccess = {
                                                                    isAuthenticatingSecret = false
                                                                    val cancelledByScreenOff = screenOffDuringAuth
                                                                    screenOffDuringAuth = false
                                                                    if (!cancelledByScreenOff &&
                                                                        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                                                    ) {
                                                                        revealedSecretIds = revealedSecretIds + rec.swapId
                                                                    }
                                                                },
                                                                onError = { err ->
                                                                    isAuthenticatingSecret = false
                                                                    screenOffDuringAuth = false
                                                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                                                }
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .testTag("htlc_recovery_reveal_secret_${rec.swapId}")
                                                ) {
                                                    Icon(
                                                        imageVector = if (isSecretRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                        contentDescription = if (isSecretRevealed) "Hide Secret" else "Reveal Secret",
                                                        tint = WhaleGold,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (rec.secretPreimageHex.isNotBlank()) {
                                                OutlinedButton(
                                                    enabled = !isAuthenticatingSecret,
                                                    onClick = { pendingCopySecretSwap = rec },
                                                    border = BorderStroke(1.dp, FieryRed),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 36.dp)
                                                        .testTag("htlc_recovery_copy_secret_${rec.swapId}")
                                                ) {
                                                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = FieryRed, modifier = Modifier.size(13.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("COPY SECRET", color = FieryRed, fontFamily = RobotoMonoFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (rec.witnessScriptHex.isNotBlank()) {
                                                OutlinedButton(
                                                    onClick = {
                                                        copySensitiveToClipboard(
                                                            context = context,
                                                            label = "BTC HTLC Witness Script",
                                                            secret = rec.witnessScriptHex
                                                        )
                                                        Toast.makeText(context, "Copied witness script hex (auto-clears in 45s)", Toast.LENGTH_SHORT).show()
                                                    },
                                                    border = BorderStroke(1.dp, NeonCyan),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 36.dp)
                                                        .testTag("htlc_recovery_copy_script_${rec.swapId}")
                                                ) {
                                                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(13.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("COPY SCRIPT", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (rec.fundingOutpoint.isNotBlank()) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val copied = copyPlainTextToClipboardSafe(context, "HTLC Outpoint", rec.fundingOutpoint)
                                                        Toast.makeText(
                                                            context,
                                                            if (copied) "Copied funding outpoint" else "Unable to copy funding outpoint",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    },
                                                    border = BorderStroke(1.dp, BorderSubtle),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 36.dp)
                                                        .testTag("htlc_recovery_copy_outpoint_${rec.swapId}")
                                                ) {
                                                    Text("COPY OUTPOINT", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (rec.chainLeg == HtlcSwapChainLeg.BITCOIN && !rec.status.isTerminal && onRecoverBtcHtlcSwap != null) {
                                                OutlinedButton(
                                                    onClick = { onRecoverBtcHtlcSwap(rec, 1) },
                                                    border = BorderStroke(1.dp, MintlayerGreen),
                                                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                                ) {
                                                    Text("BTC CLAIM", color = MintlayerGreen, fontFamily = RobotoMonoFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                                OutlinedButton(
                                                    onClick = { onRecoverBtcHtlcSwap(rec, 2) },
                                                    border = BorderStroke(1.dp, WhaleGold),
                                                    modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                                ) {
                                                    Text("BTC REFUND", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            if (rec.status.isTerminal && onRemoveConfirmedHtlcSwap != null) {
                                                OutlinedButton(
                                                    onClick = { pendingDismissSwap = rec },
                                                    border = BorderStroke(1.dp, BorderSubtle),
                                                    modifier = Modifier
                                                        .defaultMinSize(minHeight = 36.dp)
                                                        .testTag("htlc_recovery_dismiss_${rec.swapId}")
                                                ) {
                                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(13.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("DISMISS", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontSize = 10.5.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // TAB 2: PERMANENT EVM BRIDGE (ML <-> ETHEREUM / EVM)
                // =========================================================================
                2 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { onStartBridge(BridgeDirection.MINTLAYER_TO_EVM) },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("evm_bridge_ml_to_evm_btn")
                        ) {
                            Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("ML → EVM", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { onStartBridge(BridgeDirection.EVM_TO_MINTLAYER) },
                            border = BorderStroke(1.dp, NeonCyan),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("evm_bridge_evm_to_ml_btn")
                        ) {
                            Text("EVM → ML", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "BRIDGE FEES & MINIMUMS",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        IconButton(onClick = onRefreshBridgeFees, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Bridge Fees", tint = if (isSyncingBridgeFees) WhaleGold else NeonCyan, modifier = Modifier.size(18.dp))
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        bridgeFees.forEach { f ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ObsidianBackground)
                                    .border(1.dp, if (f.isLiveFromBridgeApi) MintlayerGreen.copy(alpha = 0.45f) else BorderSubtle, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                val srcBadge = if (f.isLiveFromBridgeApi) "LIVE" else "EST"
                                Text(
                                    text = "${f.assetSymbol} [$srcBadge]: ${f.toEthFixedFeeDecimal.stripTrailingZeros().toPlainString()}+${f.toEthPercentFeeDecimal.stripTrailingZeros().toPlainString()}% →ETH | Min ${f.minBridgeAmountDecimal.stripTrailingZeros().toPlainString()}",
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                    Text(
                        text = "CROSS-CHAIN SETTLEMENT TRACKER (${trackedBridgeTransfers.size})",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )

                    if (trackedBridgeTransfers.isEmpty()) {
                        Text(
                            text = "No active bridge requests. Submit a Mintlayer ↔ Ethereum transfer above to track live Pending Deposit → Confirming → Completed settlement.",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            trackedBridgeTransfers.forEach { tr ->
                                Surface(
                                    color = ObsidianBackground,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        when (tr.stage) {
                                            BridgeSettlementStage.COMPLETED -> MintlayerGreen
                                            BridgeSettlementStage.FAILED -> FieryRed
                                            else -> NeonCyan.copy(alpha = 0.65f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("bridge_tracker_item_${tr.requestUuid}")
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                                ProtocolStatusPill(kind = ProtocolStatusPillKind.BRIDGE)
                                                Text(
                                                    text = if (hideBalances) {
                                                        "${tr.direction.shortBadge} • •••• ${tr.assetSymbol}"
                                                    } else {
                                                        "${tr.direction.shortBadge} • ${tr.amountBigDecimal.stripTrailingZeros().toPlainString()} ${tr.assetSymbol}"
                                                    },
                                                    color = TextPrimary,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp
                                                )
                                            }
                                            IconButton(onClick = { onRefreshBridgeTransfer(tr.requestUuid) }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Default.Refresh, contentDescription = "Refresh Bridge Status", tint = NeonCyan, modifier = Modifier.size(16.dp))
                                            }
                                        }

                                        // 3-Stage Settlement Progress Pills: Pending Deposit -> Confirming -> Completed
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                                            listOf(
                                                BridgeSettlementStage.PENDING_DEPOSIT,
                                                BridgeSettlementStage.CONFIRMING,
                                                BridgeSettlementStage.COMPLETED
                                            ).forEach { stage ->
                                                val reached = tr.stage.stepIndex >= stage.stepIndex && tr.stage != BridgeSettlementStage.FAILED
                                                val color = when {
                                                    tr.stage == BridgeSettlementStage.FAILED -> FieryRed
                                                    stage == BridgeSettlementStage.COMPLETED && reached -> MintlayerGreen
                                                    reached -> NeonCyan
                                                    else -> TextMuted
                                                }
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(color.copy(alpha = if (reached) 0.18f else 0.06f))
                                                        .border(1.dp, color.copy(alpha = if (reached) 0.8f else 0.3f), RoundedCornerShape(6.dp))
                                                        .padding(vertical = 4.dp, horizontal = 3.dp)
                                                ) {
                                                    Text(
                                                        text = stage.label,
                                                        color = color,
                                                        fontFamily = RobotoMonoFontFamily,
                                                        fontWeight = if (reached) FontWeight.Bold else FontWeight.Normal,
                                                        fontSize = 11.sp,
                                                        lineHeight = 14.sp,
                                                        softWrap = true,
                                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                                    )
                                                }
                                            }
                                        }

                                        if (tr.stage == BridgeSettlementStage.FAILED) {
                                            Text(
                                                text = "Attention Required (${tr.rawApiState}) — check Bridge status or contact support with UUID.",
                                                color = FieryRed,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Text(
                                            text = "To: ${tr.receiverAddress.take(24)}… • UUID: ${tr.requestUuid.take(12)}…",
                                            color = TextMuted,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingCopySecretSwap?.let { target ->
        SimpleConfirmDialog(
            title = "COPY HTLC SECRET TO CLIPBOARD?",
            body = "Copying your 32-byte atomic swap secret places it in the Android clipboard (auto-cleared after 45 seconds). Anyone with this secret can claim the counterparty leg. Only copy if you need to paste it into a recovery form right now.",
            confirmLabel = "Authenticate & Copy",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "htlc_recovery_confirm_copy_secret_btn",
            onConfirm = {
                pendingCopySecretSwap = null
                if (isAuthenticatingSecret) return@SimpleConfirmDialog
                isAuthenticatingSecret = true
                screenOffDuringAuth = false
                InAppAuthPromptGuard.authenticateGuarded(
                    context = context,
                    title = "Copy HTLC Secret Preimage",
                    subtitle = "Authenticate to copy your 32-byte atomic swap secret",
                    onSuccess = {
                        isAuthenticatingSecret = false
                        val cancelledByScreenOff = screenOffDuringAuth
                        screenOffDuringAuth = false
                        if (!cancelledByScreenOff &&
                            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        ) {
                            copySensitiveToClipboard(
                                context = context,
                                label = "HTLC Secret Preimage",
                                secret = target.secretPreimageHex
                            )
                            Toast.makeText(
                                context,
                                "Copied HTLC secret preimage (auto-clears in 45s)",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onError = { err ->
                        isAuthenticatingSecret = false
                        screenOffDuringAuth = false
                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                    }
                )
            },
            onDismiss = { pendingCopySecretSwap = null }
        )
    }

    pendingDismissSwap?.let { target ->
        SimpleConfirmDialog(
            title = "REMOVE HTLC RECOVERY RECORD?",
            body = "Permanently remove this settled HTLC recovery entry (${target.secretHashHex.take(16)}…) from local swap history? Confirm both sides of the swap have fully finalized before dismissing.",
            confirmLabel = "Remove Record",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "htlc_recovery_confirm_dismiss_btn",
            onConfirm = {
                pendingDismissSwap = null
                onRemoveConfirmedHtlcSwap?.invoke(target.swapId)
            },
            onDismiss = { pendingDismissSwap = null }
        )
    }
}

/**
 * Stateful host connecting [TradeDexHtlcBridgeCard], [TradeActionBottomSheet], and
 * [TransactionDetailBottomSheet] directly inside the Trade / Chart Hub.
 */
@Composable
fun TradeExecutionDeskHost(
    viewModel: MintlayerSurveillanceViewModel,
    spotPriceUsd: Double,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val profile by viewModel.nonCustodialVaultProfile.collectAsState()
    val snapshot by viewModel.nonCustodialSnapshot.collectAsState()
    val btcSnapshot by viewModel.bitcoinSnapshot.collectAsState()
    val bridgeFees by viewModel.bridgeFeeSchedules.collectAsState()
    val trackedBridgeTransfers by viewModel.trackedBridgeTransfers.collectAsState()
    val persistedHtlcSwaps by viewModel.persistedHtlcSwaps.collectAsState()
    val isSyncingBridgeFees by viewModel.isSyncingBridgeFees.collectAsState()
    val tradeHubSubTab by viewModel.tradeHubSubTab.collectAsState()
    val activeSheetRequest by viewModel.activeTradeSheetRequest.collectAsState()
    val inspectedTx by viewModel.inspectedTxDetail.collectAsState()
    val hideBalances by viewModel.hideBalances.collectAsState()
    var showBtcHtlcSheet by remember { mutableStateOf(false) }
    var btcHtlcRecoveryTarget by remember { mutableStateOf<Pair<PersistedHtlcSwapRecord, Int>?>(null) }
    var isActivatingBitcoinWallet by remember { mutableStateOf(false) }

    val needsBtcActivation = profile != null &&
        (profile!!.btcSegwitZpub.isBlank() || profile!!.btcNestedSegwitYpub.isBlank())

    fun activateBitcoinWalletWithAuth() {
        val activeProf = profile ?: return
        if (isActivatingBitcoinWallet) return
        isActivatingBitcoinWallet = true
        InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
            context = context,
            title = "Activate Bitcoin (BTC) Wallet",
            subtitle = "Authorize to derive BIP-84 (bc1q) & BIP-49 (3...) Bitcoin accounts",
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(activeProf.accountId),
            prepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(activeProf.accountId) },
            onSuccess = { unlockedCipher ->
                viewModel.deriveBitcoinAccountsWithAuthorization(
                    targetAccountId = activeProf.accountId,
                    unlockedCipher = unlockedCipher
                ) { res ->
                    isActivatingBitcoinWallet = false
                    res.onSuccess {
                        Toast.makeText(context, "Bitcoin (BTC) wallet activated — syncing UTXOs…", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Bitcoin activation failed.", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onError = { err ->
                isActivatingBitcoinWallet = false
                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
            }
        )
    }

    val localRbfDetailOpen = !LocalGlobalModalsMounted.current &&
        inspectedTx?.let { it.isBitcoinTx && it.isPendingMempool && it.btcRbfMeta?.canRbfBump == true } == true
    val guardActive = showBtcHtlcSheet || localRbfDetailOpen
    androidx.compose.runtime.DisposableEffect(guardActive) {
        if (guardActive) viewModel.beginLocalSendSheet()
        onDispose {
            if (guardActive) viewModel.endLocalSendSheet()
        }
    }

    fun requireSyncedWallet(onReady: () -> Unit) {
        if (profile == null) {
            Toast.makeText(context, "Create or import a non-custodial wallet in the Wallet tab first.", Toast.LENGTH_LONG).show()
            return
        }
        if (snapshot == null) {
            viewModel.syncNonCustodialWalletNow()
            Toast.makeText(context, "Syncing HD wallet UTXOs… tap again in a moment.", Toast.LENGTH_SHORT).show()
            return
        }
        onReady()
    }

    TradeDexHtlcBridgeCard(
        profile = profile,
        snapshot = snapshot,
        bridgeFees = bridgeFees,
        trackedBridgeTransfers = trackedBridgeTransfers,
        isSyncingBridgeFees = isSyncingBridgeFees,
        externalSelectedTab = tradeHubSubTab,
        onExternalSelectTab = { viewModel.setTradeHubSubTab(it) },
        onCreateDexOrder = { requireSyncedWallet { viewModel.openTradeSheet(ActiveTradeSheetRequest.CreateDexOrder) } },
        onConcludeDexOrder = { own -> requireSyncedWallet { viewModel.openTradeSheet(ActiveTradeSheetRequest.ConcludeDexOrder(own)) } },
        onInitiateHtlc = { requireSyncedWallet { viewModel.openTradeSheet(ActiveTradeSheetRequest.InitiateHtlcSwap) } },
        onClaimHtlc = { htlc -> requireSyncedWallet { viewModel.openTradeSheet(ActiveTradeSheetRequest.ClaimHtlcSwap(htlc)) } },
        onRefundHtlc = { htlc -> requireSyncedWallet { viewModel.openTradeSheet(ActiveTradeSheetRequest.RefundHtlcSwap(htlc)) } },
        onStartBridge = { dir ->
            if (dir == BridgeDirection.MINTLAYER_TO_EVM) {
                requireSyncedWallet { viewModel.openTradeSheet(ActiveTradeSheetRequest.BridgeTransfer(dir)) }
            } else {
                viewModel.openTradeSheet(ActiveTradeSheetRequest.BridgeTransfer(dir))
            }
        },
        onRefreshBridgeFees = { viewModel.refreshBridgeFeeSchedules() },
        onRefreshBridgeTransfer = { uuid -> viewModel.refreshBridgeTransferStatus(uuid) },
        onOpenBtcHtlcLeg = {
            if (profile == null) {
                Toast.makeText(context, "Create or import a non-custodial wallet in the Wallet tab first.", Toast.LENGTH_LONG).show()
            } else if (needsBtcActivation) {
                activateBitcoinWalletWithAuth()
            } else if (btcSnapshot == null) {
                viewModel.syncNonCustodialWalletNow()
                Toast.makeText(context, "Syncing Bitcoin HD UTXOs… tap again in a moment.", Toast.LENGTH_SHORT).show()
            } else {
                btcHtlcRecoveryTarget = null
                showBtcHtlcSheet = true
            }
        },
        hideBalances = hideBalances,
        modifier = modifier,
        persistedHtlcSwaps = persistedHtlcSwaps,
        onRecoverBtcHtlcSwap = { rec, targetMode ->
            if (profile == null) {
                Toast.makeText(context, "Create or import a non-custodial wallet in the Wallet tab first.", Toast.LENGTH_LONG).show()
            } else if (needsBtcActivation) {
                activateBitcoinWalletWithAuth()
            } else if (btcSnapshot == null) {
                viewModel.syncNonCustodialWalletNow()
                Toast.makeText(context, "Syncing Bitcoin HD UTXOs… tap again in a moment.", Toast.LENGTH_SHORT).show()
            } else {
                btcHtlcRecoveryTarget = rec to targetMode
                showBtcHtlcSheet = true
            }
        },
        onRemoveConfirmedHtlcSwap = { swapId -> viewModel.removeConfirmedHtlcSwap(swapId) },
        onActivateBitcoinWallet = { activateBitcoinWalletWithAuth() },
        isActivatingBitcoinWallet = isActivatingBitcoinWallet
    )

    if (showBtcHtlcSheet && btcSnapshot != null) {
        BitcoinHtlcBottomSheet(
            snapshot = btcSnapshot!!,
            hideBalances = hideBalances,
            onDismiss = {
                showBtcHtlcSheet = false
                btcHtlcRecoveryTarget = null
            },
            onPrepareFundBtcHtlc = { hash, pubKey, sats, csv, rate, cb ->
                viewModel.prepareBitcoinHtlcFunding(
                    secretHashHex = hash,
                    counterpartyPubKeyHex = pubKey,
                    amountSats = sats,
                    refundCsvBlocks = csv,
                    feeRateSatPerVb = rate,
                    mlCounterpartyTimelockBlocks = com.example.wallet.MintlayerHtlcSwapEngine.DEFAULT_ML_HTLC_TIMELOCK_BLOCKS,
                    htlcSwapRole = com.example.wallet.HtlcSwapRole.RESPONDER,
                    onResult = cb
                )
            },
            onSignAndBroadcastFund = { plan, cb ->
                viewModel.signAndBroadcastBitcoinSend(plan, cb)
            },
            onSignAndBroadcastClaim = { txid, vout, sats, script, preimage, dest, rate, cb ->
                viewModel.signAndBroadcastBitcoinHtlcClaim(
                    htlcTxid = txid,
                    htlcVout = vout,
                    htlcAmountSats = sats,
                    witnessScriptHex = script,
                    secretPreimageHex = preimage,
                    destinationAddress = dest,
                    feeRateSatPerVb = rate,
                    expectedAccountId = profile?.accountId.orEmpty(),
                    onResult = cb
                )
            },
            onSignAndBroadcastRefund = { txid, vout, sats, script, csv, dest, rate, cb ->
                viewModel.signAndBroadcastBitcoinHtlcRefund(
                    htlcTxid = txid,
                    htlcVout = vout,
                    htlcAmountSats = sats,
                    witnessScriptHex = script,
                    refundCsvBlocks = csv,
                    destinationAddress = dest,
                    feeRateSatPerVb = rate,
                    expectedAccountId = profile?.accountId.orEmpty(),
                    onResult = cb
                )
            },
            onInspectBroadcastTx = { tx ->
                showBtcHtlcSheet = false
                btcHtlcRecoveryTarget = null
                viewModel.inspectTransactionDetail(tx)
            },
            onPrepareFundBtcHtlcWithTimelock = { hash, pubKey, sats, csv, rate, mlBlocks, role, cb ->
                viewModel.prepareBitcoinHtlcFunding(
                    secretHashHex = hash,
                    counterpartyPubKeyHex = pubKey,
                    amountSats = sats,
                    refundCsvBlocks = csv,
                    feeRateSatPerVb = rate,
                    mlCounterpartyTimelockBlocks = mlBlocks,
                    htlcSwapRole = role,
                    onResult = cb
                )
            },
            initialRecoveryRecord = btcHtlcRecoveryTarget?.first,
            initialMode = btcHtlcRecoveryTarget?.second ?: 0,
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
            onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
            onSignAndBroadcastFundWithCipher = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastBitcoinSend(
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            },
            onSignAndBroadcastClaimWithCipher = { txid, vout, sats, script, preimage, dest, rate, unlockedCipher, cb ->
                viewModel.signAndBroadcastBitcoinHtlcClaim(
                    htlcTxid = txid,
                    htlcVout = vout,
                    htlcAmountSats = sats,
                    witnessScriptHex = script,
                    secretPreimageHex = preimage,
                    destinationAddress = dest,
                    feeRateSatPerVb = rate,
                    expectedAccountId = profile?.accountId.orEmpty(),
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            },
            onSignAndBroadcastRefundWithCipher = { txid, vout, sats, script, csv, dest, rate, unlockedCipher, cb ->
                viewModel.signAndBroadcastBitcoinHtlcRefund(
                    htlcTxid = txid,
                    htlcVout = vout,
                    htlcAmountSats = sats,
                    witnessScriptHex = script,
                    refundCsvBlocks = csv,
                    destinationAddress = dest,
                    feeRateSatPerVb = rate,
                    expectedAccountId = profile?.accountId.orEmpty(),
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            }
        )
    }

    val currentRequest = activeSheetRequest
    if (currentRequest != null) {
        TradeActionBottomSheet(
            request = currentRequest,
            snapshot = snapshot,
            bridgeFees = bridgeFees,
            spotPriceUsd = spotPriceUsd,
            onDismiss = { viewModel.dismissTradeSheet() },
            onPrepareCreateOrder = { giveA, giveAmt, askA, askAmt, concludeAddr, cb ->
                viewModel.prepareCreateDexOrder(giveA, giveAmt, askA, askAmt, concludeAddr, cb)
            },
            onPrepareFillOrder = { ord, fillAsk, recv, cb ->
                viewModel.prepareFillDexOrder(ord, fillAsk, recv, cb)
            },
            onPrepareConcludeOrder = { own, reclaim, cb ->
                viewModel.prepareConcludeDexOrder(own, reclaim, cb)
            },
            onSignAndBroadcastDex = { plan, cb ->
                viewModel.signAndBroadcastDexPlan(plan, cb)
            },
            onPrepareInitiateHtlc = { amt, hash, spend, refund, lock, sec, cb ->
                viewModel.prepareInitiateHtlcSwap(
                    amountAtoms = amt,
                    secretHashHex = hash,
                    spendAddress = spend,
                    refundAddress = refund,
                    timelockBlocks = lock,
                    generatedSecretHex = sec,
                    onResult = cb
                )
            },
            onPrepareClaimHtlc = { htlc, preimage, dest, cb ->
                viewModel.prepareClaimHtlcSwap(htlc, preimage, dest, cb)
            },
            onPrepareRefundHtlc = { htlc, dest, cb ->
                viewModel.prepareRefundHtlcSwap(htlc, dest, cb)
            },
            onSignAndBroadcastHtlc = { plan, cb ->
                viewModel.signAndBroadcastHtlcPlan(plan, cb)
            },
            onPrepareBridge = { dir, asset, amt, recv, dep, evmHash, cb ->
                viewModel.prepareBridgeTransfer(dir, asset, amt, recv, dep, evmHash, cb)
            },
            onExecuteBridge = { plan, cb ->
                viewModel.executeBridgeTransfer(plan, cb)
            },
            onInspectBroadcastTx = { tx ->
                viewModel.dismissTradeSheet()
                viewModel.inspectTransactionDetail(tx)
            },
            onPrepareCreateOrderDecimal = { giveA, giveAmt, askTokenId, askSym, askText, concludeAddr, cb ->
                viewModel.prepareCreateDexOrderDecimal(giveA, giveAmt, askTokenId, askSym, askText, concludeAddr, cb)
            },
            onPrepareInitiateHtlcWithTimelock = { amt, hash, spend, refund, lock, sec, btcCsv, role, cb ->
                viewModel.prepareInitiateHtlcSwap(
                    amountAtoms = amt,
                    secretHashHex = hash,
                    spendAddress = spend,
                    refundAddress = refund,
                    timelockBlocks = lock,
                    generatedSecretHex = sec,
                    btcCounterpartyTimelockBlocks = btcCsv,
                    htlcSwapRole = role,
                    onResult = cb
                )
            },
            onPrepareBridgeDecimal = { dir, asset, amtDec, recv, dep, evmHash, cb ->
                viewModel.prepareBridgeTransferDecimal(
                    direction = dir,
                    asset = asset,
                    amountDecimal = amtDec,
                    receiverAddress = recv,
                    depositAddressOverride = dep,
                    evmTxHash = evmHash,
                    requireLiveSchedule = true,
                    onResult = cb
                )
            },
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
            onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
            onSignAndBroadcastDexWithCipher = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastDexPlan(
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            },
            onSignAndBroadcastHtlcWithCipher = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastHtlcPlan(
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            },
            onExecuteBridgeWithCipher = { plan, unlockedCipher, cb ->
                viewModel.executeBridgeTransfer(
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            }
        )
    }

    if (!LocalGlobalModalsMounted.current) {
        inspectedTx?.let { detail ->
            TransactionDetailBottomSheet(
                tx = detail,
                spotPriceUsd = spotPriceUsd,
                hideBalances = hideBalances,
                onDismiss = { viewModel.dismissInspectedTransactionDetail() },
                onInspectAddress = { addr ->
                    viewModel.dismissInspectedTransactionDetail()
                    viewModel.openWalletInLiveTracker(addr)
                },
                btcRecommendedFees = btcSnapshot?.recommendedFees,
                requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
                onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
                onPrepareRbfBump = { origTx, newRate, allowOverride, cb ->
                    viewModel.prepareBitcoinRbfBump(origTx, newRate, allowOverride, cb)
                },
                onSignAndBroadcastRbfBump = { plan, unlockedCipher, cb ->
                    viewModel.signAndBroadcastBitcoinRbfBump(
                        plan = plan,
                        unlockedCipher = unlockedCipher,
                        onOutcome = cb
                    )
                },
                onInspectReplacementTx = { replacement ->
                    viewModel.inspectTransactionDetail(replacement)
                }
            )
        }
    }
}
