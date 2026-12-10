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
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.LocalSecureDialogPolicy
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

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = LocalSecureDialogPolicy.current),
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
                            .clickable {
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        renamingAccount = account
                                        renameInput = account.walletName
                                    },
                                    modifier = Modifier
                                        .size(34.dp)
                                        .testTag("rename_account_btn_${account.accountId}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Rename account",
                                        tint = NeonCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                if (accounts.size > 1) {
                                    IconButton(
                                        onClick = { confirmingRemove = account },
                                        modifier = Modifier
                                            .size(34.dp)
                                            .testTag("remove_account_btn_${account.accountId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Remove account",
                                            tint = FieryRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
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
                        onClick = {
                            onDismiss()
                            onCreateNewAccount()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MintlayerGreen,
                            contentColor = OnAccentPrimary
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
            TextButton(onClick = onDismiss) {
                Text("Close", color = TextSecondary, fontWeight = FontWeight.Bold)
            }
        }
    )

    if (renamingAccount != null) {
        AlertDialog(
            onDismissRequest = { renamingAccount = null },
            properties = DialogProperties(securePolicy = LocalSecureDialogPolicy.current),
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
        AlertDialog(
            onDismissRequest = {
                confirmingRemove = null
                removeAuthError = null
            },
            properties = DialogProperties(securePolicy = LocalSecureDialogPolicy.current),
            containerColor = SurfaceDark,
            title = {
                Text(
                    text = "REMOVE ACCOUNT?",
                    color = FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Remove \"${target.walletName}\" from this device? Make sure you have backed up its recovery phrase offline first. Your other accounts will remain untouched.",
                        color = TextSecondary,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp
                    )
                    removeAuthError?.let { err ->
                        Text(
                            text = err,
                            color = FieryRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        removeAuthError = null
                        InAppAuthPromptGuard.authenticateGuarded(
                            context = context,
                            title = "Remove Wallet Account",
                            subtitle = "Confirm identity to remove \"${target.walletName}\" from this device",
                            onSuccess = {
                                onRemoveAccount(target.accountId)
                                confirmingRemove = null
                            },
                            onError = { err ->
                                removeAuthError = err
                            }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FieryRed, contentColor = TextPrimary)
                ) {
                    Text("Remove", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        confirmingRemove = null
                        removeAuthError = null
                    }
                ) {
                    Text("Cancel", color = TextMuted)
                }
            }
        )
    }
}
