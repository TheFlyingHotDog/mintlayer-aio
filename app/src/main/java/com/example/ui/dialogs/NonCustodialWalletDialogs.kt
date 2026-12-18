package com.example.ui.dialogs

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.ui.components.AccidentalTapGuardDefaults
import com.example.ui.components.ClearSecretsOnBackgroundEffect
import com.example.ui.components.DestructiveTypedConfirmDialog
import com.example.ui.components.HoldToConfirmButton
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.SimpleConfirmDialog
import com.example.ui.components.rememberDebouncedAction
import com.example.ui.components.rememberTapDebounceGate
import com.example.ui.components.rememberTransitionArmGuard
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.util.QrBitmapUtil
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.Bip39MnemonicEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PreparedSendTransactionPlan
import com.example.wallet.PreparedVaultDecryptCipher
import com.example.wallet.SendAssetRequest
import com.example.wallet.TransactionDetailRecord
import java.math.BigInteger
import java.util.Locale
import javax.crypto.Cipher

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateWalletBottomSheet(
    onDismiss: () -> Unit,
    onConfirmCreate: (
        mnemonic: String,
        passphrase: String?,
        walletName: String,
        backupVerified: Boolean,
        onResult: (Result<Unit>) -> Unit
    ) -> Unit
) {
    var wordCount by remember { mutableIntStateOf(12) }
    var generatedPhrase by remember {
        mutableStateOf(Bip39MnemonicEngine.generateMnemonic(12))
    }
    var walletName by remember { mutableStateOf("My Mintlayer Wallet") }
    var passphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(0) } // 0 = show words, 1 = verify 2 words
    val words = remember(generatedPhrase) { generatedPhrase.split(' ').filter { it.isNotBlank() } }
    val checkIdxA = remember(words) { 2.coerceIn(0, (words.lastIndex).coerceAtLeast(0)) }
    val checkIdxB = remember(words) { (words.size - 2).coerceIn(0, (words.lastIndex).coerceAtLeast(0)) }
    var verifyWordA by remember { mutableStateOf("") }
    var verifyWordB by remember { mutableStateOf("") }
    var verifyError by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var pendingPhraseAction by remember { mutableStateOf<Int?>(null) } // null=none, 0=regenerate, 12/24=switch wordCount

    fun requestSafeDismiss() {
        if (isSubmitting) return
        if (generatedPhrase.isNotBlank()) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    BackHandler { requestSafeDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden) {
                if (isSubmitting) return@rememberModalBottomSheetState false
                if (generatedPhrase.isNotBlank()) {
                    showDiscardConfirm = true
                    return@rememberModalBottomSheetState false
                }
            }
            true
        }
    )

    // P0-11: Clear newly generated recovery phrase when genuinely backgrounded (NOT during an
    // active BiometricPrompt / PIN credential dialog launched to bind the new vault key).
    ClearSecretsOnBackgroundEffect {
        if (!isSubmitting && !InAppAuthPromptGuard.isPromptActive()) {
            generatedPhrase = ""
            passphrase = ""
            verifyWordA = ""
            verifyWordB = ""
            onDismiss()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            generatedPhrase = ""
            passphrase = ""
            verifyWordA = ""
            verifyWordB = ""
        }
    }

    ModalBottomSheet(
        onDismissRequest = { requestSafeDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = false
        ),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("create_wallet_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (step == 0) "CREATE NON-CUSTODIAL WALLET" else "VERIFY RECOVERY PHRASE",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp
                )
                IconButton(
                    enabled = !isSubmitting,
                    onClick = { requestSafeDismiss() },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            if (step == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(12, 24).forEach { cnt ->
                        val selected = wordCount == cnt
                        Surface(
                            color = if (selected) NeonCyan.copy(alpha = 0.2f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (selected) NeonCyan else BorderSubtle),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(enabled = !isSubmitting) {
                                    if (!selected) {
                                        pendingPhraseAction = cnt
                                    }
                                }
                                .testTag("create_wallet_words_$cnt")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(
                                    text = "$cnt WORDS",
                                    color = if (selected) NeonCyan else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(enabled = !isSubmitting) { pendingPhraseAction = 0 }
                            .testTag("create_wallet_regenerate_btn")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text("REGENERATE", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(WhaleGold.copy(alpha = 0.14f))
                        .border(1.dp, WhaleGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Write these $wordCount words down offline in order. Your phrase is encrypted in Android Keystore and never leaves this device. Screen-capture protection is off for Phone Link convenience — pause screen sharing or recording while visible.",
                        color = WhaleGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .testTag("create_wallet_mnemonic_grid"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    words.forEachIndexed { idx, w ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceElevated)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${idx + 1}. $w",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = walletName,
                    onValueChange = { walletName = it },
                    label = { Text("Wallet Label", color = TextSecondary) },
                    singleLine = true,
                    colors = walletFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Optional BIP-39 Passphrase (advanced)", color = TextSecondary) },
                    singleLine = true,
                    visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password
                    ),
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                                tint = TextSecondary
                            )
                        }
                    },
                    colors = walletFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        verifyWordA = ""
                        verifyWordB = ""
                        verifyError = null
                        step = 1
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                        .testTag("create_wallet_continue_verify_btn")
                ) {
                    Text("I WROTE IT DOWN — VERIFY WORDS", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                }
            } else {
                Text(
                    text = "Confirm word #${checkIdxA + 1} and word #${checkIdxB + 1} from your backup to lock the vault with Android Keystore.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
                OutlinedTextField(
                    value = verifyWordA,
                    onValueChange = { verifyWordA = it; verifyError = null },
                    enabled = !isSubmitting,
                    label = { Text("Word #${checkIdxA + 1}", color = TextSecondary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password
                    ),
                    colors = walletFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("create_wallet_verify_a")
                )
                OutlinedTextField(
                    value = verifyWordB,
                    onValueChange = { verifyWordB = it; verifyError = null },
                    enabled = !isSubmitting,
                    label = { Text("Word #${checkIdxB + 1}", color = TextSecondary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password
                    ),
                    colors = walletFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("create_wallet_verify_b")
                )
                verifyError?.let { err ->
                    Text(text = err, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !isSubmitting,
                        onClick = { step = 0 },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("BACK", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                    }
                    val debouncedFinalize = rememberDebouncedAction {
                        if (isSubmitting) return@rememberDebouncedAction
                        val expectedA = words.getOrNull(checkIdxA).orEmpty()
                        val expectedB = words.getOrNull(checkIdxB).orEmpty()
                        val okA = expectedA.isNotEmpty() && verifyWordA.trim().equals(expectedA, ignoreCase = true)
                        val okB = expectedB.isNotEmpty() && verifyWordB.trim().equals(expectedB, ignoreCase = true)
                        if (!okA || !okB) {
                            verifyError = "Words do not match your generated recovery phrase."
                        } else {
                            isSubmitting = true
                            verifyError = null
                            val phraseToSave = generatedPhrase
                            val passToSave = passphrase.ifEmpty { null }
                            val nameToSave = walletName
                            // Keep phrase intact in state until hardware auth + vault save succeed
                            // so cancelling BiometricPrompt never destroys the user's written seed.
                            onConfirmCreate(phraseToSave, passToSave, nameToSave, true) { res ->
                                isSubmitting = false
                                res.onSuccess {
                                    generatedPhrase = ""
                                    passphrase = ""
                                    verifyWordA = ""
                                    verifyWordB = ""
                                }.onFailure { err ->
                                    verifyError = err.message ?: "Unable to secure wallet in Keystore. Your recovery phrase is preserved — try again."
                                }
                            }
                        }
                    }
                    Button(
                        enabled = !isSubmitting && words.size >= 12,
                        onClick = debouncedFinalize,
                        colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                        modifier = Modifier.weight(1.4f).defaultMinSize(minHeight = 48.dp).testTag("create_wallet_finalize_btn")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(color = ObsidianBackground, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text("CREATE VAULT", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    pendingPhraseAction?.let { action ->
        val isSwitchCount = action == 12 || action == 24
        SimpleConfirmDialog(
            title = if (isSwitchCount) "SWITCH TO $action-WORD PHRASE?" else "REPLACE RECOVERY PHRASE?",
            body = "Generating a new recovery phrase will permanently replace the words currently displayed. Any words you already wrote down will no longer match.",
            confirmLabel = if (isSwitchCount) "SWITCH & GENERATE" else "GENERATE NEW PHRASE",
            accentColor = WhaleGold,
            confirmTestTag = "create_wallet_confirm_regenerate_btn",
            onConfirm = {
                val targetCount = if (isSwitchCount) action else wordCount
                wordCount = targetCount
                generatedPhrase = Bip39MnemonicEngine.generateMnemonic(targetCount)
                verifyWordA = ""
                verifyWordB = ""
                verifyError = null
                pendingPhraseAction = null
            },
            onDismiss = { pendingPhraseAction = null }
        )
    }

    if (showDiscardConfirm) {
        SimpleConfirmDialog(
            title = "DISCARD UNSAVED WALLET?",
            body = "You have not finished saving this newly generated recovery phrase yet. Closing now will discard these words permanently.",
            confirmLabel = "DISCARD",
            accentColor = FieryRed,
            confirmContentColor = Color.White,
            confirmTestTag = "create_wallet_confirm_discard_btn",
            onConfirm = {
                showDiscardConfirm = false
                generatedPhrase = ""
                passphrase = ""
                verifyWordA = ""
                verifyWordB = ""
                onDismiss()
            },
            onDismiss = { showDiscardConfirm = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportWalletBottomSheet(
    onDismiss: () -> Unit,
    onConfirmImport: (
        mnemonic: String,
        passphrase: String?,
        walletName: String,
        onResult: (Result<Unit>) -> Unit
    ) -> Unit
) {
    var rawMnemonic by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var showImportPassphrase by remember { mutableStateOf(false) }
    var walletName by remember { mutableStateOf("Main Account") }
    var isSubmitting by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val validation = remember(rawMnemonic) { Bip39MnemonicEngine.validateMnemonic(rawMnemonic) }

    fun requestSafeDismiss() {
        if (isSubmitting) return
        if (rawMnemonic.isNotBlank()) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    BackHandler { requestSafeDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden) {
                if (isSubmitting) return@rememberModalBottomSheetState false
                if (rawMnemonic.isNotBlank()) {
                    showDiscardConfirm = true
                    return@rememberModalBottomSheetState false
                }
            }
            true
        }
    )

    ClearSecretsOnBackgroundEffect {
        if (!isSubmitting && !InAppAuthPromptGuard.isPromptActive()) {
            rawMnemonic = ""
            passphrase = ""
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            rawMnemonic = ""
            passphrase = ""
        }
    }

    ModalBottomSheet(
        onDismissRequest = { requestSafeDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = false
        ),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("import_wallet_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "IMPORT RECOVERY PHRASE",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp
                )
                IconButton(
                    enabled = !isSubmitting,
                    onClick = { requestSafeDismiss() },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Text(
                text = "Enter your 12-word or 24-word recovery phrase to restore your Mintlayer (ML) and Bitcoin (BTC) balances. Your phrase is encrypted locally on your device.",
                color = TextSecondary,
                fontSize = 13.sp
            )
            Text(
                text = "Screen-capture notice: mirroring/recording protection is off for Windows Phone Link convenience — pause screen sharing or recording while entering your phrase.",
                color = FieryRed.copy(alpha = 0.9f),
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )

            OutlinedTextField(
                value = rawMnemonic,
                onValueChange = { rawMnemonic = it; importError = null },
                enabled = !isSubmitting,
                label = { Text("12 or 24-Word Recovery Phrase", color = TextSecondary) },
                minLines = 3,
                maxLines = 5,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password
                ),
                textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 14.sp),
                colors = walletFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("import_wallet_mnemonic_input")
            )

            if (rawMnemonic.isNotBlank()) {
                Text(
                    text = if (validation.isValid) {
                        "✓ Valid ${validation.wordCount}-word BIP-39 checksum"
                    } else {
                        validation.errorMessage
                    },
                    color = if (validation.isValid) MintlayerGreen else FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.testTag("import_wallet_validation_msg")
                )
            }

            OutlinedTextField(
                value = walletName,
                onValueChange = { walletName = it },
                enabled = !isSubmitting,
                label = { Text("Wallet Label", color = TextSecondary) },
                singleLine = true,
                colors = walletFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                enabled = !isSubmitting,
                label = { Text("Optional BIP-39 Passphrase", color = TextSecondary) },
                singleLine = true,
                visualTransformation = if (showImportPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password
                ),
                trailingIcon = {
                    IconButton(onClick = { showImportPassphrase = !showImportPassphrase }) {
                        Icon(
                            imageVector = if (showImportPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showImportPassphrase) "Hide passphrase" else "Show passphrase",
                            tint = TextSecondary
                        )
                    }
                },
                colors = walletFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            importError?.let { err ->
                Text(text = err, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }

            val debouncedImport = rememberDebouncedAction {
                if (isSubmitting || !validation.isValid) return@rememberDebouncedAction
                isSubmitting = true
                importError = null
                val phraseToImport = validation.normalizedPhrase
                val passToImport = passphrase.ifEmpty { null }
                val labelToImport = walletName
                onConfirmImport(phraseToImport, passToImport, labelToImport) { res ->
                    isSubmitting = false
                    res.onSuccess {
                        rawMnemonic = ""
                        passphrase = ""
                    }.onFailure { err ->
                        importError = err.message ?: "Wallet import was cancelled or failed."
                    }
                }
            }
            Button(
                enabled = !isSubmitting && validation.isValid,
                onClick = debouncedImport,
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 50.dp)
                    .testTag("import_wallet_confirm_btn")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(color = ObsidianBackground, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Text("IMPORT & SCAN WALLET BALANCES", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showDiscardConfirm) {
        SimpleConfirmDialog(
            title = "DISCARD TYPED PHRASE?",
            body = "Closing now will clear the recovery phrase you entered.",
            confirmLabel = "DISCARD",
            accentColor = WhaleGold,
            confirmTestTag = "import_wallet_confirm_discard_btn",
            onConfirm = {
                showDiscardConfirm = false
                rawMnemonic = ""
                passphrase = ""
                onDismiss()
            },
            onDismiss = { showDiscardConfirm = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveAddressBottomSheet(
    address: String,
    derivationPath: String,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val qrBitmap = remember(address) { QrBitmapUtil.generateQrBitmap(address, sizePx = 560) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("receive_address_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, tint = MintlayerGreen)
                    Text(
                        text = "RECEIVE ML / MLS-01 / NFT",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            if (qrBitmap != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .padding(14.dp)
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "Mintlayer Receive Address QR Code",
                        modifier = Modifier.size(210.dp)
                    )
                }
            }

            Text(
                text = "HD Path: $derivationPath • Mainnet Bech32m",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = address,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val copied = com.example.ui.components.copyPlainTextToClipboardSafe(
                            context,
                            "Mintlayer Receive Address",
                            address
                        )
                        Toast.makeText(
                            context,
                            if (copied) "Copied full Mainnet address" else "Unable to copy address",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("receive_copy_btn")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("COPY", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                }
                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, address)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, "Share Mintlayer Address"))
                        }.onFailure {
                            Toast.makeText(context, "No compatible sharing app available.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("SHARE", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendAssetBottomSheet(
    snapshot: NonCustodialWalletSnapshot,
    spotPriceUsd: Double,
    hideBalances: Boolean = false,
    onDismiss: () -> Unit,
    onPreparePlan: (
        recipient: String,
        request: SendAssetRequest,
        onResult: (Result<PreparedSendTransactionPlan>) -> Unit
    ) -> Unit,
    onSignAndBroadcast: (
        plan: PreparedSendTransactionPlan,
        onResult: (Result<TransactionDetailRecord>) -> Unit
    ) -> Unit,
    onInspectBroadcastTx: (TransactionDetailRecord) -> Unit,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onSignAndBroadcastWithCipher: (
        (
            plan: PreparedSendTransactionPlan,
            unlockedCipher: Cipher?,
            onResult: (Result<TransactionDetailRecord>) -> Unit
        ) -> Unit
    )? = null
) {
    val context = LocalContext.current

    var selectedAssetKey by remember { mutableStateOf("ML") }
    var recipientInput by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var preparedPlan by remember { mutableStateOf<PreparedSendTransactionPlan?>(null) }
    var broadcastRecord by remember { mutableStateOf<TransactionDetailRecord?>(null) }

    BackHandler { if (!isWorking) onDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !isWorking || target != SheetValue.Hidden }
    )

    val selectedToken = remember(selectedAssetKey, snapshot.tokenHoldings) {
        snapshot.tokenHoldings.firstOrNull { it.tokenId == selectedAssetKey }
    }
    val isTokenSelectionMissing = selectedAssetKey != "ML" && selectedToken == null
    val addrValidation = remember(recipientInput) { MintlayerBech32mCodec.validate(recipientInput) }
    val isValidSendRecipient = addrValidation.isValidMainnet &&
        addrValidation.hrp.lowercase(Locale.US) in setOf("mtc", "mshc", "mpkc")

    ModalBottomSheet(
        onDismissRequest = { if (!isWorking) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !isWorking
        ),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("send_asset_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = NeonCyan)
                    Text(
                        text = when {
                            broadcastRecord != null -> "BROADCAST SUBMITTED"
                            preparedPlan != null -> "CONFIRM TRANSACTION"
                            else -> "SEND ML / MLS-01 / NFT"
                        },
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )
                }
                IconButton(
                    enabled = !isWorking,
                    onClick = { if (!isWorking) onDismiss() },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            when {
                broadcastRecord != null -> {
                    val rec = broadcastRecord!!
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MintlayerGreen.copy(alpha = 0.14f))
                            .border(1.dp, MintlayerGreen, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = MintlayerGreen)
                            Text("Accepted by Mintlayer Mainnet Mempool", color = MintlayerGreen, fontWeight = FontWeight.Black, fontSize = 15.sp)
                        }
                        Text(
                            text = "TX ID: ${rec.txId}",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 13.sp,
                            softWrap = true
                        )
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onInspectBroadcastTx(rec)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("VIEW TRANSACTION DETAILS", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                    }
                }

                preparedPlan != null -> {
                    val plan = preparedPlan!!
                    val isSignArmed = rememberTransitionArmGuard(
                        stepKey = plan,
                        cooldownMs = AccidentalTapGuardDefaults.DEFAULT_TRANSITION_ARM_COOLDOWN_MS
                    )
                    val assetLabel = when (val req = plan.assetRequest) {
                        is SendAssetRequest.NativeMl -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, 11)} ML"
                        is SendAssetRequest.Mls01TokenOrNft -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, req.decimals)} ${req.symbol}"
                    }
                    val canonicalTokenId = (plan.assetRequest as? SendAssetRequest.Mls01TokenOrNft)?.tokenId
                    val isNearFullSweep = (plan.assetRequest as? SendAssetRequest.NativeMl)?.let { req ->
                        snapshot.spendableMlAtoms > BigInteger.ZERO &&
                            (req.amountAtoms + plan.feeAtoms) * BigInteger.valueOf(100) >=
                            snapshot.spendableMlAtoms * BigInteger.valueOf(99)
                    } == true
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(12.dp)
                            .testTag("send_confirmation_summary_card"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("HUMAN-READABLE SIGNING SUMMARY", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        ConfirmRow("SEND AMOUNT", assetLabel, MintlayerGreen)
                        if (!canonicalTokenId.isNullOrBlank()) {
                            ConfirmRow("TOKEN ID (mmltk1)", canonicalTokenId, NeonCyan)
                        }
                        ConfirmRow("RECIPIENT", plan.recipientAddress, TextPrimary)
                        ConfirmRow("NETWORK FEE", "${String.format(Locale.US, "%.6f", plan.feeMl)} ML (${plan.estimatedSizeBytes} B)", WhaleGold)
                        ConfirmRow("UTXO INPUTS", "${plan.selectedInputs.size} spendable UTXO(s)", TextSecondary)
                        if (plan.mlChangeAtoms > BigInteger.ZERO) {
                            ConfirmRow("ML CHANGE", "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(plan.mlChangeAtoms, 11)} ML → ${plan.changeAddress}", TextSecondary)
                        }
                    }

                    if (isNearFullSweep) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(WhaleGold.copy(alpha = 0.14f))
                                .border(1.dp, WhaleGold, RoundedCornerShape(8.dp))
                                .padding(9.dp)
                                .testTag("send_full_sweep_warning")
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Full spendable balance sweep — double-check every character of the recipient address. On-chain transfers are irreversible.",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }

                    errorMsg?.let { err ->
                        Text(err, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            enabled = !isWorking,
                            onClick = { preparedPlan = null; errorMsg = null },
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("EDIT", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                        }
                        HoldToConfirmButton(
                            text = "HOLD TO SIGN & SEND",
                            holdingText = "KEEP HOLDING…",
                            armingText = "REVIEW DETAILS…",
                            busyText = "SIGNING…",
                            holdDurationMs = AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS,
                            enabled = !isWorking,
                            armed = isSignArmed,
                            isBusy = isWorking,
                            containerColor = MintlayerGreen,
                            contentColor = OnAccentSecondary,
                            leadingIcon = Icons.Default.Fingerprint,
                            onConfirmed = {
                                if (isWorking) return@HoldToConfirmButton
                                // P1-20: Lock button BEFORE launching biometric/PIN prompt to block double-tap race.
                                isWorking = true
                                errorMsg = null
                                InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                                    context = context,
                                    title = "Sign Mintlayer Transaction",
                                    subtitle = "Authorize sending $assetLabel (Fee ${String.format(Locale.US, "%.5f", plan.feeMl)} ML)",
                                    requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                                    prepareDecryptCipher = {
                                        onPrepareDecryptCipher?.invoke()
                                            ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                                    },
                                    onSuccess = { unlockedCipher ->
                                        val handleResult: (Result<TransactionDetailRecord>) -> Unit = { res ->
                                            isWorking = false
                                            res.onSuccess { rec -> broadcastRecord = rec }
                                                .onFailure { e -> errorMsg = e.message ?: "Signing or broadcast failed." }
                                        }
                                        if (onSignAndBroadcastWithCipher != null) {
                                            onSignAndBroadcastWithCipher(plan, unlockedCipher, handleResult)
                                        } else {
                                            onSignAndBroadcast(plan, handleResult)
                                        }
                                    },
                                    onError = { err ->
                                        isWorking = false
                                        errorMsg = err
                                    }
                                )
                            },
                            modifier = Modifier.weight(1.7f).testTag("send_biometric_sign_btn")
                        )
                    }
                }

                else -> {
                    // Asset Selector Row
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssetPill(
                            label = if (hideBalances) "ML (••••)" else "ML (${String.format(Locale.US, "%,.2f", snapshot.spendableMl)})",
                            selected = selectedAssetKey == "ML",
                            onClick = { if (!isWorking) { selectedAssetKey = "ML"; amountInput = "" } }
                        )
                        snapshot.tokenHoldings.filter { it.spendableAtoms > BigInteger.ZERO }.forEach { holding ->
                            AssetPill(
                                label = (if (hideBalances) "${holding.symbol} (••••)" else "${holding.symbol} (${holding.formatSpendable()})") + if (holding.isNft) " NFT" else "",
                                selected = selectedAssetKey == holding.tokenId,
                                onClick = {
                                    if (!isWorking) {
                                        selectedAssetKey = holding.tokenId
                                        amountInput = if (holding.isNft) "1" else ""
                                    }
                                }
                            )
                        }
                    }

                    if (isTokenSelectionMissing) {
                        Surface(
                            color = FieryRed.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, FieryRed),
                            modifier = Modifier.fillMaxWidth().testTag("send_token_missing_warning")
                        ) {
                            Text(
                                text = "Selected token ($selectedAssetKey) is no longer available in the latest wallet sync. Re-select an asset above before sending.",
                                color = FieryRed,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    } else if (selectedToken != null) {
                        Text(
                            text = "Token ID: ${selectedToken.tokenId}",
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 11.5.sp,
                            softWrap = true
                        )
                    }

                    OutlinedTextField(
                        value = recipientInput,
                        onValueChange = { recipientInput = it; errorMsg = null },
                        enabled = !isWorking,
                        label = { Text("Recipient Address (mtc1...)", color = TextSecondary) },
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 14.sp),
                        colors = walletFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("send_recipient_input")
                    )

                    if (recipientInput.isNotBlank()) {
                        val recipientStatusText = when {
                            isValidSendRecipient -> "✓ Valid Mainnet Bech32m address"
                            addrValidation.isValidMainnet ->
                                "Unsupported recipient prefix (${addrValidation.hrp}1...). Enter a wallet destination (mtc1..., mshc1..., or mpkc1...)."
                            else -> addrValidation.diagnosticMessage
                        }
                        Text(
                            text = recipientStatusText,
                            color = if (isValidSendRecipient) MintlayerGreen else FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontSize = 12.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = amountInput,
                            onValueChange = { amountInput = it; errorMsg = null },
                            enabled = !isWorking && !isTokenSelectionMissing && selectedToken?.isNft != true,
                            label = {
                                Text(
                                    text = when {
                                        isTokenSelectionMissing -> "Amount (Asset Unavailable)"
                                        selectedToken != null -> "Amount (${selectedToken.symbol})"
                                        else -> "Amount (ML)"
                                    },
                                    color = TextSecondary
                                )
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 15.sp),
                            colors = walletFieldColors(),
                            modifier = Modifier.weight(1f).testTag("send_amount_input")
                        )
                        if (!isTokenSelectionMissing && selectedToken?.isNft != true) {
                            OutlinedButton(
                                enabled = !isWorking,
                                onClick = {
                                    if (isTokenSelectionMissing) return@OutlinedButton
                                    amountInput = if (selectedAssetKey == "ML") {
                                        val coinUtxos = snapshot.spendableUtxos.count { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }.coerceAtLeast(1)
                                        computeFeeSafeMlAmountText(
                                            spendableMlAtoms = snapshot.spendableMlAtoms,
                                            spendableCoinUtxoCount = coinUtxos,
                                            fractionNumerator = 1L,
                                            fractionDenominator = 1L
                                        )
                                    } else {
                                        selectedToken?.formatSpendable().orEmpty()
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("MAX", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    errorMsg?.let { err ->
                        Text(err, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }

                    val prepareSendGate = rememberTapDebounceGate()
                    Button(
                        enabled = !isWorking && !isTokenSelectionMissing && isValidSendRecipient && amountInput.isNotBlank(),
                        onClick = {
                            if (isWorking) return@Button
                            errorMsg = null
                            if (isTokenSelectionMissing) {
                                errorMsg = "Selected token is no longer available in the latest wallet sync. Re-select an asset before sending."
                                return@Button
                            }
                            if (!isValidSendRecipient) {
                                errorMsg = "Enter a valid Mainnet wallet address (mtc1..., mshc1..., or mpkc1...)."
                                return@Button
                            }
                            val req = if (selectedAssetKey == "ML") {
                                val atoms = MintlayerTransactionBuilder.parseStrictMlToAtoms(amountInput).getOrElse { err ->
                                    errorMsg = err.message ?: "Enter a valid ML amount."
                                    return@Button
                                }
                                if (atoms <= BigInteger.ZERO) {
                                    errorMsg = "Enter a valid ML amount greater than 0."
                                    return@Button
                                }
                                SendAssetRequest.NativeMl(atoms)
                            } else {
                                val token = selectedToken ?: run {
                                    errorMsg = "Selected token is no longer available in the latest wallet sync."
                                    return@Button
                                }
                                val atoms = if (token.isNft) {
                                    BigInteger.ONE
                                } else {
                                    MintlayerTransactionBuilder.parseStrictTokenToAtoms(amountInput, token.decimals).getOrElse { err ->
                                        errorMsg = err.message ?: "Enter a valid ${token.symbol} amount."
                                        return@Button
                                    }
                                }
                                if (atoms <= BigInteger.ZERO) {
                                    errorMsg = "Enter a valid ${token.symbol} amount greater than 0."
                                    return@Button
                                }
                                SendAssetRequest.Mls01TokenOrNft(
                                    tokenId = token.tokenId,
                                    symbol = token.symbol,
                                    decimals = token.decimals,
                                    amountAtoms = atoms,
                                    isNft = token.isNft
                                )
                            }
                            if (!prepareSendGate.tryConsume()) return@Button
                            isWorking = true
                            onPreparePlan(recipientInput.trim(), req) { res ->
                                isWorking = false
                                res.onSuccess { plan -> preparedPlan = plan }
                                    .onFailure { e -> errorMsg = e.message ?: "Unable to build transaction." }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = OnAccentPrimary),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp).testTag("send_review_btn")
                    ) {
                        if (isWorking) {
                            CircularProgressIndicator(color = OnAccentPrimary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text("ESTIMATE FEE & REVIEW", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WalletSecurityBottomSheet(
    walletName: String,
    primaryAddress: String,
    wordCount: Int,
    onDismiss: () -> Unit,
    onRevealPhrase: (onResult: (Result<String>) -> Unit) -> Unit,
    onWipeWallet: () -> Unit,
    accountCount: Int = 1,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onRevealPhraseWithCipher: ((unlockedCipher: Cipher?, onResult: (Result<String>) -> Unit) -> Unit)? = null,
    canUpgradeHardwareAuth: Boolean = false,
    onPrepareEncryptCipher: (() -> Result<Cipher>)? = null,
    onUpgradeToHardwareAuth: ((unlockedEncryptCipher: Cipher, onResult: (Result<String>) -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    var revealedMnemonic by remember { mutableStateOf<String?>(null) }
    var revealError by remember { mutableStateOf<String?>(null) }
    var isRevealing by remember { mutableStateOf(false) }
    var isUpgradingHw by remember { mutableStateOf(false) }
    var hwUpgradeStatus by remember { mutableStateOf<String?>(null) }
    var hwUpgradedLocally by remember { mutableStateOf(false) }
    var showWipeConfirmDialog by remember { mutableStateOf(false) }
    var isWiping by remember { mutableStateOf(false) }
    var wipeAuthError by remember { mutableStateOf<String?>(null) }
    val anyAuthBusy = isRevealing || isWiping || isUpgradingHw

    BackHandler { if (!anyAuthBusy) onDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !anyAuthBusy || target != SheetValue.Hidden }
    )

    // Auto-hide revealed recovery phrase after 60 seconds to prevent shoulder-surfing exposure.
    LaunchedEffect(revealedMnemonic) {
        if (revealedMnemonic != null) {
            delay(60_000L)
            revealedMnemonic = null
        }
    }

    ClearSecretsOnBackgroundEffect {
        if (!anyAuthBusy && !InAppAuthPromptGuard.isPromptActive()) {
            revealedMnemonic = null
            showWipeConfirmDialog = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            revealedMnemonic = null
            showWipeConfirmDialog = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!anyAuthBusy) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !anyAuthBusy
        ),
        containerColor = SurfaceDark,
        contentColor = TextPrimary,
        modifier = Modifier.testTag("wallet_security_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = WhaleGold)
                    Text("WALLET VAULT & BACKUP", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black, fontSize = 16.sp)
                }
                IconButton(
                    enabled = !anyAuthBusy,
                    onClick = { if (!anyAuthBusy) onDismiss() },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Text(
                text = "$walletName • $wordCount-word BIP-39 Keystore Vault\nPrimary: $primaryAddress",
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 13.sp
            )

            if (revealedMnemonic == null) {
                Text(
                    text = "Make sure no one can see your screen. Press and hold below, then authenticate to reveal your $wordCount recovery words.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                HoldToConfirmButton(
                    text = "HOLD TO REVEAL PHRASE",
                    holdingText = "KEEP HOLDING…",
                    busyText = "AUTHENTICATING…",
                    holdDurationMs = AccidentalTapGuardDefaults.STANDARD_HOLD_DURATION_MS,
                    enabled = !anyAuthBusy,
                    isBusy = isRevealing,
                    containerColor = WhaleGold,
                    contentColor = OnAccentWarning,
                    leadingIcon = Icons.Default.Fingerprint,
                    onConfirmed = {
                        if (anyAuthBusy) return@HoldToConfirmButton
                        isRevealing = true
                        revealError = null
                        InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                            context = context,
                            title = "Reveal Recovery Phrase",
                            subtitle = "Authenticate to view your encrypted BIP-39 seed words",
                            requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                            prepareDecryptCipher = {
                                onPrepareDecryptCipher?.invoke()
                                    ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                            },
                            onSuccess = { unlockedCipher ->
                                val handleResult: (Result<String>) -> Unit = { res ->
                                    isRevealing = false
                                    res.onSuccess { phrase -> revealedMnemonic = phrase }
                                        .onFailure { e -> revealError = e.message ?: "Failed to unlock vault." }
                                }
                                if (onRevealPhraseWithCipher != null) {
                                    onRevealPhraseWithCipher(unlockedCipher, handleResult)
                                } else {
                                    onRevealPhrase(handleResult)
                                }
                            },
                            onError = { err ->
                                isRevealing = false
                                revealError = err
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wallet_security_reveal_phrase_btn")
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "AUTO-HIDES IN 60s OR ON BACKGROUND",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    OutlinedButton(
                        onClick = { revealedMnemonic = null },
                        border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .testTag("wallet_security_hide_phrase_btn")
                    ) {
                        Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = WhaleGold, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("HIDE", color = WhaleGold, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                }
                Text(
                    text = "Screen-capture notice: mirroring/recording protection is off for Windows Phone Link convenience — pause screen sharing or recording while your phrase is visible.",
                    color = FieryRed.copy(alpha = 0.9f),
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp
                )
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, WhaleGold, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .testTag("wallet_security_revealed_words_grid"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    revealedMnemonic!!.split(' ').forEachIndexed { idx, word ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceElevated)
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text("${idx + 1}. $word", color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }

            revealError?.let { Text(it, color = FieryRed, fontSize = 13.sp) }

            if (canUpgradeHardwareAuth && !hwUpgradedLocally && onPrepareEncryptCipher != null && onUpgradeToHardwareAuth != null) {
                Surface(
                    color = MintlayerGreen.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "HARDWARE KEYSTORE UPGRADE AVAILABLE",
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "This account uses legacy Keystore encryption. Re-encrypt it under a per-use biometric hardware key so decryption requires verified biometric/device authentication.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                        Button(
                            enabled = !anyAuthBusy,
                            onClick = {
                                if (anyAuthBusy) return@Button
                                isUpgradingHw = true
                                hwUpgradeStatus = null
                                InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
                                    context = context,
                                    title = "Upgrade Vault to Hardware Keystore",
                                    subtitle = "Authenticate to bind \"$walletName\" to hardware-enforced biometrics",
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
                                contentColor = OnAccentSecondary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp)
                                .testTag("wallet_security_upgrade_hw_auth_btn")
                        ) {
                            Text(
                                text = if (isUpgradingHw) "UPGRADING KEYSTORE…" else "UPGRADE TO HARDWARE BIOMETRIC KEY",
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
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
                    fontSize = 12.sp
                )
            }

            HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

            OutlinedButton(
                enabled = !anyAuthBusy,
                onClick = {
                    wipeAuthError = null
                    showWipeConfirmDialog = true
                },
                border = BorderStroke(1.dp, FieryRed.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("wallet_security_remove_wallet_btn")
            ) {
                Text(
                    text = if (accountCount > 1) "REMOVE \"$walletName\" FROM DEVICE" else "REMOVE WALLET FROM THIS DEVICE",
                    color = FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showWipeConfirmDialog) {
        val wipeTitle = if (accountCount > 1) "REMOVE ACTIVE ACCOUNT?" else "WIPE LOCAL WALLET VAULT?"
        val wipeBody = if (accountCount > 1) {
            "This permanently removes \"$walletName\" from Android Keystore on this device. Your other ${accountCount - 1} wallet account(s) stay untouched. Without your $wordCount-word backup phrase, funds in \"$walletName\" cannot be recovered."
        } else {
            "This permanently wipes \"$walletName\" (your last remaining Main Wallet account) from Android Keystore on this device. Without your $wordCount-word backup phrase, your ML, tokens, and BTC cannot be recovered."
        }
        DestructiveTypedConfirmDialog(
            title = wipeTitle,
            warningBody = wipeBody,
            acknowledgeCheckboxText = "I have written down and verified the $wordCount-word recovery phrase for \"$walletName\" offline.",
            requiredKeyword = "WIPE",
            confirmButtonLabel = "HOLD TO WIPE VAULT",
            holdDurationMs = AccidentalTapGuardDefaults.CRITICAL_HOLD_DURATION_MS,
            isBusy = isWiping,
            errorMessage = wipeAuthError,
            confirmButtonTestTag = "wallet_security_confirm_wipe_btn",
            keywordInputTestTag = "wallet_security_wipe_keyword_input",
            checkboxTestTag = "wallet_security_wipe_checkbox",
            onDismiss = {
                if (!isWiping) {
                    showWipeConfirmDialog = false
                    wipeAuthError = null
                }
            },
            onConfirm = {
                if (isWiping) return@DestructiveTypedConfirmDialog
                isWiping = true
                wipeAuthError = null
                InAppAuthPromptGuard.authenticateGuarded(
                    context = context,
                    title = "Wipe Local Wallet Vault",
                    subtitle = "Authenticate to permanently remove \"$walletName\" from this device",
                    onSuccess = {
                        isWiping = false
                        revealedMnemonic = null
                        showWipeConfirmDialog = false
                        onWipeWallet()
                        onDismiss()
                    },
                    onError = { err ->
                        isWiping = false
                        wipeAuthError = err
                    }
                )
            }
        )
    }
}

@Composable
private fun ConfirmRow(label: String, value: String, valueColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = TextMuted, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text(value, color = valueColor, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp, softWrap = true)
    }
}

@Composable
private fun AssetPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) NeonCyan.copy(alpha = 0.22f) else SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) NeonCyan else BorderSubtle),
        modifier = Modifier.defaultMinSize(minHeight = 44.dp).clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                color = if (selected) NeonCyan else TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = Int.MAX_VALUE
            )
        }
    }
}

@Composable
private fun walletFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NeonCyan,
    unfocusedBorderColor = BorderSubtle,
    focusedContainerColor = ObsidianBackground,
    unfocusedContainerColor = ObsidianBackground,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)
