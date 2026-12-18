package com.example.ui.screens

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.MintlayerNetwork
import com.example.data.remote.MintlayerApiV2Client
import com.example.ui.components.AccidentalTapGuardDefaults
import com.example.ui.components.ClearSecretsOnBackgroundEffect
import com.example.ui.components.DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
import com.example.ui.components.DestructiveTypedConfirmDialog
import com.example.ui.components.HoldToConfirmButton
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.PoolOpsMonitorHost
import com.example.ui.components.SimpleConfirmDialog
import com.example.ui.components.copyPlainTextToClipboardSafe
import com.example.ui.components.copySensitiveToClipboardSafe
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.rememberDebouncedAction
import com.example.ui.components.rememberTapDebounceGate
import com.example.ui.components.rememberTransitionArmGuard
import com.example.ui.components.safeReadClipboardText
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
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.util.QrBitmapUtil
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.Bip39MnemonicEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.PoolOperatorRoleWalletUiState
import com.example.wallet.PoolOperatorWalletRole
import com.example.wallet.PoolPayoutsDestinationUiState
import com.example.wallet.PreparedSendTransactionPlan
import com.example.wallet.PreparedVaultDecryptCipher
import java.math.BigInteger
import java.util.Locale
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun PoolOperatorHubScreen(
    viewModel: MintlayerSurveillanceViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val payoutsDestState by viewModel.poolPayoutsDestinationState.collectAsStateWithLifecycle()
    val coldDecommState by viewModel.coldDecommWalletState.collectAsStateWithLifecycle()
    val mainWalletProfile by viewModel.nonCustodialVaultProfile.collectAsStateWithLifecycle()
    val hideBalances by viewModel.hideBalances.collectAsState()
    val spacing = currentCardSpacing()

    var createDialogRole by remember { mutableStateOf<PoolOperatorWalletRole?>(null) }
    var createMainPayoutsAccountDialog by remember { mutableStateOf(false) }
    var importDialogRole by remember { mutableStateOf<PoolOperatorWalletRole?>(null) }
    var keysDialogRole by remember { mutableStateOf<PoolOperatorWalletRole?>(null) }
    var qrDialogState by remember { mutableStateOf<Pair<PoolOperatorWalletRole, String>?>(null) }
    var sweepDialogRole by remember { mutableStateOf<PoolOperatorWalletRole?>(null) }
    var isMigratingLegacyVault by remember { mutableStateOf(false) }
    var showMigrateLegacyConfirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("pool_operator_hub_screen"),
        contentPadding = PaddingValues(spacing.listContentPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        item(key = "pool_operator_ml_poolops_notice") {
            PoolOperatorCompanionNoticeCard()
        }

        item(key = "pool_operator_separation_overview") {
            PoolOperatorSeparationOverviewCard(
                mainWalletConfigured = mainWalletProfile != null,
                payoutsConfigured = payoutsDestState.selectedAccount != null,
                coldDecommConfigured = coldDecommState.profile != null
            )
        }

        item(key = "pool_operator_payouts_wallet") {
            StreamlinedPoolPayoutsMainWalletCard(
                state = payoutsDestState,
                hideBalances = hideBalances,
                isMigratingLegacyVault = isMigratingLegacyVault,
                onSelectAccount = { accountId -> viewModel.selectPoolPayoutsMainAccount(accountId) },
                onRefresh = { viewModel.syncPoolPayoutsDestinationNow() },
                onCreateDedicatedAccount = { createMainPayoutsAccountDialog = true },
                onOpenMainWalletTab = { viewModel.setNavIndex(0) },
                onShowQr = { addr -> qrDialogState = PoolOperatorWalletRole.PAYOUTS to addr },
                onMigrateLegacyVault = {
                    if (!isMigratingLegacyVault) {
                        showMigrateLegacyConfirm = true
                    }
                }
            )
        }

        item(key = "pool_operator_cold_decomm_wallet") {
            PoolOperatorRoleWalletCard(
                state = coldDecommState,
                accentColor = WhaleGold,
                roleDescription = "Dedicated cold wallet protecting 40,000+ ML pool pledges on decommission. Paste its address into ML-PoolOps → Cold Decommission Address, and sign decommission QR/hex requests directly here.",
                sweepButtonLabel = "SEND MATURED FUNDS",
                hideBalances = hideBalances,
                cardTestTag = "pool_operator_cold_card",
                onCreateWallet = { createDialogRole = PoolOperatorWalletRole.COLD_DECOMMISSION },
                onImportWallet = { importDialogRole = PoolOperatorWalletRole.COLD_DECOMMISSION },
                onRefresh = { viewModel.syncPoolOperatorWallet(PoolOperatorWalletRole.COLD_DECOMMISSION) },
                onShowQr = { addr -> qrDialogState = PoolOperatorWalletRole.COLD_DECOMMISSION to addr },
                onOpenKeys = { keysDialogRole = PoolOperatorWalletRole.COLD_DECOMMISSION },
                onOpenSweep = { sweepDialogRole = PoolOperatorWalletRole.COLD_DECOMMISSION },
                onOpenColdSign = { viewModel.openManualColdDecommissionDialog("") }
            )
        }

        item(key = "pool_operator_node_monitor") {
            PoolOpsMonitorHost(viewModel = viewModel)
        }
    }

    if (createMainPayoutsAccountDialog) {
        CreatePoolOperatorWalletDialog(
            role = PoolOperatorWalletRole.PAYOUTS,
            isMainWalletSubAccount = true,
            generateMnemonic = { words -> viewModel.generateFreshPoolOperatorMnemonic(words) },
            onConfirmSave = { phrase, verified, onDone ->
                InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                    context = context,
                    title = "Secure Pool Payouts Account",
                    subtitle = "Bind your new Pool Payouts account to hardware biometric/PIN authentication",
                    prepareEncryptCipher = { viewModel.prepareVaultEncryptCipher() },
                    allowUnauthenticatedFallbackWhenNoDeviceLock = true,
                    onSuccess = { unlockedEncryptCipher, hardwareAuthEnabled ->
                        viewModel.createDedicatedPoolPayoutsMainAccount(
                            rawMnemonic = phrase,
                            walletName = "Pool Payouts",
                            backupVerified = verified,
                            requireHardwareUserAuth = hardwareAuthEnabled,
                            unlockedEncryptCipher = unlockedEncryptCipher
                        ) { res ->
                            onDone(res)
                            if (res.isSuccess) {
                                createMainPayoutsAccountDialog = false
                            }
                        }
                    },
                    onError = { err ->
                        onDone(Result.failure<Unit>(IllegalStateException(err)))
                    }
                )
            },
            onDismiss = { createMainPayoutsAccountDialog = false }
        )
    }

    createDialogRole?.let { role ->
        CreatePoolOperatorWalletDialog(
            role = role,
            generateMnemonic = { words -> viewModel.generateFreshPoolOperatorMnemonic(words) },
            onConfirmSave = { phrase, verified, onDone ->
                InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                    context = context,
                    title = "Secure ${role.title} in Hardware Keystore",
                    subtitle = "Bind your isolated ${role.title} to hardware biometric/PIN authentication",
                    prepareEncryptCipher = { viewModel.preparePoolOperatorEncryptCipher(role) },
                    allowUnauthenticatedFallbackWhenNoDeviceLock = true,
                    onSuccess = { unlockedEncryptCipher, hardwareAuthEnabled ->
                        viewModel.createOrImportPoolOperatorWallet(
                            role = role,
                            rawMnemonic = phrase,
                            walletName = role.title,
                            backupVerified = verified,
                            requireHardwareUserAuth = hardwareAuthEnabled,
                            unlockedEncryptCipher = unlockedEncryptCipher
                        ) { res ->
                            onDone(res)
                            if (res.isSuccess) {
                                createDialogRole = null
                            }
                        }
                    },
                    onError = { err ->
                        onDone(Result.failure<Unit>(IllegalStateException(err)))
                    }
                )
            },
            onDismiss = { createDialogRole = null }
        )
    }

    importDialogRole?.let { role ->
        ImportPoolOperatorWalletDialog(
            role = role,
            onConfirmImport = { phrase, passphrase, onDone ->
                InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                    context = context,
                    title = "Secure Imported ${role.title}",
                    subtitle = "Bind your isolated ${role.title} to hardware biometric/PIN authentication",
                    prepareEncryptCipher = { viewModel.preparePoolOperatorEncryptCipher(role) },
                    allowUnauthenticatedFallbackWhenNoDeviceLock = true,
                    onSuccess = { unlockedEncryptCipher, hardwareAuthEnabled ->
                        viewModel.createOrImportPoolOperatorWallet(
                            role = role,
                            rawMnemonic = phrase,
                            passphrase = passphrase.ifEmpty { null },
                            walletName = role.title,
                            backupVerified = true,
                            requireHardwareUserAuth = hardwareAuthEnabled,
                            unlockedEncryptCipher = unlockedEncryptCipher
                        ) { res ->
                            onDone(res)
                            if (res.isSuccess) {
                                importDialogRole = null
                            }
                        }
                    },
                    onError = { err ->
                        onDone(Result.failure<Unit>(IllegalStateException(err)))
                    }
                )
            },
            onDismiss = { importDialogRole = null }
        )
    }

    keysDialogRole?.let { role ->
        val prof = coldDecommState.profile
        if (prof != null) {
            val coldSnap = coldDecommState.snapshot
            val hasNonZeroBalance = coldSnap != null && (
                coldSnap.spendableMlAtoms > BigInteger.ZERO ||
                    coldSnap.unbondingLockedMlAtoms > BigInteger.ZERO ||
                    coldSnap.stakedMlAtoms > BigInteger.ZERO ||
                    coldSnap.dexLockedMlAtoms > BigInteger.ZERO
                )
            PoolOperatorKeysAndPhraseDialog(
                role = role,
                profile = prof,
                hasNonZeroBalance = hasNonZeroBalance,
                onRevealPhrase = { cb -> viewModel.revealPoolOperatorRecoveryPhrase(role, cb) },
                onMarkVerified = { viewModel.markPoolOperatorBackupVerified(role) },
                onWipeWallet = {
                    viewModel.wipePoolOperatorWallet(role)
                    keysDialogRole = null
                },
                onDismiss = { keysDialogRole = null },
                requiresHardwareCryptoObject = viewModel.requiresPoolOperatorCryptoObjectUnlock(role),
                onPrepareDecryptCipher = { viewModel.preparePoolOperatorDecryptCipher(role) },
                onRevealPhraseWithCipher = { unlockedCipher, cb ->
                    viewModel.revealPoolOperatorRecoveryPhrase(
                        role = role,
                        onResult = cb,
                        unlockedCipher = unlockedCipher
                    )
                },
                canUpgradeHardwareAuth = viewModel.canUpgradePoolOperatorToHardwareAuth(
                    role = role,
                    expectedAccountId = prof.accountId
                ),
                onPrepareEncryptCipher = { viewModel.preparePoolOperatorEncryptCipher(role) },
                onUpgradeToHardwareAuth = { unlockedEncryptCipher, cb ->
                    viewModel.upgradePoolOperatorToHardwareAuth(
                        role = role,
                        unlockedEncryptCipher = unlockedEncryptCipher,
                        expectedAccountId = prof.accountId
                    ) { res ->
                        cb(
                            res.map {
                                "Upgraded ${role.title} to hardware-bound biometric Keystore encryption."
                            }
                        )
                    }
                }
            )
        } else {
            keysDialogRole = null
        }
    }

    qrDialogState?.let { (role, address) ->
        PoolOperatorAddressQrDialog(
            role = role,
            address = address,
            onDismiss = { qrDialogState = null }
        )
    }

    sweepDialogRole?.let { role ->
        PoolOperatorSweepSendDialog(
            role = role,
            roleState = coldDecommState,
            defaultMainWalletAddress = mainWalletProfile?.primaryReceiveAddress.orEmpty(),
            hideBalances = hideBalances,
            onPrepareTransfer = { recipient, atoms, cb ->
                viewModel.preparePoolOperatorTransfer(role, recipient, atoms, cb)
            },
            onSignAndBroadcast = { plan, cb ->
                viewModel.signAndBroadcastPoolOperatorTransfer(role, plan, cb)
            },
            onDismiss = { sweepDialogRole = null },
            requiresHardwareCryptoObject = viewModel.requiresPoolOperatorCryptoObjectUnlock(role),
            onPrepareDecryptCipher = { viewModel.preparePoolOperatorDecryptCipher(role) },
            onSignAndBroadcastWithCipher = { plan, unlockedCipher, cb ->
                viewModel.signAndBroadcastPoolOperatorTransfer(
                    role = role,
                    plan = plan,
                    onResult = cb,
                    unlockedCipher = unlockedCipher
                )
            }
        )
    }

    if (showMigrateLegacyConfirm) {
        SimpleConfirmDialog(
            title = "IMPORT LEGACY POOL PAYOUTS WALLET?",
            body = "This will authenticate with biometrics/PIN and move your legacy isolated Pool Payouts recovery phrase (${payoutsDestState.legacyIsolatedPayoutsAddress.orEmpty()}) into a dedicated hardware-backed Main Wallet sub-account. Make sure you have an offline backup of its seed phrase before continuing.",
            confirmLabel = "Authenticate & Import",
            accentColor = WhaleGold,
            confirmContentColor = OnAccentWarning,
            confirmTestTag = "pool_operator_confirm_migrate_legacy_btn",
            onConfirm = {
                showMigrateLegacyConfirm = false
                if (isMigratingLegacyVault) return@SimpleConfirmDialog
                isMigratingLegacyVault = true
                val legacyRequiresHwDecrypt = viewModel.requiresPoolOperatorCryptoObjectUnlock(PoolOperatorWalletRole.PAYOUTS)
                val handleMigrateResult: (Result<com.example.wallet.NonCustodialVaultProfile>) -> Unit = { res ->
                    isMigratingLegacyVault = false
                    res.onSuccess { prof ->
                        Toast.makeText(
                            context,
                            "Imported ${prof.walletName} into Main Wallet",
                            Toast.LENGTH_LONG
                        ).show()
                    }.onFailure { err ->
                        Toast.makeText(
                            context,
                            err.message ?: "Legacy import failed",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                if (legacyRequiresHwDecrypt) {
                    InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                        context = context,
                        title = "Import Legacy Pool Payouts Wallet",
                        subtitle = "Authenticate to unlock your legacy Pool Payouts phrase",
                        requiresHardwareCryptoObject = true,
                        prepareDecryptCipher = {
                            viewModel.preparePoolOperatorDecryptCipher(PoolOperatorWalletRole.PAYOUTS)
                        },
                        onSuccess = { unlockedDecryptCipher ->
                            InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                                context = context,
                                title = "Protect Imported Pool Payouts Wallet",
                                subtitle = "Authenticate to preserve hardware-bound encryption in Main Wallet",
                                prepareEncryptCipher = { viewModel.prepareVaultEncryptCipher() },
                                allowUnauthenticatedFallbackWhenNoDeviceLock = false,
                                onSuccess = { unlockedEncryptCipher, hardwareAuthEnabled ->
                                    viewModel.migrateLegacyIsolatedPayoutsVaultToMainWallet(
                                        unlockedCipher = unlockedDecryptCipher,
                                        requireHardwareUserAuth = hardwareAuthEnabled,
                                        unlockedEncryptCipher = unlockedEncryptCipher,
                                        onResult = handleMigrateResult
                                    )
                                },
                                onError = { err ->
                                    isMigratingLegacyVault = false
                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                }
                            )
                        },
                        onError = { err ->
                            isMigratingLegacyVault = false
                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        }
                    )
                } else {
                    InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                        context = context,
                        title = "Import Legacy Pool Payouts Wallet",
                        subtitle = "Move your legacy Pool Payouts phrase into hardware-protected Main Wallet",
                        prepareEncryptCipher = { viewModel.prepareVaultEncryptCipher() },
                        allowUnauthenticatedFallbackWhenNoDeviceLock = true,
                        onSuccess = { unlockedEncryptCipher, hardwareAuthEnabled ->
                            viewModel.migrateLegacyIsolatedPayoutsVaultToMainWallet(
                                requireHardwareUserAuth = hardwareAuthEnabled,
                                unlockedEncryptCipher = unlockedEncryptCipher,
                                onResult = handleMigrateResult
                            )
                        },
                        onError = { err ->
                            isMigratingLegacyVault = false
                            Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            },
            onDismiss = { showMigrateLegacyConfirm = false }
        )
    }
}

@Composable
private fun PoolOperatorCompanionNoticeCard() {
    val spacing = currentCardSpacing()
    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("pool_operator_companion_notice_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = NeonCyan,
                    modifier = Modifier.size(19.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "DEDICATED ML-POOLOPS OPERATOR SUITE",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "FOR ML-POOLOPS DESKTOP OPERATORS",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp
                    )
                }
            }
            Text(
                text = "This section is for pool operators managing Mintlayer staking pools with the ML-PoolOps PC companion. Harvested rewards sweep directly into your Main Wallet (zero double-sweep fees), while your 40,000+ ML pool pledges stay protected by an isolated Cold Decommission Vault that signs decommission requests right here. Standard delegators can stake directly from Delegate & Pools without ML-PoolOps.",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun PoolOperatorSeparationOverviewCard(
    mainWalletConfigured: Boolean,
    payoutsConfigured: Boolean,
    coldDecommConfigured: Boolean
) {
    val spacing = currentCardSpacing()
    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("pool_operator_separation_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = WhaleGold,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CLEAN 2-TIER MOBILE + PC CUSTODY",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.5.sp
                    )
                    Text(
                        text = "PC wallet-rpc-daemon signs blocks; rewards land directly in your Main Wallet; Cold Decommission Vault stays strictly isolated.",
                        color = TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RoleSummaryRow(
                    step = "1",
                    title = "Main Wallet (Direct Pool Payouts)",
                    location = "ML-PoolOps → Main Wallet Deposit Address",
                    ready = payoutsConfigured || mainWalletConfigured,
                    accent = NeonCyan
                )
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.45f))
                RoleSummaryRow(
                    step = "2",
                    title = "Cold Decommission Vault (Isolated)",
                    location = "ML-PoolOps → Cold Decommission Address",
                    ready = coldDecommConfigured,
                    accent = WhaleGold
                )
            }
        }
    }
}

@Composable
private fun RoleSummaryRow(
    step: String,
    title: String,
    location: String,
    ready: Boolean,
    accent: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
            ) {
                Text(
                    text = step,
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp
                )
            }
            Column {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Text(
                    text = location,
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }
        Text(
            text = if (ready) "READY" else "NOT SET",
            color = if (ready) MintlayerGreen else TextMuted,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.5.sp
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamlinedPoolPayoutsMainWalletCard(
    state: PoolPayoutsDestinationUiState,
    hideBalances: Boolean,
    isMigratingLegacyVault: Boolean = false,
    onSelectAccount: (String) -> Unit,
    onRefresh: () -> Unit,
    onCreateDedicatedAccount: () -> Unit,
    onOpenMainWalletTab: () -> Unit,
    onShowQr: (String) -> Unit,
    onMigrateLegacyVault: () -> Unit
) {
    val context = LocalContext.current
    val spacing = currentCardSpacing()
    val selected = state.selectedAccount
    val snapshot = state.snapshot

    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(
            1.dp,
            if (selected != null) NeonCyan.copy(alpha = 0.55f) else BorderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("pool_operator_payouts_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalanceWallet,
                            contentDescription = null,
                            tint = NeonCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "POOL PAYOUTS (MAIN WALLET)",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.5.sp,
                            softWrap = true
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(MintlayerGreen.copy(alpha = 0.16f))
                                .border(1.dp, MintlayerGreen.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "DIRECT PAYOUTS • ZERO EXTRA SWEEP FEE",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                if (selected != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, NeonCyan.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                            .clickable(enabled = !state.isSyncing) { onRefresh() }
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(
                                color = NeonCyan,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Sync Pool Payouts Account",
                                tint = NeonCyan,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = "Harvested staking rewards from ML-PoolOps go straight into your Main Wallet — no intermediate wallet or second sweep transaction needed. Use your primary account or add a dedicated \"Pool Payouts\" account inside Main Wallet.",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            // Safe 1-tap migration banner ONLY if an existing user previously created the old isolated Pool Payouts vault
            if (state.hasLegacyIsolatedPayoutsVault && !state.legacyIsolatedPayoutsAddress.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(WhaleGold.copy(alpha = 0.12f))
                        .border(1.dp, WhaleGold.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "LEGACY ISOLATED POOL PAYOUTS WALLET DETECTED",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Address: ${state.legacyIsolatedPayoutsAddress}",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp,
                        softWrap = true
                    )
                    Button(
                        enabled = !isMigratingLegacyVault,
                        onClick = onMigrateLegacyVault,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WhaleGold,
                            contentColor = OnAccentWarning
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("pool_operator_migrate_legacy_payouts_btn")
                    ) {
                        if (isMigratingLegacyVault) {
                            CircularProgressIndicator(
                                color = OnAccentWarning,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "IMPORTING LEGACY VAULT…",
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp
                            )
                        } else {
                            Text(
                                text = "IMPORT INTO MAIN WALLET",
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            if (selected == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenMainWalletTab,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = OnAccentPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 42.dp)
                    ) {
                        Text(
                            text = "OPEN WALLET TAB",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.5.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onCreateDedicatedAccount,
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f)),
                        modifier = Modifier.defaultMinSize(minHeight = 42.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "NEW ACCOUNT",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
            } else {
                // Multi-account picker chips when user has multiple Main Wallet accounts
                if (state.availableAccounts.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.availableAccounts.forEach { acc ->
                            val isSelected = acc.accountId == selected.accountId
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) NeonCyan.copy(alpha = 0.2f) else ObsidianBackground)
                                    .border(
                                        1.dp,
                                        if (isSelected) NeonCyan else BorderSubtle,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .clickable { onSelectAccount(acc.accountId) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = acc.walletName,
                                    color = if (isSelected) NeonCyan else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Medium,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }
                }

                // Public mtc1... Address & PoolOps Paste Guidance
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, NeonCyan.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "PASTE INTO ML-POOLOPS → MAIN WALLET DEPOSIT ADDRESS (${selected.walletName.uppercase(Locale.US)})",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = selected.primaryReceiveAddress,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val copied = copyPlainTextToClipboardSafe(
                                    context,
                                    "Main Wallet Pool Payouts",
                                    selected.primaryReceiveAddress
                                )
                                Toast.makeText(
                                    context,
                                    if (copied) "Copied Main Wallet payout address for ML-PoolOps" else "Unable to copy payout address",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 38.dp)
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "COPY ADDRESS",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onShowQr(selected.primaryReceiveAddress) },
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.defaultMinSize(minHeight = 38.dp)
                        ) {
                            Icon(
                                Icons.Default.QrCode2,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "QR",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Live Balance + Dedicated Sub-Account Action
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                            .padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "SPENDABLE BALANCE",
                            color = TextMuted,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                        Text(
                            text = if (hideBalances) {
                                "•••••• ML"
                            } else if (snapshot != null) {
                                "${String.format(Locale.US, "%,.4f", snapshot.spendableMl)} ML"
                            } else {
                                "Tap Sync…"
                            },
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onCreateDedicatedAccount,
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f)),
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "SUB-ACCOUNT",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp
                        )
                    }
                }

                state.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PoolOperatorRoleWalletCard(
    state: PoolOperatorRoleWalletUiState,
    accentColor: Color,
    roleDescription: String,
    sweepButtonLabel: String,
    hideBalances: Boolean,
    cardTestTag: String,
    onCreateWallet: () -> Unit,
    onImportWallet: () -> Unit,
    onRefresh: () -> Unit,
    onShowQr: (String) -> Unit,
    onOpenKeys: () -> Unit,
    onOpenSweep: () -> Unit,
    onOpenColdSign: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val spacing = currentCardSpacing()
    val profile = state.profile
    val snapshot = state.snapshot

    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(
            1.dp,
            if (profile != null) accentColor.copy(alpha = 0.55f) else BorderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag(cardTestTag)
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (state.role == PoolOperatorWalletRole.COLD_DECOMMISSION) {
                                Icons.Default.Lock
                            } else {
                                Icons.Default.AccountBalanceWallet
                            },
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.role.title.uppercase(Locale.US),
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.5.sp,
                            softWrap = true
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(accentColor.copy(alpha = 0.16f))
                                .border(1.dp, accentColor.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = state.role.shortBadge,
                                color = accentColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp
                            )
                        }
                        if (profile != null) {
                            val verifiedColor = if (profile.backupVerified) MintlayerGreen else WhaleGold
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(verifiedColor.copy(alpha = 0.16f))
                                    .border(1.dp, verifiedColor.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (profile.backupVerified) "BACKUP VERIFIED" else "VERIFY BACKUP",
                                    color = verifiedColor,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp
                                )
                            }
                        }
                    }
                }

                if (profile != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(7.dp))
                            .clickable(enabled = !state.isSyncing) { onRefresh() }
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(
                                color = accentColor,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Sync ${state.role.title}",
                                tint = accentColor,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = roleDescription,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            if (profile == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onCreateWallet,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = OnAccentPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("${cardTestTag}_create_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "CREATE WALLET",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.5.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onImportWallet,
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("${cardTestTag}_import_btn")
                    ) {
                        Text(
                            text = "IMPORT",
                            color = accentColor,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        )
                    }
                }
            } else {
                // Public mtc1... Address & PoolOps Paste Guidance
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "PASTE INTO ${state.role.poolOpsFieldLabel.uppercase(Locale.US)}",
                        color = accentColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = profile.primaryReceiveAddress,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val copied = copyPlainTextToClipboardSafe(
                                    context,
                                    state.role.title,
                                    profile.primaryReceiveAddress
                                )
                                Toast.makeText(
                                    context,
                                    if (copied) "Copied ${state.role.title} address for ML-PoolOps" else "Unable to copy address",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 38.dp)
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "COPY ADDRESS",
                                color = accentColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onShowQr(profile.primaryReceiveAddress) },
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.defaultMinSize(minHeight = 38.dp)
                        ) {
                            Icon(
                                Icons.Default.QrCode2,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "QR",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Live Balance Strip
                val spendableAtoms = snapshot?.spendableMlAtoms ?: BigInteger.ZERO
                val lockedAtoms = snapshot?.unbondingLockedMlAtoms ?: BigInteger.ZERO
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                            .padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "SPENDABLE BALANCE",
                            color = TextMuted,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        )
                        Text(
                            text = if (hideBalances) {
                                "•••••• ML"
                            } else if (snapshot != null) {
                                "${String.format(Locale.US, "%,.4f", snapshot.spendableMl)} ML"
                            } else {
                                "Syncing…"
                            },
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                    }
                    if (lockedAtoms > BigInteger.ZERO) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ObsidianBackground)
                                .border(1.dp, WhaleGold.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(9.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "UNBONDING LOCKED",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                            Text(
                                text = if (hideBalances) {
                                    "•••••• ML"
                                } else {
                                    "${String.format(Locale.US, "%,.2f", snapshot?.unbondingLockedMl ?: 0.0)} ML"
                                },
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                // Unbonding lock countdowns (relevant especially for Cold Decommission pledges)
                val locks = snapshot?.unbondingLocks.orEmpty()
                if (locks.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, WhaleGold.copy(alpha = 0.35f), RoundedCornerShape(7.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        locks.take(3).forEach { lock ->
                            Text(
                                text = "Locked ${if (hideBalances) "•••• ML" else "${String.format(Locale.US, "%,.2f", lock.amountMl)} ML"} • ${lock.countdownLabel()}",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Role-Isolated Actions: Cold Decommission Sign + Send Matured + Keys & Phrase
                if (onOpenColdSign != null) {
                    Button(
                        onClick = onOpenColdSign,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WhaleGold,
                            contentColor = OnAccentWarning
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 42.dp)
                            .testTag("${cardTestTag}_sign_decomm_btn")
                    ) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "SIGN DECOMMISSION REQUEST (HEX / QR)",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenSweep,
                        enabled = spendableAtoms > BigInteger.ZERO,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MintlayerGreen,
                            contentColor = OnAccentPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 40.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = sweepButtonLabel,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 10.5.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenKeys,
                        border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .testTag("${cardTestTag}_keys_btn")
                    ) {
                        Icon(
                            Icons.Default.Key,
                            contentDescription = null,
                            tint = WhaleGold,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "KEYS & PHRASE",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp
                        )
                    }
                }

                state.statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 10.5.sp
                    )
                }
            }
        }
    }
}

@Composable
internal fun CreatePoolOperatorWalletDialog(
    role: PoolOperatorWalletRole,
    isMainWalletSubAccount: Boolean = false,
    generateMnemonic: (Int) -> String,
    onConfirmSave: (String, Boolean, (Result<*>) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val accent = if (role == PoolOperatorWalletRole.COLD_DECOMMISSION) WhaleGold else NeonCyan
    val defaultWords = if (role == PoolOperatorWalletRole.COLD_DECOMMISSION) 24 else 12
    var wordCount by remember(role) { mutableIntStateOf(defaultWords) }
    var phrase by remember(role, wordCount) { mutableStateOf(generateMnemonic(wordCount)) }
    val words = remember(phrase) { phrase.split(" ").filter { it.isNotBlank() } }
    var acknowledgedOffline by remember(role, phrase) { mutableStateOf(false) }
    var verifyWord1Input by remember(role, phrase) { mutableStateOf("") }
    var verifyWord2Input by remember(role, phrase) { mutableStateOf("") }
    val verifyIndex1 = remember(words) { if (words.size >= 12) 2 else 0 }
    val verifyIndex2 = remember(words) { if (words.size >= 12) words.size - 2 else 0 }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pendingWordCountSwitch by remember { mutableStateOf<Int?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var seedCopied by remember(role, phrase) { mutableStateOf(false) }
    // Brief grace window after explicit "Copy Seed Phrase" so the operator can switch to a
    // password manager to paste the phrase and return to complete verification without losing it.
    var copyBackupGraceUntilMs by remember(role, phrase) { mutableLongStateOf(0L) }

    LaunchedEffect(seedCopied) {
        if (seedCopied) {
            delay(DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS)
            seedCopied = false
        }
    }

    // P0-11: Protect Cold Decommission / Pool Operator recovery phrases from background leaks.
    // Guard against wiping during active biometric/PIN keystore auth or the brief 60s paste-to-vault grace window.
    ClearSecretsOnBackgroundEffect {
        val inCopyGrace = SystemClock.elapsedRealtime() <= copyBackupGraceUntilMs
        if (!isSaving && !InAppAuthPromptGuard.isPromptActive() && !inCopyGrace) {
            phrase = ""
            verifyWord1Input = ""
            verifyWord2Input = ""
            onDismiss()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            phrase = ""
            verifyWord1Input = ""
            verifyWord2Input = ""
        }
    }

    val expectedWord1 = words.getOrNull(verifyIndex1).orEmpty()
    val expectedWord2 = words.getOrNull(verifyIndex2).orEmpty()
    val word1Passed = expectedWord1.isNotEmpty() && verifyWord1Input.trim().equals(expectedWord1, ignoreCase = true)
    val word2Passed = expectedWord2.isNotEmpty() && verifyWord2Input.trim().equals(expectedWord2, ignoreCase = true)
    val spotCheckPassed = word1Passed && word2Passed

    val requestSafeDismiss: () -> Unit = {
        if (!isSaving) {
            if (words.isNotEmpty()) {
                showDiscardConfirm = true
            } else {
                onDismiss()
            }
        }
    }

    val debouncedSave = rememberDebouncedAction {
        if (isSaving || !acknowledgedOffline || !spotCheckPassed || words.size < 12) return@rememberDebouncedAction
        isSaving = true
        errorMsg = null
        onConfirmSave(phrase, spotCheckPassed) { res ->
            isSaving = false
            res.onFailure { e ->
                errorMsg = e.message ?: "Failed to create wallet."
            }
        }
    }

    AlertDialog(
        onDismissRequest = requestSafeDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !isSaving && words.isEmpty(),
            dismissOnClickOutside = false
        ),
        containerColor = SurfaceDark,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "CREATE ${role.title.uppercase(Locale.US)}",
                    color = if (role == PoolOperatorWalletRole.COLD_DECOMMISSION) WhaleGold else NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp
                )
                Text(
                    text = if (isMainWalletSubAccount) {
                        "Added as a dedicated sub-account in your Main Wallet — kept separate from Cold Decommission."
                    } else {
                        "Isolated exclusively in Pool Operator — never mixed with your Main Wallet."
                    },
                    color = TextSecondary,
                    fontSize = 11.5.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(12 to "12 Words", 24 to "24 Words").forEach { (count, label) ->
                        val selected = wordCount == count
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (selected) NeonCyan else ObsidianBackground)
                                .border(1.dp, if (selected) NeonCyan else BorderSubtle, RoundedCornerShape(7.dp))
                                .clickable(enabled = !isSaving) {
                                    if (wordCount != count) {
                                        pendingWordCountSwitch = count
                                    }
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (selected) OnAccentPrimary else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }

                Text(
                    text = if (isMainWalletSubAccount) {
                        "Write down these $wordCount words offline and label them \"${role.title}\". They are stored encrypted in your Main Wallet Keystore."
                    } else {
                        "Write down these $wordCount words offline and label them \"${role.title}\". They are stored ONLY inside Pool Operator's encrypted Keystore."
                    },
                    color = WhaleGold,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
                Text(
                    text = "Screen-capture notice: screen recording/mirroring protection is off for Windows Phone Link convenience — pause screen sharing or recording while viewing these words.",
                    color = FieryRed.copy(alpha = 0.9f),
                    fontSize = 10.5.sp,
                    lineHeight = 14.5.sp
                )

                // Numbered 2-column recovery word grid
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    words.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pair.forEachIndexed { colIdx, w ->
                                val num = rowIdx * 2 + colIdx + 1
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(SurfaceElevated)
                                        .padding(horizontal = 7.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "${String.format(Locale.US, "%02d", num)}.",
                                        color = TextMuted,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = w,
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // Copy seed phrase securely (EXTRA_IS_SENSITIVE + 45s auto-clear)
                OutlinedButton(
                    enabled = !isSaving && words.size >= 12,
                    onClick = {
                        val copied = copySensitiveToClipboardSafe(
                            context = context,
                            label = "${role.title} Recovery Phrase",
                            secret = phrase,
                            autoClearMs = DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
                        )
                        if (copied) {
                            seedCopied = true
                            copyBackupGraceUntilMs = SystemClock.elapsedRealtime() + 60_000L
                            Toast.makeText(
                                context,
                                "Seed phrase copied (marked sensitive · auto-clears in 45s)",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                "Unable to copy seed phrase to clipboard",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    border = BorderStroke(1.dp, (if (seedCopied) MintlayerGreen else accent).copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_pool_operator_copy_seed_btn")
                ) {
                    Icon(
                        imageVector = if (seedCopied) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                        contentDescription = null,
                        tint = if (seedCopied) MintlayerGreen else accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (seedCopied) "COPIED · AUTO-CLEARS IN 45s" else "COPY SEED PHRASE (AUTO-CLEARS 45s)",
                        color = if (seedCopied) MintlayerGreen else accent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }

                Text(
                    text = "BACKUP VERIFICATION (REQUIRED): Enter Word #${verifyIndex1 + 1} and Word #${verifyIndex2 + 1} from your saved copy.",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = verifyWord1Input,
                        onValueChange = {
                            verifyWord1Input = it
                            errorMsg = null
                        },
                        enabled = !isSaving,
                        label = { Text("Word #${verifyIndex1 + 1}") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password
                        ),
                        colors = operatorFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("create_pool_operator_verify_word1")
                    )
                    OutlinedTextField(
                        value = verifyWord2Input,
                        onValueChange = {
                            verifyWord2Input = it
                            errorMsg = null
                        },
                        enabled = !isSaving,
                        label = { Text("Word #${verifyIndex2 + 1}") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password
                        ),
                        colors = operatorFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("create_pool_operator_verify_word2")
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isSaving) { acknowledgedOffline = !acknowledgedOffline }
                ) {
                    Checkbox(
                        checked = acknowledgedOffline,
                        onCheckedChange = { if (!isSaving) acknowledgedOffline = it },
                        enabled = !isSaving,
                        colors = CheckboxDefaults.colors(
                            checkedColor = MintlayerGreen,
                            checkmarkColor = OnAccentSecondary
                        ),
                        modifier = Modifier.testTag("create_pool_operator_ack_checkbox")
                    )
                    Text(
                        text = "I backed up this ${role.title} recovery phrase safely.",
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                }

                errorMsg?.let { err ->
                    Text(text = err, color = FieryRed, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = debouncedSave,
                enabled = !isSaving && acknowledgedOffline && spotCheckPassed && words.size >= 12,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MintlayerGreen,
                    contentColor = OnAccentSecondary
                ),
                modifier = Modifier.testTag("create_pool_operator_save_btn")
            ) {
                Text(if (isSaving) "Creating…" else "Save ${role.title}", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = requestSafeDismiss, enabled = !isSaving) {
                Text("Cancel", color = TextMuted)
            }
        }
    )

    pendingWordCountSwitch?.let { nextCount ->
        SimpleConfirmDialog(
            title = "SWITCH TO $nextCount WORDS?",
            body = "Switching to $nextCount words will generate a brand-new ${role.title} recovery phrase and permanently discard the current $wordCount words.",
            confirmLabel = "Switch & Regenerate",
            accentColor = WhaleGold,
            confirmContentColor = OnAccentWarning,
            confirmTestTag = "create_pool_operator_confirm_switch_words_btn",
            onConfirm = {
                wordCount = nextCount
                errorMsg = null
                pendingWordCountSwitch = null
            },
            onDismiss = { pendingWordCountSwitch = null }
        )
    }

    if (showDiscardConfirm) {
        SimpleConfirmDialog(
            title = "DISCARD UNSAVED RECOVERY PHRASE?",
            body = "You have not saved this ${role.title} wallet yet. Closing now permanently discards these $wordCount words.",
            confirmLabel = "Discard & Close",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "create_pool_operator_confirm_discard_btn",
            onConfirm = {
                showDiscardConfirm = false
                phrase = ""
                verifyWord1Input = ""
                verifyWord2Input = ""
                onDismiss()
            },
            onDismiss = { showDiscardConfirm = false }
        )
    }
}

@Composable
private fun ImportPoolOperatorWalletDialog(
    role: PoolOperatorWalletRole,
    onConfirmImport: (String, String, (Result<*>) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var mnemonicInput by remember(role) { mutableStateOf("") }
    var passphraseInput by remember(role) { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val validation = remember(mnemonicInput) {
        if (mnemonicInput.isBlank()) null else Bip39MnemonicEngine.validateMnemonic(mnemonicInput)
    }

    // P0-11: Clear imported Cold Decommission / Pool Operator mnemonic & passphrase inputs on background.
    ClearSecretsOnBackgroundEffect {
        if (!isImporting && !InAppAuthPromptGuard.isPromptActive()) {
            mnemonicInput = ""
            passphraseInput = ""
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            mnemonicInput = ""
            passphraseInput = ""
        }
    }

    val requestSafeDismiss: () -> Unit = {
        if (!isImporting) {
            if (mnemonicInput.isNotBlank() || passphraseInput.isNotBlank()) {
                showDiscardConfirm = true
            } else {
                onDismiss()
            }
        }
    }

    val debouncedImport = rememberDebouncedAction {
        if (isImporting || validation?.isValid != true) return@rememberDebouncedAction
        isImporting = true
        errorMsg = null
        onConfirmImport(validation.normalizedPhrase, passphraseInput) { res ->
            isImporting = false
            res.onSuccess {
                Toast.makeText(context, "Imported ${role.title}", Toast.LENGTH_SHORT).show()
            }.onFailure { e ->
                errorMsg = e.message ?: "Import failed."
            }
        }
    }

    AlertDialog(
        onDismissRequest = requestSafeDismiss,
        properties = DialogProperties(
            dismissOnBackPress = !isImporting && mnemonicInput.isBlank() && passphraseInput.isBlank(),
            dismissOnClickOutside = false
        ),
        containerColor = SurfaceDark,
        title = {
            Text(
                text = "IMPORT ${role.title.uppercase(Locale.US)}",
                color = if (role == PoolOperatorWalletRole.COLD_DECOMMISSION) WhaleGold else NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 14.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Import an existing 12- or 24-word BIP-39 phrase dedicated to ${role.title}. Must be different from your Main Wallet and the other Pool Operator role.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                Text(
                    text = "Screen-capture notice: screen recording/mirroring protection is off for Windows Phone Link convenience — pause screen sharing or recording while entering your phrase.",
                    color = FieryRed.copy(alpha = 0.9f),
                    fontSize = 10.5.sp,
                    lineHeight = 14.5.sp
                )
                OutlinedTextField(
                    value = mnemonicInput,
                    onValueChange = {
                        mnemonicInput = it
                        errorMsg = null
                    },
                    enabled = !isImporting,
                    label = { Text("12 or 24 BIP-39 Recovery Words") },
                    minLines = 3,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password
                    ),
                    colors = operatorFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_pool_operator_mnemonic_input")
                )
                validation?.let { v ->
                    Text(
                        text = if (v.isValid) {
                            "✓ Valid ${v.wordCount}-word BIP-39 phrase checksum verified"
                        } else {
                            v.errorMessage.ifBlank { "Invalid BIP-39 phrase (${v.wordCount} words entered)" }
                        },
                        color = if (v.isValid) MintlayerGreen else WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier.testTag("import_pool_operator_validation_status")
                    )
                }
                OutlinedTextField(
                    value = passphraseInput,
                    onValueChange = { passphraseInput = it },
                    enabled = !isImporting,
                    label = { Text("Optional BIP-39 Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password
                    ),
                    colors = operatorFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                errorMsg?.let { err ->
                    Text(text = err, color = FieryRed, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = debouncedImport,
                enabled = !isImporting && validation?.isValid == true,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MintlayerGreen,
                    contentColor = OnAccentSecondary
                ),
                modifier = Modifier.testTag("import_pool_operator_confirm_btn")
            ) {
                Text(if (isImporting) "Importing…" else "Import Wallet", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = requestSafeDismiss, enabled = !isImporting) {
                Text("Cancel", color = TextMuted)
            }
        }
    )

    if (showDiscardConfirm) {
        SimpleConfirmDialog(
            title = "CLEAR ENTERED RECOVERY PHRASE?",
            body = "You have entered a recovery phrase that has not been imported yet. Closing now clears the input field.",
            confirmLabel = "Clear & Close",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "import_pool_operator_confirm_discard_btn",
            onConfirm = {
                showDiscardConfirm = false
                mnemonicInput = ""
                passphraseInput = ""
                onDismiss()
            },
            onDismiss = { showDiscardConfirm = false }
        )
    }
}

@Composable
internal fun PoolOperatorKeysAndPhraseDialog(
    role: PoolOperatorWalletRole,
    profile: com.example.wallet.NonCustodialVaultProfile,
    hasNonZeroBalance: Boolean = false,
    onRevealPhrase: ((Result<String>) -> Unit) -> Unit,
    onMarkVerified: () -> Unit,
    onWipeWallet: () -> Unit,
    onDismiss: () -> Unit,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onRevealPhraseWithCipher: ((Cipher?, (Result<String>) -> Unit) -> Unit)? = null,
    canUpgradeHardwareAuth: Boolean = false,
    onPrepareEncryptCipher: (() -> Result<Cipher>)? = null,
    onUpgradeToHardwareAuth: ((Cipher, (Result<String>) -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val accent = if (role == PoolOperatorWalletRole.COLD_DECOMMISSION) WhaleGold else NeonCyan
    var revealedPhrase by remember(role) { mutableStateOf<String?>(null) }
    var spotInput by remember(role) { mutableStateOf("") }
    var confirmRemove by remember(role) { mutableStateOf(false) }
    var isRevealing by remember(role) { mutableStateOf(false) }
    var isWiping by remember(role) { mutableStateOf(false) }
    var isUpgradingHw by remember(role) { mutableStateOf(false) }
    var hwUpgradedLocally by remember(role, profile.accountId) { mutableStateOf(false) }
    var hwUpgradeStatus by remember(role, profile.accountId) { mutableStateOf<String?>(null) }
    var statusErr by remember(role) { mutableStateOf<String?>(null) }
    var wipeErr by remember(role) { mutableStateOf<String?>(null) }
    var revealedSeedCopied by remember(role, revealedPhrase) { mutableStateOf(false) }
    val anyAuthBusy = isRevealing || isWiping || isUpgradingHw

    LaunchedEffect(revealedSeedCopied) {
        if (revealedSeedCopied) {
            delay(DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS)
            revealedSeedCopied = false
        }
    }

    val revealedWords = remember(revealedPhrase) {
        revealedPhrase?.split(" ")?.filter { it.isNotBlank() }.orEmpty()
    }
    val checkIdx = remember(revealedWords) { if (revealedWords.size >= 4) revealedWords.size - 1 else 0 }

    // Auto-hide revealed phrase after 60 seconds to prevent shoulder-surfing exposure.
    LaunchedEffect(revealedPhrase) {
        if (revealedPhrase != null) {
            delay(60_000L)
            revealedPhrase = null
            spotInput = ""
        }
    }

    // P0-11: Protect Cold Decommission phrase reveal against background leaks.
    ClearSecretsOnBackgroundEffect {
        if (!InAppAuthPromptGuard.isPromptActive()) {
            revealedPhrase = null
            spotInput = ""
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            revealedPhrase = null
            spotInput = ""
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!anyAuthBusy) {
                revealedPhrase = null
                spotInput = ""
                onDismiss()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !anyAuthBusy,
            dismissOnClickOutside = !anyAuthBusy
        ),
        containerColor = SurfaceDark,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${role.title.uppercase(Locale.US)} — KEYS",
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp
                )
                Text(
                    text = "Isolated hardware-backed Keystore slot (separate from Main Wallet)",
                    color = TextSecondary,
                    fontSize = 11.5.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "ROLE ADDRESS (${profile.wordCount}-WORD BIP-39)",
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = profile.primaryReceiveAddress,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "PoolOps Field: ${role.poolOpsFieldLabel}",
                        color = accent,
                        fontSize = 11.sp
                    )
                }

                if (revealedPhrase == null) {
                    HoldToConfirmButton(
                        text = "HOLD TO REVEAL RECOVERY PHRASE",
                        holdingText = "KEEP HOLDING TO REVEAL…",
                        busyText = "AUTHENTICATING…",
                        holdDurationMs = AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS,
                        enabled = !isRevealing && !isWiping,
                        isBusy = isRevealing,
                        containerColor = accent,
                        contentColor = OnAccentPrimary,
                        leadingIcon = Icons.Default.Visibility,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pool_operator_reveal_phrase_btn"),
                        onConfirmed = {
                            if (isRevealing) return@HoldToConfirmButton
                            isRevealing = true
                            statusErr = null
                            InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                context = context,
                                title = "Reveal ${role.title} Phrase",
                                subtitle = "Authenticate to view your isolated ${role.title} recovery words",
                                requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                prepareDecryptCipher = {
                                    onPrepareDecryptCipher?.invoke()
                                        ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                },
                                onSuccess = { unlockedCipher ->
                                    val handleResult: (Result<String>) -> Unit = { res ->
                                        isRevealing = false
                                        res.onSuccess { phrase ->
                                            revealedPhrase = phrase
                                        }.onFailure { e ->
                                            statusErr = e.message ?: "Unable to decrypt recovery phrase."
                                        }
                                    }
                                    if (onRevealPhraseWithCipher != null) {
                                        onRevealPhraseWithCipher(unlockedCipher, handleResult)
                                    } else {
                                        onRevealPhrase(handleResult)
                                    }
                                },
                                onError = { err ->
                                    isRevealing = false
                                    statusErr = err
                                }
                            )
                        }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${role.shortBadge} PHRASE (AUTO-HIDES 60s)",
                                color = accent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 10.sp
                            )
                            TextButton(onClick = { revealedPhrase = null; spotInput = "" }) {
                                Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Hide", color = TextMuted, fontSize = 11.sp)
                            }
                        }
                        Text(
                            text = "Screen-capture notice: mirroring/recording protection is off for Phone Link convenience — pause screen sharing or recording while visible.",
                            color = FieryRed.copy(alpha = 0.9f),
                            fontSize = 10.sp,
                            lineHeight = 13.5.sp
                        )
                        revealedWords.chunked(2).forEachIndexed { rowIdx, pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                pair.forEachIndexed { colIdx, w ->
                                    val num = rowIdx * 2 + colIdx + 1
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(SurfaceElevated)
                                            .padding(horizontal = 7.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${String.format(Locale.US, "%02d", num)}.",
                                            color = TextMuted,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 10.5.sp
                                        )
                                        Text(
                                            text = w,
                                            color = TextPrimary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            enabled = revealedWords.size >= 12,
                            onClick = {
                                val phraseToCopy = revealedPhrase.orEmpty()
                                val copied = copySensitiveToClipboardSafe(
                                    context = context,
                                    label = "${role.title} Recovery Phrase",
                                    secret = phraseToCopy,
                                    autoClearMs = DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
                                )
                                if (copied) {
                                    revealedSeedCopied = true
                                    Toast.makeText(
                                        context,
                                        "Seed phrase copied (marked sensitive · auto-clears in 45s)",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            border = BorderStroke(
                                1.dp,
                                (if (revealedSeedCopied) MintlayerGreen else accent).copy(alpha = 0.65f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .testTag("pool_operator_keys_copy_seed_btn")
                        ) {
                            Icon(
                                imageVector = if (revealedSeedCopied) Icons.Default.CheckCircle else Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = if (revealedSeedCopied) MintlayerGreen else accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (revealedSeedCopied) "COPIED · AUTO-CLEARS IN 45s" else "COPY SEED PHRASE (AUTO-CLEARS 45s)",
                                color = if (revealedSeedCopied) MintlayerGreen else accent,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp
                            )
                        }
                    }

                    if (!profile.backupVerified && revealedWords.isNotEmpty()) {
                        OutlinedTextField(
                            value = spotInput,
                            onValueChange = { spotInput = it },
                            label = { Text("Enter Word #${checkIdx + 1} to Verify Backup") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Password
                            ),
                            colors = operatorFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (spotInput.trim().equals(revealedWords[checkIdx], ignoreCase = true)) {
                                    onMarkVerified()
                                    Toast.makeText(context, "${role.title} backup verified", Toast.LENGTH_SHORT).show()
                                } else {
                                    statusErr = "Word #${checkIdx + 1} did not match. Check your written backup."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintlayerGreen,
                                contentColor = OnAccentPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("MARK BACKUP VERIFIED", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        }
                    }
                }

                if (canUpgradeHardwareAuth && !hwUpgradedLocally && onPrepareEncryptCipher != null && onUpgradeToHardwareAuth != null) {
                    Surface(
                        color = MintlayerGreen.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pool_operator_upgrade_hw_auth_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "HARDWARE KEYSTORE UPGRADE AVAILABLE",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.sp
                            )
                            Text(
                                text = "This ${role.title} was created before a device screen lock was configured. Re-encrypt it now under a per-use hardware biometric/PIN Keystore key.",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                            Button(
                                enabled = !anyAuthBusy,
                                onClick = {
                                    if (anyAuthBusy) return@Button
                                    isUpgradingHw = true
                                    hwUpgradeStatus = null
                                    InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                                        context = context,
                                        title = "Upgrade ${role.title} to Hardware Keystore",
                                        subtitle = "Authenticate to bind ${role.title} to hardware-enforced biometrics/PIN",
                                        prepareEncryptCipher = onPrepareEncryptCipher,
                                        allowUnauthenticatedFallbackWhenNoDeviceLock = false,
                                        onSuccess = { unlockedEncryptCipher, _ ->
                                            if (unlockedEncryptCipher == null) {
                                                isUpgradingHw = false
                                                hwUpgradeStatus = "Hardware encryption cipher was unavailable."
                                                return@authenticateForVaultEncryptGuarded
                                            }
                                            onUpgradeToHardwareAuth(unlockedEncryptCipher) { res ->
                                                isUpgradingHw = false
                                                res.onSuccess { msg ->
                                                    hwUpgradedLocally = true
                                                    hwUpgradeStatus = msg
                                                }.onFailure { err ->
                                                    hwUpgradeStatus = err.message ?: "Hardware Keystore upgrade failed."
                                                }
                                            }
                                        },
                                        onError = { err ->
                                            isUpgradingHw = false
                                            hwUpgradeStatus = err
                                        }
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MintlayerGreen,
                                    contentColor = OnAccentPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pool_operator_upgrade_hw_auth_btn")
                            ) {
                                Text(
                                    text = if (isUpgradingHw) "UPGRADING KEYSTORE…" else "UPGRADE TO HARDWARE BIOMETRIC KEY",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
                hwUpgradeStatus?.let { status ->
                    Text(
                        text = status,
                        color = if (hwUpgradedLocally) MintlayerGreen else FieryRed,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.sp
                    )
                }

                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))

                OutlinedButton(
                    enabled = !anyAuthBusy,
                    onClick = {
                        wipeErr = null
                        confirmRemove = true
                    },
                    border = BorderStroke(1.dp, FieryRed.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pool_operator_remove_vault_btn")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = FieryRed, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("REMOVE ${role.title.uppercase(Locale.US)}", color = FieryRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }

                statusErr?.let { err ->
                    Text(text = err, color = FieryRed, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isRevealing && !isWiping,
                onClick = {
                    revealedPhrase = null
                    spotInput = ""
                    onDismiss()
                }
            ) {
                Text("Done", color = accent, fontWeight = FontWeight.Bold)
            }
        }
    )

    if (confirmRemove) {
        val riskBanner = buildList {
            if (!profile.backupVerified) {
                add("Backup has NOT been verified for this ${role.title}.")
            }
            if (hasNonZeroBalance) {
                add("This Cold Decommission Vault currently holds spendable or locked ML funds!")
            }
        }.takeIf { it.isNotEmpty() }?.joinToString(" ")

        DestructiveTypedConfirmDialog(
            title = "WIPE ${role.title.uppercase(Locale.US)}?",
            warningBody = "Permanently remove your isolated ${role.title} private keys from this device's hardware Keystore? Without your written recovery phrase, any 40,000+ ML pool pledge returned to this vault CANNOT be recovered. Your Main Wallet remains untouched.",
            extraRiskBanner = riskBanner,
            acknowledgeCheckboxText = "I have written down and verified my ${role.title} recovery phrase offline.",
            requiredKeyword = "WIPE",
            confirmButtonLabel = "HOLD TO WIPE VAULT",
            holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
            isBusy = isWiping,
            errorMessage = wipeErr,
            confirmButtonTestTag = "pool_operator_confirm_wipe_btn",
            keywordInputTestTag = "pool_operator_wipe_keyword_input",
            checkboxTestTag = "pool_operator_wipe_checkbox",
            onConfirm = {
                if (isWiping) return@DestructiveTypedConfirmDialog
                isWiping = true
                wipeErr = null
                InAppAuthPromptGuard.authenticateGuarded(
                    context = context,
                    title = "Remove ${role.title}",
                    subtitle = "Authenticate to permanently wipe this isolated role vault",
                    onSuccess = {
                        isWiping = false
                        confirmRemove = false
                        revealedPhrase = null
                        spotInput = ""
                        onWipeWallet()
                    },
                    onError = { err ->
                        isWiping = false
                        wipeErr = err
                    }
                )
            },
            onDismiss = {
                if (!isWiping) {
                    confirmRemove = false
                    wipeErr = null
                }
            }
        )
    }
}

@Composable
private fun PoolOperatorAddressQrDialog(
    role: PoolOperatorWalletRole,
    address: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val accent = if (role == PoolOperatorWalletRole.COLD_DECOMMISSION) WhaleGold else NeonCyan
    val qrBitmap = remember(address) { QrBitmapUtil.generateQrBitmap(address, 512) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Text(
                text = role.title.uppercase(Locale.US),
                color = accent,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 14.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Paste into ${role.poolOpsFieldLabel}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(10.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "${role.title} QR Code",
                            modifier = Modifier.size(210.dp)
                        )
                    }
                }
                Text(
                    text = address,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val copied = copyPlainTextToClipboardSafe(context, role.title, address)
                    Toast.makeText(
                        context,
                        if (copied) "Copied ${role.title} address" else "Unable to copy address",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = OnAccentPrimary)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("Copy Address", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextMuted)
            }
        }
    )
}

@Composable
private fun PoolOperatorSweepSendDialog(
    role: PoolOperatorWalletRole,
    roleState: PoolOperatorRoleWalletUiState,
    defaultMainWalletAddress: String,
    hideBalances: Boolean = false,
    estimatedFeeRateAtomsPerKb: BigInteger? = null,
    onPrepareTransfer: (String, BigInteger, (Result<PreparedSendTransactionPlan>) -> Unit) -> Unit,
    onSignAndBroadcast: (PreparedSendTransactionPlan, (Result<*>) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onSignAndBroadcastWithCipher: ((PreparedSendTransactionPlan, Cipher?, (Result<*>) -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val snapshot = roleState.snapshot
    val spendableAtoms = snapshot?.spendableMlAtoms ?: BigInteger.ZERO
    var recipient by remember(role, defaultMainWalletAddress) { mutableStateOf(defaultMainWalletAddress) }
    var amountText by remember(role) { mutableStateOf("") }
    var preparedPlan by remember(role) { mutableStateOf<PreparedSendTransactionPlan?>(null) }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var liveFeeRateAtomsPerKb by remember(role, estimatedFeeRateAtomsPerKb) {
        mutableStateOf(estimatedFeeRateAtomsPerKb ?: MintlayerApiV2Client.DEFAULT_FALLBACK_FEERATE_ATOMS_PER_KB)
    }

    LaunchedEffect(role, estimatedFeeRateAtomsPerKb) {
        if (estimatedFeeRateAtomsPerKb != null) {
            liveFeeRateAtomsPerKb = estimatedFeeRateAtomsPerKb
            return@LaunchedEffect
        }
        try {
            liveFeeRateAtomsPerKb = MintlayerApiV2Client().fetchFeeRateAtomsPerKb(inTopXMb = 1)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Keep default fallback rate if live fee-rate endpoint is temporarily unreachable.
        }
    }

    val matchesMainWallet = defaultMainWalletAddress.isNotBlank() &&
        recipient.trim().equals(defaultMainWalletAddress.trim(), ignoreCase = true)

    // P2-12: Block dismissal of Pool Operator Sweep/Send dialog while signing.
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !busy,
            dismissOnClickOutside = !busy
        ),
        containerColor = SurfaceDark,
        title = {
            Text(
                text = if (role == PoolOperatorWalletRole.PAYOUTS) {
                    "SWEEP REWARDS TO MAIN WALLET"
                } else {
                    "SEND FROM COLD DECOMMISSION VAULT"
                },
                color = MintlayerGreen,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 13.5.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (hideBalances) {
                        "Available: ••••• ML"
                    } else {
                        "Available: ${String.format(Locale.US, "%,.6f", snapshot?.spendableMl ?: 0.0)} ML"
                    },
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                val inputsFrozen = busy || preparedPlan != null
                OutlinedTextField(
                    value = recipient,
                    onValueChange = {
                        recipient = it
                        preparedPlan = null
                        errorMsg = null
                    },
                    enabled = !inputsFrozen,
                    label = { Text("Destination Address (mtc1…)") },
                    singleLine = true,
                    colors = operatorFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (matchesMainWallet) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MintlayerGreen,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Sending directly to your Main Wallet tab address",
                            color = MintlayerGreen,
                            fontSize = 11.5.sp
                        )
                    }
                } else {
                    TextButton(
                        enabled = !inputsFrozen,
                        onClick = {
                            val clip = safeReadClipboardText(context)
                            if (!clip.isNullOrBlank()) {
                                recipient = clip
                                preparedPlan = null
                            } else {
                                Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste Destination Address", color = NeonCyan, fontSize = 11.5.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            preparedPlan = null
                            errorMsg = null
                        },
                        enabled = !inputsFrozen,
                        label = { Text("Amount (ML)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        colors = operatorFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        enabled = !inputsFrozen,
                        onClick = {
                            val coinUtxoCount = (
                                snapshot?.spendableUtxos?.count {
                                    it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO
                                } ?: 1
                            ).coerceAtLeast(1)
                            val estFee = MintlayerTransactionBuilder.computeFeeAtoms(
                                estimatedBytes = 240L + coinUtxoCount * 120L,
                                feeRateAtomsPerKb = liveFeeRateAtomsPerKb
                            )
                            val maxAtoms = (spendableAtoms - estFee).max(BigInteger.ZERO)
                            amountText = com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(maxAtoms, 11)
                            preparedPlan = null
                            errorMsg = null
                        },
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
                    ) {
                        Text("MAX", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }

                preparedPlan?.let { plan ->
                    val isSweepSignArmed = rememberTransitionArmGuard(
                        stepKey = plan,
                        cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
                    )
                    val sendAmountLabel = when (val req = plan.assetRequest) {
                        is com.example.wallet.SendAssetRequest.NativeMl -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, 11)} ML"
                        is com.example.wallet.SendAssetRequest.Mls01TokenOrNft -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, req.decimals)} ${req.symbol}"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, MintlayerGreen.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(9.dp)
                            .testTag("pool_operator_sweep_preview_card"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "PRE-SIGN CONFIRMATION READY",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 10.5.sp
                        )
                        Text(
                            text = "Send Amount: $sendAmountLabel",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "Recipient: ${plan.recipientAddress}",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Network Fee: ${String.format(Locale.US, "%,.6f", plan.feeMl)} ML (${plan.estimatedSizeBytes} B)",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.5.sp
                        )
                        Text(
                            text = if (plan.mlChangeAtoms > BigInteger.ZERO) {
                                "Inputs: ${plan.selectedInputs.size} UTXO(s) • Change: ${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(plan.mlChangeAtoms, 11)} ML → ${plan.changeAddress}"
                            } else {
                                "Inputs: ${plan.selectedInputs.size} UTXO(s) • Change: 0 ML"
                            },
                            color = TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.sp
                        )
                        if (!matchesMainWallet) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(WhaleGold.copy(alpha = 0.14f))
                                    .border(1.dp, WhaleGold, RoundedCornerShape(6.dp))
                                    .padding(7.dp)
                                    .testTag("pool_operator_sweep_external_warning")
                            ) {
                                Text(
                                    text = "EXTERNAL DESTINATION: Recipient does NOT match your Main Wallet tab address. Verify every character before holding to broadcast.",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }

                    // Keep Step-2 Hold-to-Confirm spatially separated from Step-1 AlertDialog.confirmButton
                    // so a double-tap on "Review Fee" can never land on the broadcast action.
                    HoldToConfirmButton(
                        text = "HOLD TO SIGN & BROADCAST",
                        holdingText = "KEEP HOLDING TO BROADCAST…",
                        armingText = "REVIEW TRANSFER DETAILS…",
                        busyText = "BROADCASTING…",
                        holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
                        enabled = !busy,
                        armed = isSweepSignArmed,
                        isBusy = busy,
                        containerColor = MintlayerGreen,
                        contentColor = OnAccentSecondary,
                        leadingIcon = Icons.Default.Fingerprint,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pool_operator_sweep_confirm_sign_btn"),
                        onConfirmed = {
                            if (busy) return@HoldToConfirmButton
                            val authAmountLabel = when (val req = plan.assetRequest) {
                                is com.example.wallet.SendAssetRequest.NativeMl -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, 11)} ML"
                                is com.example.wallet.SendAssetRequest.Mls01TokenOrNft -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, req.decimals)} ${req.symbol}"
                            }
                            // P1-20: Lock button BEFORE launching biometric/PIN prompt to block double-tap race.
                            busy = true
                            errorMsg = null
                            InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                context = context,
                                title = "Sign ${role.title} Transfer",
                                subtitle = "Send $authAmountLabel to ${plan.recipientAddress} (Fee ${String.format(Locale.US, "%.6f", plan.feeMl)} ML)",
                                requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                prepareDecryptCipher = {
                                    onPrepareDecryptCipher?.invoke()
                                        ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                },
                                onSuccess = { unlockedCipher ->
                                    val handleResult: (Result<*>) -> Unit = { res ->
                                        busy = false
                                        res.onSuccess {
                                            Toast.makeText(context, "Broadcast to Mintlayer Mainnet", Toast.LENGTH_LONG).show()
                                            onDismiss()
                                        }.onFailure { e ->
                                            errorMsg = e.message ?: "Broadcast failed."
                                        }
                                    }
                                    if (onSignAndBroadcastWithCipher != null) {
                                        onSignAndBroadcastWithCipher(plan, unlockedCipher, handleResult)
                                    } else {
                                        onSignAndBroadcast(plan, handleResult)
                                    }
                                },
                                onError = { err ->
                                    busy = false
                                    errorMsg = err
                                }
                            )
                        }
                    )
                }

                errorMsg?.let { err ->
                    Text(text = err, color = FieryRed, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            if (preparedPlan == null) {
                val prepareSweepGate = rememberTapDebounceGate()
                Button(
                    onClick = {
                        if (busy) return@Button
                        val atomsRes = MintlayerTransactionBuilder.parseStrictMlToAtoms(amountText)
                        val atoms = atomsRes.getOrElse { err ->
                            errorMsg = err.message ?: "Enter a valid ML amount greater than 0."
                            return@Button
                        }
                        if (atoms <= BigInteger.ZERO) {
                            errorMsg = "Enter a valid ML amount greater than 0."
                            return@Button
                        }
                        if (!prepareSweepGate.tryConsume()) return@Button
                        busy = true
                        errorMsg = null
                        onPrepareTransfer(recipient.trim(), atoms) { res ->
                            busy = false
                            res.onSuccess { plan -> preparedPlan = plan }
                                .onFailure { e -> errorMsg = e.message ?: "Unable to prepare transfer." }
                        }
                    },
                    enabled = !busy && recipient.trim().isNotEmpty() && amountText.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                    modifier = Modifier.testTag("pool_operator_sweep_prepare_btn")
                ) {
                    Text(if (busy) "Estimating…" else "Review Fee", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (preparedPlan != null) {
                    TextButton(
                        onClick = {
                            preparedPlan = null
                            errorMsg = null
                        },
                        enabled = !busy
                    ) {
                        Text("Edit", color = NeonCyan)
                    }
                }
                TextButton(onClick = onDismiss, enabled = !busy) {
                    Text("Cancel", color = TextMuted)
                }
            }
        }
    )
}

@Composable
private fun operatorFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = BorderSubtle,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedContainerColor = ObsidianBackground,
    unfocusedContainerColor = ObsidianBackground
)
