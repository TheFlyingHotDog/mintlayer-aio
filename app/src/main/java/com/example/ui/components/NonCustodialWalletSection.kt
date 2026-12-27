package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Pending
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.example.ui.dialogs.BitcoinReceiveBottomSheet
import com.example.ui.dialogs.BitcoinSendBottomSheet
import com.example.ui.dialogs.CreateWalletBottomSheet
import com.example.ui.dialogs.ImportWalletBottomSheet
import com.example.ui.dialogs.PortfolioSummaryAndExportDialog
import com.example.ui.dialogs.ReceiveAddressBottomSheet
import com.example.ui.dialogs.SendAssetBottomSheet
import com.example.ui.dialogs.TransactionDetailBottomSheet
import com.example.ui.dialogs.WalletAccountSwitcherDialog
import com.example.ui.dialogs.WalletSecurityBottomSheet
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.formatBech32mIdentifier
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.BitcoinOnOrangeInk
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TABULAR_NUMERALS_FEATURE_SETTINGS
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private enum class WalletActivityFilter(val label: String) {
    ALL("ALL"),
    BTC("BTC"),
    SENT("SENT"),
    RECEIVED("RECEIVED"),
    STAKING("STAKING"),
    DEX_BRIDGE("DEX / SWAP")
}

private val BitcoinCardOrange = Color(0xFFF7931A)

/**
 * Non-Custodial Mojito-Parity Wallet Portfolio + Merged HD Activity Feed Card.
 * Lives inside the Wallets Hub alongside the Watch-Only Wallet Tracker and Staking Pools.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NonCustodialWalletCard(
    profile: NonCustodialVaultProfile?,
    snapshot: NonCustodialWalletSnapshot?,
    txHistory: List<TransactionDetailRecord>,
    spotPriceUsd: Double,
    isSyncing: Boolean,
    statusMessage: String?,
    onOpenCreateWallet: () -> Unit,
    onOpenImportWallet: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenSend: () -> Unit,
    onOpenReceive: () -> Unit,
    onOpenSecurity: () -> Unit,
    onSelectTransaction: (TransactionDetailRecord) -> Unit,
    btcSnapshot: BitcoinWalletSnapshot? = null,
    onOpenBtcSend: () -> Unit = {},
    onOpenBtcReceive: () -> Unit = {},
    accountCount: Int = 1,
    onOpenAccountSwitcher: () -> Unit = {},
    onOpenPortfolioSummary: () -> Unit = {},
    onOpenExportCsv: () -> Unit = {},
    hideBalances: Boolean = false,
    onToggleHideBalances: () -> Unit = {},
    appLockEnabled: Boolean = false,
    onToggleAppLock: () -> Unit = {},
    onActivateBitcoinWallet: (() -> Unit)? = null,
    isActivatingBitcoinWallet: Boolean = false,
    canUpgradeHardwareAuth: Boolean = false,
    poolNamesById: Map<String, String> = emptyMap(),
    onInspectUnbondingTx: ((String) -> Unit)? = null,
    currentChainHeight: Long = 0L,
    observedBlockTimeSec: Double = 120.0,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val bech32mMode = LocalBech32mDisplayMode.current
    var activityFilter by rememberSaveable { mutableStateOf(WalletActivityFilter.ALL) }

    Surface(
        color = SurfaceDark,
        shape = AppThemeCardShape,
        border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.48f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = MintlayerGreen)
            .testTag("non_custodial_wallet_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            if (profile == null) {
                // Onboarding Setup State
                Tactile3dSectionHeader(
                    title = "MINTLAYER & BITCOIN WALLET",
                    subtitle = "Self-custody keys secured in hardware keystore",
                    iconKind = Mintlayer3dIconKind.WALLET_VAULT,
                    accentColor = MintlayerGreen
                )
                Text(
                    text = "Create a new wallet or import a 12/24-word recovery phrase to manage Mintlayer (ML), Bitcoin (BTC), tokens, staking, swaps, and activity.",
                    color = TextSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Tactile3dButton(
                        onClick = onOpenCreateWallet,
                        containerColor = MintlayerGreen,
                        contentColor = OnAccentSecondary,
                        modifier = Modifier.weight(1f).testTag("wallet_create_new_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("CREATE", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    }
                    Tactile3dOutlinedButton(
                        onClick = onOpenImportWallet,
                        accentColor = NeonCyan,
                        modifier = Modifier.weight(1f).testTag("wallet_import_seed_btn")
                    ) {
                        Mintlayer3dIcon(kind = Mintlayer3dIconKind.WALLET_HARDWARE_KEYSTORE, size = 16.dp, accentColor = NeonCyan)
                        Text("IMPORT SEED", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            } else {
                // Active Vault Header with inline Multi-Account Switcher
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Row 1: Full-width Account Identity & Switcher (zero mid-word wrapping)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenAccountSwitcher() }
                            .padding(vertical = 2.dp)
                            .testTag("wallet_account_switcher_btn")
                    ) {
                        Mintlayer3dIconBadge(
                            kind = Mintlayer3dIconKind.WALLET_VAULT,
                            badgeSize = 40.dp,
                            iconSize = 21.dp,
                            accentColor = MintlayerGreen
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = profile.walletName.uppercase(Locale.US),
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (accountCount > 1) {
                                    "${formatBech32mIdentifier(profile.primaryReceiveAddress, bech32mMode)} • $accountCount Accounts"
                                } else {
                                    formatBech32mIdentifier(profile.primaryReceiveAddress, bech32mMode)
                                },
                                color = TextMuted,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .appTheme3dGlossPill(
                                    containerColor = NeonCyan.copy(alpha = 0.14f),
                                    accentColor = NeonCyan,
                                    cornerRadius = 999.dp,
                                    isSelected = false
                                )
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "SWITCH",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Default.ExpandMore,
                                contentDescription = "Switch wallet account",
                                tint = NeonCyan,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    // Row 2: Dedicated Recessed 3D Quick-Action Utility Dock (4 equal-width buttons, zero clipping)
                    Recessed3dWell(
                        containerColor = SurfaceRecessed,
                        accentColor = BorderSubtle,
                        cornerRadius = 12.dp,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Tactile3dIconButton(
                                onClick = onToggleHideBalances,
                                isActive = hideBalances,
                                accentColor = if (hideBalances) WhaleGold else NeonCyan,
                                minSize = 44.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("wallet_hide_balances_btn")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = if (hideBalances) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (hideBalances) "Show Balances" else "Hide Balances",
                                        tint = if (hideBalances) WhaleGold else TextSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Text(
                                        text = if (hideBalances) "SHOW" else "HIDE",
                                        color = if (hideBalances) WhaleGold else TextMuted,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                        maxLines = 1
                                    )
                                }
                            }

                            Tactile3dIconButton(
                                onClick = onToggleAppLock,
                                isActive = appLockEnabled,
                                accentColor = MintlayerGreen,
                                minSize = 44.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("wallet_app_lock_toggle_btn")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Fingerprint,
                                        contentDescription = if (appLockEnabled) "Disable Biometric App Lock" else "Enable Biometric App Lock",
                                        tint = if (appLockEnabled) MintlayerGreen else TextSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Text(
                                        text = "LOCK",
                                        color = if (appLockEnabled) MintlayerGreen else TextMuted,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                        maxLines = 1
                                    )
                                }
                            }

                            Tactile3dIconButton(
                                onClick = onOpenSecurity,
                                accentColor = WhaleGold,
                                minSize = 44.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("wallet_vault_security_btn")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Mintlayer3dIcon(
                                        kind = Mintlayer3dIconKind.WALLET_HARDWARE_KEYSTORE,
                                        size = 17.dp,
                                        accentColor = WhaleGold,
                                        contentDescriptionText = "Vault Security"
                                    )
                                    Text(
                                        text = "VAULT",
                                        color = WhaleGold,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                        maxLines = 1
                                    )
                                }
                            }

                            Tactile3dIconButton(
                                onClick = onSyncNow,
                                enabled = !isSyncing,
                                accentColor = NeonCyan,
                                minSize = 44.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("wallet_hd_sync_btn")
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    if (isSyncing) {
                                        CircularProgressIndicator(
                                            color = NeonCyan,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "Sync HD Wallet",
                                            tint = NeonCyan,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    Text(
                                        text = "SYNC",
                                        color = NeonCyan,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                if (canUpgradeHardwareAuth) {
                    Recessed3dWell(
                        containerColor = SurfaceRecessed,
                        accentColor = MintlayerGreen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wallet_hw_upgrade_banner")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Mintlayer3dIconBadge(
                                    kind = Mintlayer3dIconKind.WALLET_HARDWARE_KEYSTORE,
                                    badgeSize = 32.dp,
                                    iconSize = 17.dp,
                                    accentColor = MintlayerGreen
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "HARDWARE KEYSTORE UPGRADE",
                                        color = MintlayerGreen,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.5.sp
                                    )
                                    Text(
                                        text = "Bind \"${profile.walletName}\" to per-use biometric/PIN Keystore encryption.",
                                        color = TextSecondary,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                            Tactile3dButton(
                                onClick = onOpenSecurity,
                                containerColor = MintlayerGreen,
                                contentColor = OnAccentSecondary,
                                minHeight = 38.dp,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("wallet_hw_upgrade_banner_btn")
                            ) {
                                Text(
                                    text = "UPGRADE",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                // First-Class Native Bitcoin (BTC) Recessed Asset Well (Mojito Dual-Chain Parity: BIP-84 bc1q + BIP-49 3...)
                val needsBtcActivation = profile.btcSegwitZpub.isBlank() || profile.btcNestedSegwitYpub.isBlank()
                val btcTotalSats = btcSnapshot?.totalSats ?: 0L
                val btcUnconfSats = btcSnapshot?.unconfirmedDeltaSats ?: 0L
                val btcUsdVal = btcSnapshot?.totalUsd ?: 0.0
                val btcPrimarySegwit = btcSnapshot?.primarySegwitAddress?.ifBlank { profile.primaryBtcSegwitAddress }
                    ?: profile.primaryBtcSegwitAddress
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                        .appTheme3dSunkenWell(
                            containerColor = SurfaceRecessed,
                            accentColor = BitcoinCardOrange,
                            cornerRadius = AppThemeSubCardCornerRadius
                        )
                        .padding(14.dp)
                        .testTag("btc_wallet_asset_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            CoinOrTokenIcon(symbol = "BTC", size = 26.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "BITCOIN (BTC)",
                                    color = BitcoinCardOrange,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "SegWit (bc1q) & Legacy (3...)",
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 11.5.sp,
                                    softWrap = true
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            TabularKpiText(
                                text = if (hideBalances) "••••• BTC" else "${BitcoinWalletSyncAndTxEngine.formatBtc(btcTotalSats)} BTC",
                                color = TextPrimary,
                                fontSize = 18.sp,
                                modifier = Modifier.testTag("btc_wallet_balance_text")
                            )
                            Text(
                                text = if (hideBalances) {
                                    "••••• USD"
                                } else {
                                    buildString {
                                        if (btcUsdVal > 0.0) append("≈ $${String.format(Locale.US, "%,.2f", btcUsdVal)} USD")
                                        else append("${String.format(Locale.US, "%,d", btcTotalSats)} sats")
                                        if (btcUnconfSats != 0L) {
                                            val s = if (btcUnconfSats > 0L) "+" else ""
                                            append(" • $s${BitcoinWalletSyncAndTxEngine.formatBtc(btcUnconfSats)} mempool")
                                        }
                                    }
                                },
                                color = if (btcUnconfSats != 0L) WhaleGold else TextMuted,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.5.sp,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS)
                            )
                        }
                    }

                    if (needsBtcActivation) {
                        Text(
                            text = "Bitcoin HD keys are not activated on this vault yet. Authorize to derive Native SegWit (bc1q) & Nested SegWit (3...) accounts.",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.5.sp,
                            modifier = Modifier.testTag("btc_activation_required_notice")
                        )
                        if (onActivateBitcoinWallet != null) {
                            Tactile3dButton(
                                enabled = !isActivatingBitcoinWallet,
                                onClick = onActivateBitcoinWallet,
                                containerColor = BitcoinCardOrange,
                                contentColor = BitcoinOnOrangeInk,
                                minHeight = 46.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("btc_activate_wallet_btn")
                            ) {
                                Mintlayer3dIcon(kind = Mintlayer3dIconKind.WALLET_HARDWARE_KEYSTORE, size = 16.dp, accentColor = BitcoinOnOrangeInk)
                                Text(
                                    text = if (isActivatingBitcoinWallet) "ACTIVATING BITCOIN WALLET…" else "ACTIVATE BITCOIN (BTC) WALLET",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    } else if (btcPrimarySegwit.isNotBlank()) {
                        Text(
                            text = "SegWit: ${formatBech32mIdentifier(btcPrimarySegwit, bech32mMode)}",
                            color = TextMuted,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.sp
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Tactile3dButton(
                            enabled = !needsBtcActivation && btcSnapshot != null,
                            onClick = onOpenBtcSend,
                            containerColor = BitcoinCardOrange,
                            contentColor = BitcoinOnOrangeInk,
                            minHeight = 44.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btc_send_btn")
                        ) {
                            Mintlayer3dIcon(kind = Mintlayer3dIconKind.WALLET_SEND, size = 16.dp, accentColor = BitcoinOnOrangeInk)
                            Text("SEND BTC", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                        Tactile3dOutlinedButton(
                            enabled = !needsBtcActivation,
                            onClick = onOpenBtcReceive,
                            accentColor = if (needsBtcActivation) TextMuted else BitcoinCardOrange,
                            minHeight = 44.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btc_receive_btn")
                        ) {
                            Mintlayer3dIcon(kind = Mintlayer3dIconKind.WALLET_RECEIVE, size = 16.dp, accentColor = if (needsBtcActivation) TextMuted else BitcoinCardOrange)
                            Text("RECEIVE BTC", color = if (needsBtcActivation) TextMuted else BitcoinCardOrange, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                // Total Controlled ML Recessed Hero Well + 4-Bucket Mojito Parity Breakdown
                val totalMl = snapshot?.totalControlledMl ?: 0.0
                val totalUsd = totalMl * spotPriceUsd.coerceAtLeast(0.0)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                        .appTheme3dSunkenWell(
                            containerColor = SurfaceRecessed,
                            accentColor = MintlayerGreen,
                            cornerRadius = AppThemeSubCardCornerRadius
                        )
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MINTLAYER VAULT BALANCE",
                                color = TextMuted,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            TabularKpiText(
                                text = if (hideBalances) "••••• ML" else "${String.format(Locale.US, "%,.4f", totalMl)} ML",
                                color = if (ActiveVisualThemeState.isChromostereopsis) TextPrimary else MintlayerGreen,
                                fontSize = 24.sp,
                                modifier = Modifier.testTag("non_custodial_total_ml")
                            )
                        }
                        CoinOrTokenIcon(symbol = "ML", size = 30.dp)
                    }
                    Text(
                        text = buildString {
                            if (hideBalances) {
                                append("≈ ••••• USD • ")
                            } else if (spotPriceUsd > 0.0) {
                                append("≈ $${String.format(Locale.US, "%,.2f", totalUsd)} USD • ")
                            }
                            val activeCount = snapshot?.derivedAddresses?.count { it.isUsed } ?: 0
                            append("$activeCount active address${if (activeCount == 1) "" else "es"}")
                        },
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 12.sp,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS)
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BalanceBucketPill("SPENDABLE", snapshot?.spendableMl ?: 0.0, MintlayerGreen, hideBalances)
                        BalanceBucketPill("STAKED", snapshot?.stakedMl ?: 0.0, NeonCyan, hideBalances)
                        BalanceBucketPill("UNBONDING", snapshot?.unbondingLockedMl ?: 0.0, WhaleGold, hideBalances)
                        BalanceBucketPill("IN ORDERS", snapshot?.dexLockedMl ?: 0.0, PurpleAccent, hideBalances)
                    }
                }

                // Primary Send / Receive Action Buttons (pinned above unbonding/unstaking countdowns)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Tactile3dButton(
                        enabled = snapshot != null,
                        onClick = onOpenSend,
                        containerColor = NeonCyan,
                        contentColor = OnAccentPrimary,
                        modifier = Modifier.weight(1f).testTag("wallet_open_send_btn")
                    ) {
                        Mintlayer3dIcon(kind = Mintlayer3dIconKind.WALLET_SEND, size = 17.dp, accentColor = OnAccentPrimary)
                        Text("SEND ML", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    }
                    Tactile3dButton(
                        onClick = onOpenReceive,
                        containerColor = MintlayerGreen,
                        contentColor = OnAccentSecondary,
                        modifier = Modifier.weight(1f).testTag("wallet_open_receive_btn")
                    ) {
                        Mintlayer3dIcon(kind = Mintlayer3dIconKind.WALLET_RECEIVE, size = 17.dp, accentColor = OnAccentSecondary)
                        Text("RECEIVE ML", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    }
                }

                val walletUnbondingLocks = remember(snapshot?.unbondingLocks) {
                    snapshot?.unbondingLocks.orEmpty().filterEligibleUnbondingLocks()
                }
                if (walletUnbondingLocks.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                            .appTheme3dSunkenWell(
                                containerColor = SurfaceRecessed,
                                accentColor = WhaleGold,
                                cornerRadius = AppThemeSubCardCornerRadius
                            )
                            .padding(12.dp)
                            .testTag("wallet_unbonding_countdowns_card")
                    ) {
                        UnbondingLocksCountdownSection(
                            unbondingLocks = walletUnbondingLocks,
                            poolNamesById = poolNamesById,
                            spotPriceUsd = spotPriceUsd,
                            hideBalances = hideBalances,
                            headerTitle = "UNBONDING / UNSTAKING COUNTDOWNS (${walletUnbondingLocks.size})",
                            onInspectTxId = onInspectUnbondingTx,
                            currentChainHeight = currentChainHeight,
                            observedBlockTimeSec = observedBlockTimeSec
                        )
                    }
                }

                // Native Mintlayer Tokens & NFTs (Enhanced Asset Badges, Metadata & Copyable Token ID)
                val holdings = snapshot?.tokenHoldings.orEmpty()
                if (holdings.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "NATIVE TOKENS & NFTS (${holdings.size})",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        holdings.forEach { h ->
                            val assetAccent = if (h.isNft) PurpleAccent else MintlayerGreen
                            val monogram = h.symbol.trim().take(3).uppercase(Locale.US).ifBlank { "TOK" }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceElevated)
                                    .border(1.dp, assetAccent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("wallet_token_holding_${h.tokenId}"),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(assetAccent.copy(alpha = 0.18f))
                                                .border(1.dp, assetAccent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                                        ) {
                                            Text(
                                                text = monogram,
                                                color = assetAccent,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontWeight = FontWeight.Black,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Text(
                                                    text = if (h.isNft && h.nftName.isNotBlank()) h.nftName else h.symbol,
                                                    color = TextPrimary,
                                                    fontFamily = RobotoMonoFontFamily,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 13.5.sp,
                                                    softWrap = true
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(5.dp))
                                                        .background(assetAccent.copy(alpha = 0.16f))
                                                        .border(1.dp, assetAccent.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                ) {
                                                    Text(
                                                        text = if (h.isNft) "NFT" else "MLS-01 • ${h.decimals}d",
                                                        color = assetAccent,
                                                        fontFamily = RobotoMonoFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.sp,
                                                        softWrap = true
                                                    )
                                                }
                                            }
                                            TapToCopyIdentifier(
                                                rawValue = h.tokenId,
                                                copyLabel = "${h.symbol} Token ID",
                                                color = TextMuted,
                                                fontSize = 11.5.sp
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = if (hideBalances) "•••• ${h.symbol}" else h.formatTotal(),
                                            color = assetAccent,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                        if (h.lockedAtoms > java.math.BigInteger.ZERO) {
                                            Text(
                                                text = if (hideBalances) "Spendable: ••••" else "Spendable: ${h.formatSpendable()}",
                                                color = TextSecondary,
                                                fontFamily = RobotoMonoFontFamily,
                                                fontSize = 11.5.sp,
                                                softWrap = true
                                            )
                                        }
                                    }
                                }
                                if (h.isNft && h.nftDescription.isNotBlank()) {
                                    Text(
                                        text = h.nftDescription,
                                        color = TextSecondary,
                                        fontSize = 11.5.sp,
                                        softWrap = true
                                    )
                                }
                            }
                        }
                    }
                }

                statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 12.sp
                    )
                }

                HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

                // Merged HD Wallet Activity Feed (Mintlayer ML + Bitcoin BTC unified)
                val filteredHistory = remember(txHistory, activityFilter) {
                    txHistory.filter { tx ->
                        when (activityFilter) {
                            WalletActivityFilter.ALL -> true
                            WalletActivityFilter.BTC -> tx.isBitcoinTx
                            WalletActivityFilter.SENT -> tx.actionType in setOf(
                                WalletTxActionType.SENT,
                                WalletTxActionType.TOKEN_TRANSFER,
                                WalletTxActionType.BTC_SENT
                            )
                            WalletActivityFilter.RECEIVED -> tx.actionType in setOf(
                                WalletTxActionType.RECEIVED,
                                WalletTxActionType.SELF_TRANSFER,
                                WalletTxActionType.BTC_RECEIVED
                            )
                            WalletActivityFilter.STAKING -> tx.actionType == WalletTxActionType.STAKED_DELEGATION || tx.actionType == WalletTxActionType.WITHDRAWN_DELEGATION
                            WalletActivityFilter.DEX_BRIDGE -> tx.actionType in setOf(
                                WalletTxActionType.DEX_ORDER_CREATE,
                                WalletTxActionType.DEX_ORDER_FILL,
                                WalletTxActionType.DEX_ORDER_CONCLUDE,
                                WalletTxActionType.HTLC_ATOMIC_SWAP,
                                WalletTxActionType.BTC_HTLC_SWAP,
                                WalletTxActionType.EVM_BRIDGE
                            )
                        }
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Mintlayer3dIcon(
                            kind = Mintlayer3dIconKind.WALLET_UTXO,
                            size = 18.dp,
                            accentColor = NeonCyan
                        )
                        Text(
                            text = "ACTIVITY (${filteredHistory.size})",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                        val pendingCount = txHistory.count { it.isPendingMempool }
                        if (pendingCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(WhaleGold.copy(alpha = 0.2f))
                                    .border(1.dp, WhaleGold, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "$pendingCount PENDING",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(SurfaceElevated)
                                .border(1.dp, NeonCyan.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                                .clickable { onOpenPortfolioSummary() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("wallet_open_summary_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = "Portfolio Summary",
                                tint = NeonCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "SUMMARY",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                softWrap = true
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(SurfaceElevated)
                                .border(1.dp, MintlayerGreen.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                                .clickable { onOpenExportCsv() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("wallet_export_csv_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Export CSV",
                                tint = MintlayerGreen,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "CSV",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                softWrap = true
                            )
                        }
                    }
                }

                // Activity Type Filter Pills
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    WalletActivityFilter.entries.forEach { f ->
                        val selected = activityFilter == f
                        Tactile3dPill(
                            label = f.label,
                            selected = selected,
                            onClick = { activityFilter = f },
                            accentColor = NeonCyan,
                            selectedContentColor = OnAccentPrimary,
                            unselectedContainerColor = SurfaceElevated,
                            cornerRadius = 8.dp,
                            minHeight = 40.dp,
                            fontSize = 12.sp,
                            modifier = Modifier.testTag("wallet_activity_filter_${f.name}")
                        )
                    }
                }

                if (filteredHistory.isEmpty()) {
                    Text(
                        text = if (isSyncing) {
                            "Scanning external (0/i) and change (1/i) HD addresses for transactions…"
                        } else {
                            "No merged HD wallet transactions found for this filter yet."
                        },
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                } else {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("non_custodial_tx_history_list")
                    ) {
                        filteredHistory.take(25).forEach { tx ->
                            WalletActivityRow(
                                tx = tx,
                                spotPriceUsd = spotPriceUsd,
                                hideBalances = hideBalances,
                                onClick = { onSelectTransaction(tx) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BalanceBucketPill(label: String, amountMl: Double, color: Color, hideBalances: Boolean = false) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .appTheme3dSunkenWell(
                containerColor = SurfaceElevated,
                accentColor = color,
                cornerRadius = 8.dp
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            softWrap = true
        )
        TabularKpiText(
            text = if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.2f", amountMl)} ML",
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.5.sp
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WalletActivityRow(
    tx: TransactionDetailRecord,
    spotPriceUsd: Double,
    hideBalances: Boolean = false,
    onClick: () -> Unit
) {
    val mode = LocalBech32mDisplayMode.current
    val isMempool = tx.status == WalletTxConfirmationStatus.MEMPOOL
    val deltaColor = if (tx.isBitcoinTx) {
        when {
            tx.btcNetSats > 0L -> MintlayerGreen
            tx.btcNetSats < 0L -> FieryRed
            else -> BitcoinCardOrange
        }
    } else {
        when {
            tx.netMlDeltaAtoms > BigInteger.ZERO -> MintlayerGreen
            tx.netMlDeltaAtoms < BigInteger.ZERO -> FieryRed
            else -> NeonCyan
        }
    }
    val iconKind = when (tx.actionType) {
        WalletTxActionType.SENT, WalletTxActionType.BTC_SENT -> Mintlayer3dIconKind.WALLET_SEND
        WalletTxActionType.RECEIVED, WalletTxActionType.BTC_RECEIVED -> Mintlayer3dIconKind.WALLET_RECEIVE
        WalletTxActionType.BTC_HTLC_SWAP, WalletTxActionType.HTLC_ATOMIC_SWAP -> Mintlayer3dIconKind.BTC_HTLC_SWAP
        WalletTxActionType.STAKED_DELEGATION, WalletTxActionType.WITHDRAWN_DELEGATION -> Mintlayer3dIconKind.STAKING_DELEGATIONS
        WalletTxActionType.EVM_BRIDGE -> Mintlayer3dIconKind.CROSS_CHAIN_BRIDGE
        else -> Mintlayer3dIconKind.DEX_SWAP_BRIDGE
    }
    val timeText = remember(tx.timestampMs) {
        SimpleDateFormat("MMM dd • HH:mm", Locale.US).format(Date(tx.timestampMs))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
            .appTheme3dSunkenWell(
                containerColor = SurfaceRecessed,
                accentColor = if (isMempool) WhaleGold else deltaColor,
                cornerRadius = AppThemeSubCardCornerRadius
            )
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 10.dp)
            .testTag("wallet_tx_row_${tx.txId}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Mintlayer3dIconBadge(
                kind = iconKind,
                badgeSize = 34.dp,
                iconSize = 18.dp,
                accentColor = deltaColor
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = tx.actionType.shortTag,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        softWrap = true
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background((if (isMempool) WhaleGold else MintlayerGreen).copy(alpha = 0.18f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(
                                imageVector = if (isMempool) Icons.Default.Pending else Icons.Default.Verified,
                                contentDescription = null,
                                tint = if (isMempool) WhaleGold else MintlayerGreen,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = tx.status.badgeText,
                                color = if (isMempool) WhaleGold else MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                softWrap = true
                            )
                        }
                    }
                }
                Text(
                    text = buildString {
                        append(timeText)
                        if (tx.counterpartyPrimary.isNotBlank()) {
                            append(" • ")
                            append(formatBech32mIdentifier(tx.counterpartyPrimary, mode))
                        }
                    },
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    softWrap = true
                )
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            if (tx.isBitcoinTx) {
                val sign = if (tx.btcNetSats > 0L) "+" else if (tx.btcNetSats < 0L) "-" else ""
                Text(
                    text = if (hideBalances) "•••• BTC" else "$sign${BitcoinWalletSyncAndTxEngine.formatBtc(abs(tx.btcNetSats))} BTC",
                    color = deltaColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp
                )
                Text(
                    text = if (hideBalances) "•••• sats" else "${String.format(Locale.US, "%,d", abs(tx.btcNetSats))} sats",
                    color = BitcoinCardOrange,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 11.sp
                )
            } else {
                val sign = if (tx.netMlDeltaAtoms > BigInteger.ZERO) "+" else if (tx.netMlDeltaAtoms < BigInteger.ZERO) "-" else ""
                val absMl = abs(tx.netMlDelta)
                Text(
                    text = if (hideBalances) "•••• ML" else "$sign${String.format(Locale.US, "%,.3f", absMl)} ML",
                    color = deltaColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp
                )
                if (tx.tokenDeltas.isNotEmpty()) {
                    Text(
                        text = if (hideBalances) "•••• ${tx.tokenDeltas.first().symbol}" else tx.tokenDeltas.first().formattedSigned(),
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                } else if (spotPriceUsd > 0.0) {
                    Text(
                        text = if (hideBalances) "$••••" else "$${String.format(Locale.US, "%,.2f", absMl * spotPriceUsd)}",
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

/**
 * Self-contained host wiring [NonCustodialWalletCard] to [MintlayerSurveillanceViewModel]
 * and all 6 non-custodial wallet sheets (Create, Import, Receive, Send, Security, Transaction Detail).
 */
@Composable
fun NonCustodialWalletHost(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val profile by viewModel.nonCustodialVaultProfile.collectAsState()
    val accounts by viewModel.walletAccounts.collectAsState()
    val snapshot by viewModel.nonCustodialSnapshot.collectAsState()
    val btcSnapshot by viewModel.bitcoinSnapshot.collectAsState()
    val txHistory by viewModel.nonCustodialTxHistory.collectAsState()
    val isSyncing by viewModel.isSyncingNonCustodialWallet.collectAsState()
    val statusMsg by viewModel.nonCustodialStatusMessage.collectAsState()
    val market by viewModel.marketOverview.collectAsState()
    val observedBlockTimeSec by viewModel.poolOpsObservedBlockTimeSec.collectAsState()
    val stakingPools by viewModel.stakingPoolLeaderboard.collectAsState()
    val poolNamesById = remember(stakingPools) {
        stakingPools.associate { it.poolId.trim().lowercase(Locale.US) to it.poolName }
    }
    val inspectedTx by viewModel.inspectedTxDetail.collectAsState()
    val hideBalances by viewModel.hideBalances.collectAsState()
    val appLockEnabled by viewModel.appLockEnabled.collectAsState()
    val hostContext = LocalContext.current

    var showCreateSheet by remember { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showAccountSwitcher by remember { mutableStateOf(false) }
    var showPortfolioModal by remember { mutableStateOf(false) }
    var portfolioModalStartOnExport by remember { mutableStateOf(false) }
    var showReceiveSheet by remember { mutableStateOf(false) }
    var showSendSheet by remember { mutableStateOf(false) }
    var showBtcReceiveSheet by remember { mutableStateOf(false) }
    var showBtcSendSheet by remember { mutableStateOf(false) }
    var showSecuritySheet by remember { mutableStateOf(false) }
    var isActivatingBitcoinWallet by remember { mutableStateOf(false) }

    val needsBtcActivation = profile != null &&
        (profile!!.btcSegwitZpub.isBlank() || profile!!.btcNestedSegwitYpub.isBlank())

    fun activateBitcoinWalletWithAuth() {
        val activeProf = profile ?: return
        if (isActivatingBitcoinWallet) return
        isActivatingBitcoinWallet = true
        InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
            context = hostContext,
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
                        Toast.makeText(hostContext, "Bitcoin (BTC) wallet activated", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(hostContext, err.message ?: "Bitcoin activation failed.", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onError = { err ->
                isActivatingBitcoinWallet = false
                Toast.makeText(hostContext, err, Toast.LENGTH_LONG).show()
            }
        )
    }

    // P1-22: Track open local ML/BTC send sheets (or RBF detail sheet when local) so foreground/block-tip auto-sync never races mid-signing.
    val localRbfDetailOpen = !LocalGlobalModalsMounted.current &&
        inspectedTx?.let { it.isBitcoinTx && it.isPendingMempool && it.btcRbfMeta?.canRbfBump == true } == true
    val anyLocalSendOpen = showSendSheet || showBtcSendSheet || localRbfDetailOpen
    DisposableEffect(anyLocalSendOpen) {
        if (anyLocalSendOpen) {
            viewModel.beginLocalSendSheet()
        }
        onDispose {
            if (anyLocalSendOpen) {
                viewModel.endLocalSendSheet()
            }
        }
    }

    NonCustodialWalletCard(
        profile = profile,
        snapshot = snapshot,
        txHistory = txHistory,
        spotPriceUsd = market.price,
        isSyncing = isSyncing,
        statusMessage = statusMsg,
        onOpenCreateWallet = { showCreateSheet = true },
        onOpenImportWallet = { showImportSheet = true },
        onSyncNow = { viewModel.syncNonCustodialWalletNow(forceFullAudit = true) },
        onOpenSend = { showSendSheet = true },
        onOpenReceive = { showReceiveSheet = true },
        onOpenSecurity = { showSecuritySheet = true },
        onSelectTransaction = { viewModel.inspectTransactionDetail(it) },
        btcSnapshot = btcSnapshot,
        onOpenBtcSend = {
            if (needsBtcActivation) activateBitcoinWalletWithAuth() else showBtcSendSheet = true
        },
        onOpenBtcReceive = {
            if (needsBtcActivation) activateBitcoinWalletWithAuth() else showBtcReceiveSheet = true
        },
        onActivateBitcoinWallet = { activateBitcoinWalletWithAuth() },
        isActivatingBitcoinWallet = isActivatingBitcoinWallet,
        canUpgradeHardwareAuth = profile?.let { viewModel.canUpgradeActiveAccountToHardwareAuth(it.accountId) } == true,
        poolNamesById = poolNamesById,
        onInspectUnbondingTx = { txId -> viewModel.lookupExplorerEntity(txId) },
        currentChainHeight = market.latestBlockHeight,
        observedBlockTimeSec = observedBlockTimeSec,
        accountCount = accounts.size.coerceAtLeast(if (profile != null) 1 else 0),
        onOpenAccountSwitcher = { showAccountSwitcher = true },
        onOpenPortfolioSummary = {
            portfolioModalStartOnExport = false
            showPortfolioModal = true
        },
        onOpenExportCsv = {
            portfolioModalStartOnExport = true
            showPortfolioModal = true
        },
        hideBalances = hideBalances,
        onToggleHideBalances = { viewModel.toggleHideBalances() },
        appLockEnabled = appLockEnabled,
        onToggleAppLock = {
            if (!appLockEnabled) {
                if (!com.example.wallet.BiometricAuthHelper.isDeviceCredentialConfigured(hostContext)) {
                    Toast.makeText(
                        hostContext,
                        "Set a PIN, pattern, or fingerprint in Android Settings before enabling App Lock.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    // P1-21: Require a live BiometricPrompt / PIN authentication success BEFORE enabling App Lock
                    // so hardware errors can never permanently lock out the user.
                    InAppAuthPromptGuard.authenticateGuarded(
                        context = hostContext,
                        title = "Enable App Lock",
                        subtitle = "Confirm biometrics or device PIN to activate App Lock",
                        onSuccess = {
                            viewModel.setAppLockEnabled(true)
                            Toast.makeText(
                                hostContext,
                                "Biometric / PIN App Lock enabled",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onError = { err ->
                            Toast.makeText(hostContext, err, Toast.LENGTH_LONG).show()
                        }
                    )
                }
            } else {
                InAppAuthPromptGuard.authenticateGuarded(
                    context = hostContext,
                    title = "Disable App Lock",
                    subtitle = "Confirm identity to turn off Biometric / PIN App Lock",
                    onSuccess = {
                        viewModel.setAppLockEnabled(false)
                        Toast.makeText(
                            hostContext,
                            "Biometric / PIN App Lock disabled",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onError = { err ->
                        Toast.makeText(hostContext, err, Toast.LENGTH_SHORT).show()
                    }
                )
            }
        },
        modifier = modifier
    )

    if (showPortfolioModal && profile != null) {
        PortfolioSummaryAndExportDialog(
            accountName = profile!!.walletName,
            records = txHistory,
            snapshot = snapshot,
            btcSnapshot = btcSnapshot,
            mlSpotUsd = market.price,
            hideBalances = hideBalances,
            initialTabIsExport = portfolioModalStartOnExport,
            onDismiss = { showPortfolioModal = false }
        )
    }

    if (showAccountSwitcher && profile != null) {
        WalletAccountSwitcherDialog(
            accounts = accounts.ifEmpty { listOf(profile!!) },
            activeAccountId = profile!!.accountId,
            onSelectAccount = { id -> viewModel.switchWalletAccount(id) },
            onRenameAccount = { id, newName -> viewModel.renameWalletAccount(id, newName) },
            onRemoveAccount = { id -> viewModel.removeWalletAccount(id) },
            onCreateNewAccount = { showCreateSheet = true },
            onImportAccount = { showImportSheet = true },
            onDismiss = { showAccountSwitcher = false }
        )
    }

    if (showCreateSheet) {
        CreateWalletBottomSheet(
            onDismiss = { showCreateSheet = false },
            onConfirmCreate = { mnemonic, passphrase, walletName, verified, onResult ->
                InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                    context = hostContext,
                    title = "Secure New Wallet in Hardware Keystore",
                    subtitle = "Bind your new Mintlayer wallet to hardware biometric/PIN authentication",
                    prepareEncryptCipher = { viewModel.prepareVaultEncryptCipher() },
                    allowUnauthenticatedFallbackWhenNoDeviceLock = true,
                    onSuccess = { unlockedEncryptCipher, hardwareAuthEnabled ->
                        viewModel.createOrImportNonCustodialWallet(
                            rawMnemonic = mnemonic,
                            passphrase = passphrase,
                            walletName = walletName,
                            backupVerified = verified,
                            requireHardwareUserAuth = hardwareAuthEnabled,
                            unlockedEncryptCipher = unlockedEncryptCipher,
                            onResult = { saveRes ->
                                saveRes.onSuccess {
                                    onResult(Result.success(Unit))
                                    showCreateSheet = false
                                }.onFailure { err ->
                                    val msg = err.message ?: "Wallet creation failed."
                                    Toast.makeText(hostContext, msg, Toast.LENGTH_LONG).show()
                                    onResult(Result.failure(err))
                                }
                            }
                        )
                    },
                    onError = { err ->
                        Toast.makeText(hostContext, err, Toast.LENGTH_LONG).show()
                        onResult(Result.failure(IllegalStateException(err)))
                    }
                )
            }
        )
    }

    if (showImportSheet) {
        ImportWalletBottomSheet(
            onDismiss = { showImportSheet = false },
            onConfirmImport = { mnemonic, passphrase, walletName, onResult ->
                InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                    context = hostContext,
                    title = "Secure Imported Wallet in Hardware Keystore",
                    subtitle = "Bind your imported Mintlayer wallet to hardware biometric/PIN authentication",
                    prepareEncryptCipher = { viewModel.prepareVaultEncryptCipher() },
                    allowUnauthenticatedFallbackWhenNoDeviceLock = true,
                    onSuccess = { unlockedEncryptCipher, hardwareAuthEnabled ->
                        viewModel.createOrImportNonCustodialWallet(
                            rawMnemonic = mnemonic,
                            passphrase = passphrase,
                            walletName = walletName,
                            backupVerified = true,
                            requireHardwareUserAuth = hardwareAuthEnabled,
                            unlockedEncryptCipher = unlockedEncryptCipher,
                            onResult = { saveRes ->
                                saveRes.onSuccess {
                                    onResult(Result.success(Unit))
                                    showImportSheet = false
                                }.onFailure { err ->
                                    val msg = err.message ?: "Wallet import failed."
                                    Toast.makeText(hostContext, msg, Toast.LENGTH_LONG).show()
                                    onResult(Result.failure(err))
                                }
                            }
                        )
                    },
                    onError = { err ->
                        Toast.makeText(hostContext, err, Toast.LENGTH_LONG).show()
                        onResult(Result.failure(IllegalStateException(err)))
                    }
                )
            }
        )
    }

    if (showReceiveSheet && profile != null) {
        val receiveAddr = snapshot?.nextUnusedReceiveAddress?.ifBlank { profile!!.primaryReceiveAddress }
            ?: profile!!.primaryReceiveAddress
        val receiveIdx = snapshot?.nextUnusedReceiveIndex ?: profile!!.nextUnusedReceiveIndex
        ReceiveAddressBottomSheet(
            address = receiveAddr,
            derivationPath = "m/44'/19788'/0'/0/$receiveIdx",
            onDismiss = { showReceiveSheet = false }
        )
    }

    if (showSendSheet && snapshot != null) {
        SendAssetBottomSheet(
            snapshot = snapshot!!,
            spotPriceUsd = market.price,
            hideBalances = hideBalances,
            onDismiss = { showSendSheet = false },
            onPreparePlan = { recipient, req, cb ->
                viewModel.prepareNonCustodialSend(recipient, req, cb)
            },
            onSignAndBroadcast = { plan, cb ->
                viewModel.signAndBroadcastNonCustodialSend(plan, cb)
            },
            onInspectBroadcastTx = { tx -> viewModel.inspectTransactionDetail(tx) },
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
            onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
            onSignAndBroadcastWithCipher = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastNonCustodialSend(
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            }
        )
    }

    if (showSecuritySheet && profile != null) {
        val activeProfile = profile!!
        WalletSecurityBottomSheet(
            walletName = activeProfile.walletName,
            primaryAddress = activeProfile.primaryReceiveAddress,
            wordCount = activeProfile.wordCount,
            hasPassphrase = activeProfile.hasPassphrase,
            onDismiss = { showSecuritySheet = false },
            onRevealPhrase = { cb ->
                viewModel.revealNonCustodialRecoveryPhrase(
                    onResult = cb,
                    expectedAccountId = activeProfile.accountId
                )
            },
            onWipeWallet = { viewModel.wipeNonCustodialWallet() },
            accountCount = accounts.size.coerceAtLeast(1),
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(activeProfile.accountId),
            onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(activeProfile.accountId) },
            onRevealPhraseWithCipher = { unlockedCipher, cb ->
                viewModel.revealNonCustodialRecoveryPhrase(
                    onResult = cb,
                    unlockedCipher = unlockedCipher,
                    expectedAccountId = activeProfile.accountId
                )
            },
            onRevealSecretWithCipher = { unlockedCipher, cb ->
                viewModel.revealNonCustodialRecoverySecret(
                    expectedAccountId = activeProfile.accountId,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            },
            canUpgradeHardwareAuth = viewModel.canUpgradeActiveAccountToHardwareAuth(activeProfile.accountId),
            onPrepareEncryptCipher = { viewModel.prepareVaultEncryptCipher() },
            onUpgradeToHardwareAuth = { unlockedEncryptCipher, cb ->
                viewModel.upgradeActiveAccountToHardwareAuth(
                    unlockedEncryptCipher = unlockedEncryptCipher,
                    expectedAccountId = activeProfile.accountId
                ) { res ->
                    cb(res.map { "Upgraded \"${it.walletName}\" to hardware-bound biometric Keystore." })
                }
            }
        )
    }

    if (showBtcReceiveSheet && profile != null && !needsBtcActivation) {
        val segwitAddr = btcSnapshot?.nextUnusedSegwitReceiveAddress?.ifBlank { profile!!.primaryBtcSegwitAddress }
            ?: profile!!.primaryBtcSegwitAddress
        val segwitIdx = btcSnapshot?.nextUnusedSegwitReceiveIndex ?: 0
        val nestedAddr = btcSnapshot?.nextUnusedNestedSegwitReceiveAddress?.ifBlank { profile!!.primaryBtcNestedSegwitAddress }
            ?: profile!!.primaryBtcNestedSegwitAddress
        val nestedIdx = btcSnapshot?.nextUnusedNestedSegwitReceiveIndex ?: 0
        BitcoinReceiveBottomSheet(
            segwitAddress = segwitAddr,
            segwitPath = "m/84'/0'/0'/0/$segwitIdx",
            nestedSegwitAddress = nestedAddr,
            nestedSegwitPath = "m/49'/0'/0'/0/$nestedIdx",
            onDismiss = { showBtcReceiveSheet = false }
        )
    }

    if (showBtcSendSheet && btcSnapshot != null && !needsBtcActivation) {
        BitcoinSendBottomSheet(
            snapshot = btcSnapshot!!,
            hideBalances = hideBalances,
            onDismiss = { showBtcSendSheet = false },
            onPrepareSend = { recipient, sats, feeRate, cb ->
                viewModel.prepareBitcoinSend(recipient, sats, feeRate, cb)
            },
            onSignAndBroadcast = { plan, cb ->
                viewModel.signAndBroadcastBitcoinSend(plan, cb)
            },
            onInspectBroadcastTx = { tx ->
                showBtcSendSheet = false
                viewModel.inspectTransactionDetail(tx)
            },
            requiresHardwareCryptoObject = viewModel.requiresVaultCryptoObjectUnlock(profile?.accountId),
            onPrepareDecryptCipher = { viewModel.prepareVaultDecryptCipher(profile?.accountId) },
            onSignAndBroadcastWithCipher = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastBitcoinSend(
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            },
            onPrepareSendWithOverride = { recipient, sats, feeRate, allowOverride, cb ->
                viewModel.prepareBitcoinSend(
                    recipientAddress = recipient,
                    amountSats = sats,
                    feeRateSatPerVb = feeRate,
                    allowHighFeeOverride = allowOverride,
                    onResult = cb
                )
            },
            onPrepareSendMax = { recipient, feeRate, allowOverride, cb ->
                viewModel.prepareBitcoinSendMax(
                    recipientAddress = recipient,
                    feeRateSatPerVb = feeRate,
                    allowHighFeeOverride = allowOverride,
                    onResult = cb
                )
            }
        )
    }

    if (!LocalGlobalModalsMounted.current) {
        inspectedTx?.let { detail ->
            TransactionDetailBottomSheet(
                tx = detail,
                spotPriceUsd = market.price,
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
