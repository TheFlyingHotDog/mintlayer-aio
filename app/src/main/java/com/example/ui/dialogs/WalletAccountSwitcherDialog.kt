package com.example.ui.dialogs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.example.ui.components.AccidentalTapGuardDefaults
import com.example.ui.components.DestructiveTypedConfirmDialog
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.SecretScreenLifecycleEffect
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
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.NonCustodialVaultProfile

@Composable
fun WalletAccountSwitcherDialog(
    accounts: List<NonCustodialVaultProfile>,
    activeAccountId: String?,
    onSelectAccount: (String) -> Unit,
    onRenameAccount: (String, String) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onCreateNewAccount: () -> Unit,
    onImportAccount: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var renamingAccount by remember { mutableStateOf<NonCustodialVaultProfile?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var confirmingRemove by remember { mutableStateOf<NonCustodialVaultProfile?>(null) }
    var removeAuthError by remember { mutableStateOf<String?>(null) }
    var isRemoving by remember { mutableStateOf(false) }
    var pendingClearIfAuthFails by remember { mutableStateOf(false) }
    var screenOffDuringAuth by remember { mutableStateOf(false) }

    fun clearModalStates() {
        confirmingRemove = null
        renamingAccount = null
        renameInput = ""
        removeAuthError = null
    }

    LaunchedEffect(isRemoving, screenOffDuringAuth) {
        if (!isRemoving && screenOffDuringAuth) {
            screenOffDuringAuth = false
            pendingClearIfAuthFails = false
            clearModalStates()
        }
    }

    SecretScreenLifecycleEffect(
        onPause = {
            if (!isRemoving && !InAppAuthPromptGuard.isPromptActive()) {
                clearModalStates()
            }
        },
        onStop = {
            if (isRemoving || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearIfAuthFails = true
            } else {
                clearModalStates()
            }
        },
        onScreenOff = {
            if (isRemoving || InAppAuthPromptGuard.isPromptActive()) {
                screenOffDuringAuth = true
            } else {
                clearModalStates()
            }
        }
    )

    AlertDialog(
        onDismissRequest = { if (!isRemoving) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isRemoving,
            dismissOnClickOutside = !isRemoving
        ),
        containerColor = SurfaceDark,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AccountBalanceWallet,
                    contentDescription = null,
                    tint = MintlayerGreen,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "WALLET ACCOUNTS (${accounts.size})",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "Tap any account to switch immediately",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("wallet_account_switcher_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                accounts.forEach { account ->
                    val isActive = account.accountId == activeAccountId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isActive) MintlayerGreen.copy(alpha = 0.14f) else ObsidianBackground)
                            .border(
                                1.dp,
                                if (isActive) MintlayerGreen else BorderSubtle,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable(enabled = !isRemoving) {
                                if (!isActive) {
                                    onSelectAccount(account.accountId)
                                }
                                onDismiss()
                            }
                            .padding(10.dp)
                            .testTag("wallet_account_row_${account.accountId}"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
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
                                if (isActive) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Active account",
                                        tint = MintlayerGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = account.walletName,
                                    color = if (isActive) MintlayerGreen else TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 13.5.sp,
                                    softWrap = true
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    enabled = !isRemoving,
                                    onClick = {
                                        renamingAccount = account
                                        renameInput = account.walletName
                                    },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .testTag("rename_account_btn_${account.accountId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Rename account",
                                        tint = NeonCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (accounts.size > 1) {
                                    IconButton(
                                        enabled = !isRemoving,
                                        onClick = {
                                            removeAuthError = null
                                            confirmingRemove = account
                                        },
                                        modifier = Modifier
                                            .size(44.dp)
                                            .testTag("remove_account_btn_${account.accountId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Remove account",
                                            tint = FieryRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (account.hasPassphrase) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.testTag("account_passphrase_badge_${account.accountId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = WhaleGold,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "PASSPHRASE PROTECTED",
                                    color = WhaleGold,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                            }
                        }
                        val shortMl = account.primaryReceiveAddress.let {
                            if (it.length > 22) "${it.take(12)}…${it.takeLast(6)}" else it
                        }
                        Text(
                            text = "ML: $shortMl",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.5.sp
                        )
                        if (account.primaryBtcSegwitAddress.isNotBlank()) {
                            val shortBtc = account.primaryBtcSegwitAddress.let {
                                if (it.length > 22) "${it.take(12)}…${it.takeLast(6)}" else it
                            }
                            Text(
                                text = "BTC: $shortBtc",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }

                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !isRemoving,
                        onClick = {
                            onDismiss()
                            onCreateNewAccount()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MintlayerGreen,
                            contentColor = OnAccentSecondary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .testTag("switcher_create_account_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "NEW",
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                    }
                    OutlinedButton(
                        enabled = !isRemoving,
                        onClick = {
                            onDismiss()
                            onImportAccount()
                        },
                        border = BorderStroke(1.dp, NeonCyan),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp)
                            .testTag("switcher_import_account_btn")
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "IMPORT",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isRemoving,
                onClick = { if (!isRemoving) onDismiss() }
            ) {
                Text("Close", color = TextSecondary, fontWeight = FontWeight.Bold)
            }
        }
    )

    if (renamingAccount != null) {
        AlertDialog(
            onDismissRequest = { renamingAccount = null },
            containerColor = SurfaceDark,
            title = {
                Text(
                    text = "RENAME ACCOUNT",
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp
                )
            },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("Account Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = renameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onRenameAccount(renamingAccount!!.accountId, trimmed)
                        }
                        renamingAccount = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonCyan,
                        contentColor = OnAccentPrimary
                    )
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingAccount = null }) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }

    if (confirmingRemove != null) {
        val target = confirmingRemove!!
        val removeRiskBanner = buildList {
            if (target.hasPassphrase) {
                add("PASSPHRASE-PROTECTED ACCOUNT: \"${target.walletName}\" uses a BIP-39 passphrase. Restoring it requires BOTH its recovery phrase AND exact passphrase.")
            }
            if (!target.backupVerified) {
                add("WARNING: Backup has NOT been verified for \"${target.walletName}\". Removing it without an offline seed backup risks permanent loss of funds.")
            }
        }.takeIf { it.isNotEmpty() }?.joinToString(" ")
        val backupDescription = if (target.hasPassphrase) {
            "its recovery phrase AND exact BIP-39 passphrase"
        } else {
            "its recovery phrase"
        }
        val ackLabel = if (target.hasPassphrase) {
            "I have written down BOTH the recovery phrase AND the exact BIP-39 passphrase for \"${target.walletName}\" offline."
        } else {
            "I have written down the recovery phrase for \"${target.walletName}\" offline."
        }
        DestructiveTypedConfirmDialog(
            title = "REMOVE WALLET ACCOUNT?",
            warningBody = "Remove \"${target.walletName}\" from this device's encrypted vault? If you have not written down $backupDescription offline, its funds cannot be recovered. Your other ${accounts.size - 1} account(s) will remain untouched.",
            extraRiskBanner = removeRiskBanner,
            acknowledgeCheckboxText = ackLabel,
            requiredKeyword = "REMOVE",
            confirmButtonLabel = "HOLD TO REMOVE ACCOUNT",
            holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
            isBusy = isRemoving,
            errorMessage = removeAuthError,
            confirmButtonTestTag = "switcher_confirm_remove_btn",
            keywordInputTestTag = "switcher_remove_keyword_input",
            checkboxTestTag = "switcher_remove_checkbox",
            onConfirm = {
                if (isRemoving) return@DestructiveTypedConfirmDialog
                isRemoving = true
                pendingClearIfAuthFails = false
                screenOffDuringAuth = false
                removeAuthError = null
                InAppAuthPromptGuard.authenticateGuarded(
                    context = context,
                    title = "Remove Wallet Account",
                    subtitle = "Confirm identity to remove \"${target.walletName}\" from this device",
                    onSuccess = {
                        isRemoving = false
                        pendingClearIfAuthFails = false
                        screenOffDuringAuth = false
                        onRemoveAccount(target.accountId)
                        confirmingRemove = null
                    },
                    onError = { err ->
                        isRemoving = false
                        if (screenOffDuringAuth || pendingClearIfAuthFails) {
                            screenOffDuringAuth = false
                            pendingClearIfAuthFails = false
                            clearModalStates()
                        } else {
                            removeAuthError = err
                        }
                    }
                )
            },
            onDismiss = {
                if (!isRemoving) {
                    confirmingRemove = null
                    removeAuthError = null
                }
            }
        )
    }
}
