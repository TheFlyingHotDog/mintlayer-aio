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
import androidx.compose.material.icons.filled.Lock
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
import com.example.ui.components.DestructiveTypedConfirmDialog
import com.example.ui.components.HoldToConfirmButton
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.SecretInputSecurityScope
import com.example.ui.components.SecretScreenLifecycleEffect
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
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.example.wallet.PassphraseInputPolicy
import com.example.wallet.PreparedSendTransactionPlan
import com.example.wallet.PreparedVaultDecryptCipher
import com.example.wallet.RevealedVaultSecret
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
    var confirmPassphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }
    var showConfirmPassphrase by remember { mutableStateOf(false) }
    var passphraseControlNotice by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(0) } // 0 = show words, 1 = verify randomized words
    val words = remember(generatedPhrase) { generatedPhrase.split(' ').filter { it.isNotBlank() } }
    val checkIndices = remember(generatedPhrase) {
        Bip39MnemonicEngine.pickRandomVerificationIndices(words.size)
    }
    var verifyWordA by remember { mutableStateOf("") }
    var verifyWordB by remember { mutableStateOf("") }
    var verifyWordC by remember { mutableStateOf("") }
    var verifyError by remember { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var pendingPhraseAction by remember { mutableStateOf<Int?>(null) } // null=none, 0=regenerate, 12/24=switch wordCount
    var pendingClearIfAuthFails by remember { mutableStateOf(false) }
    var pendingClearAfterScreenOff by remember { mutableStateOf(false) }
    val passphraseHazards = remember(passphrase) { PassphraseInputPolicy.detectHazards(passphrase) }
    val passphraseConfirmed = passphrase.isEmpty() || confirmPassphrase == passphrase

    fun clearAllSecretState() {
        generatedPhrase = ""
        passphrase = ""
        confirmPassphrase = ""
        showPassphrase = false
        showConfirmPassphrase = false
        passphraseControlNotice = false
        verifyWordA = ""
        verifyWordB = ""
        verifyWordC = ""
        verifyError = null
        showDiscardConfirm = false
        pendingPhraseAction = null
    }

    fun requestSafeDismiss() {
        if (isSubmitting) return
        if (generatedPhrase.isNotBlank() || passphrase.isNotEmpty()) {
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
                if (generatedPhrase.isNotBlank() || passphrase.isNotEmpty()) {
                    showDiscardConfirm = true
                    return@rememberModalBottomSheetState false
                }
            }
            true
        }
    )

    LaunchedEffect(isSubmitting, pendingClearAfterScreenOff) {
        if (!isSubmitting && pendingClearAfterScreenOff) {
            pendingClearAfterScreenOff = false
            pendingClearIfAuthFails = false
            clearAllSecretState()
            onDismiss()
        }
    }

    // F-7: Clear newly generated recovery phrase & passphrase on background/screen-off, and defer
    // cleanup when ON_STOP / ACTION_SCREEN_OFF interrupts an active BiometricPrompt / PIN session.
    SecretScreenLifecycleEffect(
        onPause = {
            showPassphrase = false
            showConfirmPassphrase = false
            if (!isSubmitting && !InAppAuthPromptGuard.isPromptActive()) {
                clearAllSecretState()
                onDismiss()
            }
        },
        onStop = {
            showPassphrase = false
            showConfirmPassphrase = false
            if (isSubmitting || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearIfAuthFails = true
            } else {
                clearAllSecretState()
                onDismiss()
            }
        },
        onScreenOff = {
            showPassphrase = false
            showConfirmPassphrase = false
            if (isSubmitting || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearAfterScreenOff = true
            } else {
                clearAllSecretState()
                onDismiss()
            }
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            clearAllSecretState()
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
        SecretInputSecurityScope {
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
                    enabled = !isSubmitting,
                    label = { Text("Wallet Label", color = TextSecondary) },
                    singleLine = true,
                    colors = walletFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { raw ->
                        val sanitized = PassphraseInputPolicy.sanitizeInput(raw)
                        passphrase = sanitized.value
                        if (sanitized.strippedControlChars) {
                            passphraseControlNotice = true
                        } else if (sanitized.value.isEmpty()) {
                            passphraseControlNotice = false
                        }
                        if (sanitized.value.isEmpty()) {
                            confirmPassphrase = ""
                        }
                        verifyError = null
                    },
                    enabled = !isSubmitting,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { password() }
                        .testTag("create_wallet_passphrase_input")
                )

                if (passphrase.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(FieryRed.copy(alpha = 0.14f))
                            .border(1.dp, FieryRed.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .testTag("create_wallet_passphrase_warning")
                    ) {
                        Text(
                            text = "PASSPHRASE RECOVERY WARNING: BIP-39 passphrases are case- and space-sensitive. You MUST back up BOTH your $wordCount recovery words AND this exact passphrase offline. If you lose or mistype your passphrase, your funds are permanently unrecoverable.",
                            color = FieryRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 16.sp
                        )
                    }

                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { raw ->
                            val sanitized = PassphraseInputPolicy.sanitizeInput(raw)
                            confirmPassphrase = sanitized.value
                            if (sanitized.strippedControlChars) {
                                passphraseControlNotice = true
                            }
                            verifyError = null
                        },
                        enabled = !isSubmitting,
                        label = { Text("Confirm BIP-39 Passphrase (required)", color = TextSecondary) },
                        singleLine = true,
                        isError = confirmPassphrase.isNotEmpty() && confirmPassphrase != passphrase,
                        visualTransformation = if (showConfirmPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password
                        ),
                        trailingIcon = {
                            IconButton(onClick = { showConfirmPassphrase = !showConfirmPassphrase }) {
                                Icon(
                                    imageVector = if (showConfirmPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showConfirmPassphrase) "Hide confirm passphrase" else "Show confirm passphrase",
                                    tint = TextSecondary
                                )
                            }
                        },
                        colors = walletFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { password() }
                            .testTag("create_wallet_confirm_passphrase_input")
                    )

                    if (!passphraseConfirmed) {
                        Text(
                            text = if (confirmPassphrase.isEmpty()) {
                                "Re-enter your BIP-39 passphrase above to confirm there are no typos."
                            } else {
                                "Passphrases do not match (check capitalization and spaces)."
                            },
                            color = FieryRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("create_wallet_passphrase_mismatch_msg")
                        )
                    }
                }

                if (passphraseHazards.isNotEmpty() || passphraseControlNotice) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(WhaleGold.copy(alpha = 0.14f))
                            .border(1.dp, WhaleGold.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                            .padding(9.dp)
                            .testTag("create_wallet_passphrase_hazard_banner")
                    ) {
                        val noticeLines = buildList {
                            if (passphraseControlNotice) {
                                add("Line breaks and control characters were removed from the passphrase.")
                            }
                            addAll(passphraseHazards)
                        }
                        Text(
                            text = noticeLines.joinToString("\n"),
                            color = WhaleGold,
                            fontSize = 11.5.sp,
                            lineHeight = 15.5.sp
                        )
                    }
                }

                Button(
                    enabled = !isSubmitting && words.size >= 12 && passphraseConfirmed,
                    onClick = {
                        if (!passphraseConfirmed) return@Button
                        showPassphrase = false
                        showConfirmPassphrase = false
                        verifyWordA = ""
                        verifyWordB = ""
                        verifyWordC = ""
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
                val labelsText = checkIndices.joinToString(", ") { "#${it + 1}" }
                Text(
                    text = "Confirm words $labelsText from your backup to lock the vault with Android Keystore.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
                if (passphrase.isNotEmpty()) {
                    Text(
                        text = "Passphrase protection enabled — make sure your exact BIP-39 passphrase is backed up offline alongside your $wordCount words.",
                        color = WhaleGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                checkIndices.forEachIndexed { slot, wordIdx ->
                    val currentVal = when (slot) {
                        0 -> verifyWordA
                        1 -> verifyWordB
                        else -> verifyWordC
                    }
                    val slotTag = when (slot) {
                        0 -> "create_wallet_verify_a"
                        1 -> "create_wallet_verify_b"
                        else -> "create_wallet_verify_c"
                    }
                    OutlinedTextField(
                        value = currentVal,
                        onValueChange = { updated ->
                            when (slot) {
                                0 -> verifyWordA = updated
                                1 -> verifyWordB = updated
                                else -> verifyWordC = updated
                            }
                            verifyError = null
                        },
                        enabled = !isSubmitting,
                        label = { Text("Word #${wordIdx + 1}", color = TextSecondary) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Password
                        ),
                        colors = walletFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { password() }
                            .testTag(slotTag)
                    )
                }
                verifyError?.let { err ->
                    Text(text = err, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !isSubmitting,
                        onClick = {
                            showPassphrase = false
                            showConfirmPassphrase = false
                            step = 0
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("BACK", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                    }
                    val debouncedFinalize = rememberDebouncedAction {
                        if (isSubmitting) return@rememberDebouncedAction
                        val allMatch = checkIndices.isNotEmpty() && checkIndices.mapIndexed { slot, wordIdx ->
                            val expected = words.getOrNull(wordIdx).orEmpty()
                            val actual = when (slot) {
                                0 -> verifyWordA
                                1 -> verifyWordB
                                else -> verifyWordC
                            }
                            expected.isNotEmpty() && actual.trim().equals(expected, ignoreCase = true)
                        }.all { it }
                        if (!allMatch) {
                            verifyError = "Words do not match your generated recovery phrase."
                        } else if (!passphraseConfirmed) {
                            verifyError = "BIP-39 passphrases do not match."
                        } else {
                            isSubmitting = true
                            pendingClearIfAuthFails = false
                            pendingClearAfterScreenOff = false
                            verifyError = null
                            val phraseToSave = generatedPhrase
                            val passToSave = passphrase.ifEmpty { null }
                            val nameToSave = walletName
                            // Keep phrase intact in state until hardware auth + vault save succeed
                            // so cancelling BiometricPrompt never destroys the user's written seed
                            // unless the device turned off or stopped while auth was in flight.
                            onConfirmCreate(phraseToSave, passToSave, nameToSave, true) { res ->
                                isSubmitting = false
                                res.onSuccess {
                                    pendingClearIfAuthFails = false
                                    pendingClearAfterScreenOff = false
                                    clearAllSecretState()
                                }.onFailure { err ->
                                    if (pendingClearAfterScreenOff || pendingClearIfAuthFails) {
                                        pendingClearAfterScreenOff = false
                                        pendingClearIfAuthFails = false
                                        clearAllSecretState()
                                        onDismiss()
                                    } else {
                                        verifyError = err.message ?: "Unable to secure wallet in Keystore. Your recovery phrase is preserved — try again."
                                    }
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
    }

    pendingPhraseAction?.let { action ->
        val isSwitchCount = action == 12 || action == 24
        SimpleConfirmDialog(
            title = if (isSwitchCount) "SWITCH TO $action-WORD PHRASE?" else "REPLACE RECOVERY PHRASE?",
            body = "Generating a new recovery phrase will permanently replace the words currently displayed and clear any typed passphrase. Any words you already wrote down will no longer match.",
            confirmLabel = if (isSwitchCount) "SWITCH & GENERATE" else "GENERATE NEW PHRASE",
            accentColor = WhaleGold,
            confirmTestTag = "create_wallet_confirm_regenerate_btn",
            onConfirm = {
                val targetCount = if (isSwitchCount) action else wordCount
                wordCount = targetCount
                generatedPhrase = Bip39MnemonicEngine.generateMnemonic(targetCount)
                passphrase = ""
                confirmPassphrase = ""
                showPassphrase = false
                showConfirmPassphrase = false
                passphraseControlNotice = false
                verifyWordA = ""
                verifyWordB = ""
                verifyWordC = ""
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
                clearAllSecretState()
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
    var passphraseControlNotice by remember { mutableStateOf(false) }
    var walletName by remember { mutableStateOf("Main Account") }
    var isSubmitting by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var pendingClearIfAuthFails by remember { mutableStateOf(false) }
    var pendingClearAfterScreenOff by remember { mutableStateOf(false) }
    val validation = remember(rawMnemonic) { Bip39MnemonicEngine.validateMnemonic(rawMnemonic) }
    val passphraseHazards = remember(passphrase) { PassphraseInputPolicy.detectHazards(passphrase) }

    fun clearAllImportSecrets() {
        rawMnemonic = ""
        passphrase = ""
        showImportPassphrase = false
        passphraseControlNotice = false
        showDiscardConfirm = false
    }

    fun requestSafeDismiss() {
        if (isSubmitting) return
        if (rawMnemonic.isNotBlank() || passphrase.isNotEmpty()) {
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
                if (rawMnemonic.isNotBlank() || passphrase.isNotEmpty()) {
                    showDiscardConfirm = true
                    return@rememberModalBottomSheetState false
                }
            }
            true
        }
    )

    LaunchedEffect(isSubmitting, pendingClearAfterScreenOff) {
        if (!isSubmitting && pendingClearAfterScreenOff) {
            pendingClearAfterScreenOff = false
            pendingClearIfAuthFails = false
            clearAllImportSecrets()
            onDismiss()
        }
    }

    SecretScreenLifecycleEffect(
        onPause = {
            showImportPassphrase = false
            if (!isSubmitting && !InAppAuthPromptGuard.isPromptActive()) {
                clearAllImportSecrets()
                onDismiss()
            }
        },
        onStop = {
            showImportPassphrase = false
            if (isSubmitting || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearIfAuthFails = true
            } else {
                clearAllImportSecrets()
                onDismiss()
            }
        },
        onScreenOff = {
            showImportPassphrase = false
            if (isSubmitting || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearAfterScreenOff = true
            } else {
                clearAllImportSecrets()
                onDismiss()
            }
        }
    )
    DisposableEffect(Unit) {
        onDispose {
            clearAllImportSecrets()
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
        SecretInputSecurityScope {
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
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { password() }
                    .testTag("import_wallet_mnemonic_input")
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
                onValueChange = { raw ->
                    val sanitized = PassphraseInputPolicy.sanitizeInput(raw)
                    passphrase = sanitized.value
                    if (sanitized.strippedControlChars) {
                        passphraseControlNotice = true
                    } else if (sanitized.value.isEmpty()) {
                        passphraseControlNotice = false
                    }
                    importError = null
                },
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
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { password() }
                    .testTag("import_wallet_passphrase_input")
            )

            if (passphraseHazards.isNotEmpty() || passphraseControlNotice) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(WhaleGold.copy(alpha = 0.14f))
                        .border(1.dp, WhaleGold.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(9.dp)
                        .testTag("import_wallet_passphrase_hazard_banner")
                ) {
                    val noticeLines = buildList {
                        if (passphraseControlNotice) {
                            add("Line breaks and control characters were removed from the passphrase.")
                        }
                        addAll(passphraseHazards)
                    }
                    Text(
                        text = noticeLines.joinToString("\n"),
                        color = WhaleGold,
                        fontSize = 11.5.sp,
                        lineHeight = 15.5.sp
                    )
                }
            }

            importError?.let { err ->
                Text(text = err, color = FieryRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }

            val debouncedImport = rememberDebouncedAction {
                if (isSubmitting || !validation.isValid) return@rememberDebouncedAction
                isSubmitting = true
                pendingClearIfAuthFails = false
                pendingClearAfterScreenOff = false
                importError = null
                val phraseToImport = validation.normalizedPhrase
                val passToImport = passphrase.ifEmpty { null }
                val labelToImport = walletName
                onConfirmImport(phraseToImport, passToImport, labelToImport) { res ->
                    isSubmitting = false
                    res.onSuccess {
                        pendingClearIfAuthFails = false
                        pendingClearAfterScreenOff = false
                        clearAllImportSecrets()
                    }.onFailure { err ->
                        if (pendingClearAfterScreenOff || pendingClearIfAuthFails) {
                            pendingClearAfterScreenOff = false
                            pendingClearIfAuthFails = false
                            clearAllImportSecrets()
                            onDismiss()
                        } else {
                            importError = err.message ?: "Wallet import was cancelled or failed."
                        }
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
    }

    if (showDiscardConfirm) {
        SimpleConfirmDialog(
            title = "DISCARD TYPED PHRASE?",
            body = "Closing now will clear the recovery phrase you entered.",
            confirmLabel = "DISCARD",
            accentColor = WhaleGold,
            confirmTestTag = "import_wallet_confirm_discard_btn",
            onConfirm = {
                clearAllImportSecrets()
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
    val recipientHrpLower = addrValidation.hrp.lowercase(Locale.US)
    val isUnsupportedScriptHashRecipient = recipientHrpLower in MintlayerBech32mCodec.SCRIPT_HASH_HRPS
    val isValidSendRecipient = addrValidation.isValidMainnet &&
        recipientHrpLower in MintlayerBech32mCodec.SENDABLE_MAINNET_ADDRESS_HRPS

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
                            isUnsupportedScriptHashRecipient ->
                                "Payments to script-hash destinations (${recipientHrpLower}1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                            addrValidation.isValidMainnet ->
                                "Unsupported recipient prefix (${recipientHrpLower}1...). Enter a spendable wallet destination (mtc1..., mptc1..., or mmtc1...)."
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
                                errorMsg = if (isUnsupportedScriptHashRecipient) {
                                    "Payments to script-hash destinations (${recipientHrpLower}1...) are not supported in Mintlayer Core v1.5.2+ because script-hash outputs cannot currently be spent."
                                } else {
                                    "Enter a valid spendable Mainnet wallet address (mtc1..., mptc1..., or mmtc1...)."
                                }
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
    hasPassphrase: Boolean = false,
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onRevealPhraseWithCipher: ((unlockedCipher: Cipher?, onResult: (Result<String>) -> Unit) -> Unit)? = null,
    onRevealSecretWithCipher: ((unlockedCipher: Cipher?, onResult: (Result<RevealedVaultSecret>) -> Unit) -> Unit)? = null,
    canUpgradeHardwareAuth: Boolean = false,
    onPrepareEncryptCipher: (() -> Result<Cipher>)? = null,
    onUpgradeToHardwareAuth: ((unlockedEncryptCipher: Cipher, onResult: (Result<String>) -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var revealedMnemonic by remember { mutableStateOf<String?>(null) }
    var revealedPassphrase by remember { mutableStateOf<String?>(null) }
    var showRevealedPassphrase by remember { mutableStateOf(false) }
    var verifyPassphraseInput by remember { mutableStateOf("") }
    var revealError by remember { mutableStateOf<String?>(null) }
    var isRevealing by remember { mutableStateOf(false) }
    var isUpgradingHw by remember { mutableStateOf(false) }
    var hwUpgradeStatus by remember { mutableStateOf<String?>(null) }
    var hwUpgradedLocally by remember { mutableStateOf(false) }
    var showWipeConfirmDialog by remember { mutableStateOf(false) }
    var isWiping by remember { mutableStateOf(false) }
    var wipeAuthError by remember { mutableStateOf<String?>(null) }
    var pendingClearIfAuthFails by remember { mutableStateOf(false) }
    var screenOffDuringAuth by remember { mutableStateOf(false) }
    val anyAuthBusy = isRevealing || isWiping || isUpgradingHw

    fun clearRevealedSecrets() {
        revealedMnemonic = null
        revealedPassphrase = null
        showRevealedPassphrase = false
        verifyPassphraseInput = ""
    }

    BackHandler { if (!anyAuthBusy) onDismiss() }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !anyAuthBusy || target != SheetValue.Hidden }
    )

    // Auto-hide revealed recovery phrase & passphrase after 60 seconds to prevent shoulder-surfing exposure.
    LaunchedEffect(revealedMnemonic) {
        if (revealedMnemonic != null) {
            delay(60_000L)
            clearRevealedSecrets()
        }
    }

    LaunchedEffect(anyAuthBusy, screenOffDuringAuth) {
        if (!anyAuthBusy && screenOffDuringAuth) {
            screenOffDuringAuth = false
            pendingClearIfAuthFails = false
            clearRevealedSecrets()
            showWipeConfirmDialog = false
        }
    }

    // F-7: Unconditionally clear revealed secrets on ON_PAUSE/ON_STOP/ACTION_SCREEN_OFF, and
    // dismiss modal confirmations when auth ends after backgrounding/screen-off.
    SecretScreenLifecycleEffect(
        onPause = {
            clearRevealedSecrets()
            if (!anyAuthBusy && !InAppAuthPromptGuard.isPromptActive()) {
                showWipeConfirmDialog = false
            }
        },
        onStop = {
            clearRevealedSecrets()
            if (anyAuthBusy || InAppAuthPromptGuard.isPromptActive()) {
                pendingClearIfAuthFails = true
            } else {
                showWipeConfirmDialog = false
            }
        },
        onScreenOff = {
            clearRevealedSecrets()
            if (anyAuthBusy || InAppAuthPromptGuard.isPromptActive()) {
                screenOffDuringAuth = true
            } else {
                showWipeConfirmDialog = false
            }
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            clearRevealedSecrets()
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
        SecretInputSecurityScope {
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

            if (hasPassphrase) {
                Surface(
                    color = WhaleGold.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wallet_security_passphrase_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = WhaleGold,
                            modifier = Modifier.size(16.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "PASSPHRASE PROTECTED",
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.5.sp
                            )
                            Text(
                                text = "This vault uses a BIP-39 passphrase. Restoring funds requires BOTH your $wordCount words AND exact passphrase.",
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }

            if (revealedMnemonic == null) {
                Text(
                    text = if (hasPassphrase) {
                        "Make sure no one can see your screen. Press and hold below, then authenticate to reveal your $wordCount recovery words and verify your BIP-39 passphrase."
                    } else {
                        "Make sure no one can see your screen. Press and hold below, then authenticate to reveal your $wordCount recovery words."
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
                HoldToConfirmButton(
                    text = if (hasPassphrase) "HOLD TO REVEAL PHRASE & PASSPHRASE" else "HOLD TO REVEAL PHRASE",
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
                        pendingClearIfAuthFails = false
                        screenOffDuringAuth = false
                        revealError = null
                        InAppAuthPromptGuard.authenticateForVaultOperationGuarded(
                            context = context,
                            title = "Reveal Recovery Phrase",
                            subtitle = if (hasPassphrase) {
                                "Authenticate to view your encrypted BIP-39 seed words & passphrase"
                            } else {
                                "Authenticate to view your encrypted BIP-39 seed words"
                            },
                            requiresHardwareCryptoObject = requiresHardwareCryptoObject,
                            prepareDecryptCipher = {
                                onPrepareDecryptCipher?.invoke()
                                    ?: Result.failure(IllegalStateException("Hardware decryption cipher provider is not configured."))
                            },
                            onSuccess = { unlockedCipher ->
                                val deliverSecret: (Result<RevealedVaultSecret>) -> Unit = { res ->
                                    isRevealing = false
                                    val stillResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                    if (!stillResumed || screenOffDuringAuth) {
                                        screenOffDuringAuth = false
                                        pendingClearIfAuthFails = false
                                        clearRevealedSecrets()
                                    } else {
                                        pendingClearIfAuthFails = false
                                        res.onSuccess { secret ->
                                            revealedMnemonic = secret.mnemonic
                                            revealedPassphrase = secret.passphrase
                                            showRevealedPassphrase = false
                                            verifyPassphraseInput = ""
                                        }.onFailure { e ->
                                            revealError = e.message ?: "Failed to unlock vault."
                                        }
                                    }
                                }
                                if (onRevealSecretWithCipher != null) {
                                    onRevealSecretWithCipher(unlockedCipher, deliverSecret)
                                } else if (onRevealPhraseWithCipher != null) {
                                    onRevealPhraseWithCipher(unlockedCipher) { res ->
                                        deliverSecret(res.map { RevealedVaultSecret(it, null) })
                                    }
                                } else {
                                    onRevealPhrase { res ->
                                        deliverSecret(res.map { RevealedVaultSecret(it, null) })
                                    }
                                }
                            },
                            onError = { err ->
                                isRevealing = false
                                if (screenOffDuringAuth || pendingClearIfAuthFails) {
                                    screenOffDuringAuth = false
                                    pendingClearIfAuthFails = false
                                    clearRevealedSecrets()
                                }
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
                        onClick = { clearRevealedSecrets() },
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

                if (hasPassphrase || !revealedPassphrase.isNullOrEmpty()) {
                    val actualPass = revealedPassphrase.orEmpty()
                    val revealedHazards = remember(actualPass) { PassphraseInputPolicy.detectHazards(actualPass) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ObsidianBackground)
                            .border(1.dp, WhaleGold.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .testTag("wallet_security_revealed_passphrase_section"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (actualPass.isNotEmpty()) {
                                    "BIP-39 PASSPHRASE (${actualPass.length} CHARS)"
                                } else {
                                    "BIP-39 PASSPHRASE SET"
                                },
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 11.5.sp
                            )
                            if (actualPass.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { showRevealedPassphrase = !showRevealedPassphrase },
                                    border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 34.dp)
                                        .testTag("wallet_security_toggle_passphrase_btn")
                                ) {
                                    Icon(
                                        imageVector = if (showRevealedPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = null,
                                        tint = WhaleGold,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (showRevealedPassphrase) "HIDE" else "REVEAL",
                                        color = WhaleGold,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        if (actualPass.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SurfaceElevated)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (showRevealedPassphrase) actualPass else "•".repeat(actualPass.length.coerceIn(8, 24)),
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier
                                        .then(if (showRevealedPassphrase) Modifier.semantics { password() } else Modifier)
                                        .testTag("wallet_security_revealed_passphrase_value")
                                )
                            }
                            if (showRevealedPassphrase && revealedHazards.isNotEmpty()) {
                                Text(
                                    text = revealedHazards.joinToString("\n"),
                                    color = WhaleGold,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                            OutlinedTextField(
                                value = verifyPassphraseInput,
                                onValueChange = { raw ->
                                    verifyPassphraseInput = PassphraseInputPolicy.sanitizeInput(raw).value
                                },
                                label = { Text("Verify your passphrase backup (optional)", color = TextSecondary) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    autoCorrectEnabled = false,
                                    keyboardType = KeyboardType.Password
                                ),
                                colors = walletFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { password() }
                                    .testTag("wallet_security_verify_passphrase_input")
                            )
                            if (verifyPassphraseInput.isNotEmpty()) {
                                val matches = verifyPassphraseInput == actualPass
                                Text(
                                    text = if (matches) {
                                        "✓ Passphrase matches your encrypted vault"
                                    } else {
                                        "✗ Passphrase does not match (check capitalization and spaces)"
                                    },
                                    color = if (matches) MintlayerGreen else FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.testTag("wallet_security_verify_passphrase_result")
                                )
                            }
                        } else {
                            Text(
                                text = "This vault is protected by a BIP-39 passphrase. Ensure your exact passphrase is backed up offline.",
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp
                            )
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
                                // F-7: Clear revealed secrets BEFORE launching Hardware Upgrade prompt.
                                clearRevealedSecrets()
                                isUpgradingHw = true
                                pendingClearIfAuthFails = false
                                screenOffDuringAuth = false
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
                                            pendingClearIfAuthFails = false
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
                                        pendingClearIfAuthFails = false
                                        screenOffDuringAuth = false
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
                    // F-7: Clear revealed secrets BEFORE opening Wipe confirmation dialog.
                    clearRevealedSecrets()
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
    }

    if (showWipeConfirmDialog) {
        val wipeTitle = if (accountCount > 1) "REMOVE ACTIVE ACCOUNT?" else "WIPE LOCAL WALLET VAULT?"
        val backupTargetPhrase = if (hasPassphrase) {
            "your $wordCount-word backup phrase AND exact BIP-39 passphrase"
        } else {
            "your $wordCount-word backup phrase"
        }
        val wipeBody = if (accountCount > 1) {
            "This permanently removes \"$walletName\" from Android Keystore on this device. Your other ${accountCount - 1} wallet account(s) stay untouched. Without $backupTargetPhrase, funds in \"$walletName\" cannot be recovered."
        } else {
            "This permanently wipes \"$walletName\" (your last remaining Main Wallet account) from Android Keystore on this device. Without $backupTargetPhrase, your ML, tokens, and BTC cannot be recovered."
        }
        val passphraseRiskBanner = if (hasPassphrase) {
            "PASSPHRASE-PROTECTED WALLET: \"$walletName\" uses a BIP-39 passphrase. Restoring funds requires BOTH your $wordCount recovery words AND exact passphrase."
        } else {
            null
        }
        val ackText = if (hasPassphrase) {
            "I have written down and verified BOTH the $wordCount-word recovery phrase AND the exact BIP-39 passphrase for \"$walletName\" offline."
        } else {
            "I have written down and verified the $wordCount-word recovery phrase for \"$walletName\" offline."
        }
        DestructiveTypedConfirmDialog(
            title = wipeTitle,
            warningBody = wipeBody,
            extraRiskBanner = passphraseRiskBanner,
            acknowledgeCheckboxText = ackText,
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
                clearRevealedSecrets()
                isWiping = true
                pendingClearIfAuthFails = false
                screenOffDuringAuth = false
                wipeAuthError = null
                InAppAuthPromptGuard.authenticateGuarded(
                    context = context,
                    title = "Wipe Local Wallet Vault",
                    subtitle = "Authenticate to permanently remove \"$walletName\" from this device",
                    onSuccess = {
                        isWiping = false
                        pendingClearIfAuthFails = false
                        screenOffDuringAuth = false
                        clearRevealedSecrets()
                        showWipeConfirmDialog = false
                        onWipeWallet()
                        onDismiss()
                    },
                    onError = { err ->
                        isWiping = false
                        if (screenOffDuringAuth || pendingClearIfAuthFails) {
                            screenOffDuringAuth = false
                            pendingClearIfAuthFails = false
                            showWipeConfirmDialog = false
                            wipeAuthError = null
                        } else {
                            wipeAuthError = err
                        }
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
