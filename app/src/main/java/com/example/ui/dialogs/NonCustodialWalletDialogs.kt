package com.example.ui.dialogs

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.ui.components.ClearSecretsOnBackgroundEffect
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.LocalSecureDialogPolicy
import com.example.ui.components.SecureScreenEffect
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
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
    onConfirmCreate: (mnemonic: String, passphrase: String?, walletName: String, backupVerified: Boolean) -> Unit
) {
    BackHandler { onDismiss() }
    SecureScreenEffect(enabled = true)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var wordCount by remember { mutableIntStateOf(12) }
    var generatedPhrase by remember(wordCount) {
        mutableStateOf(Bip39MnemonicEngine.generateMnemonic(wordCount))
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

    // P0-11: Clear newly generated recovery phrase when backgrounded so secrets are never left in memory/Recents.
    ClearSecretsOnBackgroundEffect {
        generatedPhrase = ""
        passphrase = ""
        verifyWordA = ""
        verifyWordB = ""
        if (!isSubmitting) {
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
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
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
                IconButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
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
                                .clickable { wordCount = cnt }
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
                            .clickable { generatedPhrase = Bip39MnemonicEngine.generateMnemonic(wordCount) }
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
                        text = "Write these $wordCount words down offline in order. Your phrase is encrypted in Android Keystore and never leaves this device.",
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
                    colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = ObsidianBackground),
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
                        onClick = { step = 0 },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("BACK", color = TextSecondary, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        enabled = !isSubmitting && words.size >= 12,
                        onClick = {
                            if (isSubmitting) return@Button
                            val expectedA = words.getOrNull(checkIdxA).orEmpty()
                            val expectedB = words.getOrNull(checkIdxB).orEmpty()
                            val okA = expectedA.isNotEmpty() && verifyWordA.trim().equals(expectedA, ignoreCase = true)
                            val okB = expectedB.isNotEmpty() && verifyWordB.trim().equals(expectedB, ignoreCase = true)
                            if (!okA || !okB) {
                                verifyError = "Words do not match your generated recovery phrase."
                            } else {
                                isSubmitting = true
                                val phraseToSave = generatedPhrase
                                val passToSave = passphrase.ifEmpty { null }
                                val nameToSave = walletName
                                generatedPhrase = ""
                                passphrase = ""
                                verifyWordA = ""
                                verifyWordB = ""
                                onConfirmCreate(phraseToSave, passToSave, nameToSave, true)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = ObsidianBackground),
                        modifier = Modifier.weight(1.4f).defaultMinSize(minHeight = 48.dp).testTag("create_wallet_finalize_btn")
                    ) {
                        Text("CREATE VAULT", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportWalletBottomSheet(
    onDismiss: () -> Unit,
    onConfirmImport: (mnemonic: String, passphrase: String?, walletName: String) -> Unit
) {
    BackHandler { onDismiss() }
    SecureScreenEffect(enabled = true)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var rawMnemonic by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var showImportPassphrase by remember { mutableStateOf(false) }
    var walletName by remember { mutableStateOf("Main Account") }
    val validation = remember(rawMnemonic) { Bip39MnemonicEngine.validateMnemonic(rawMnemonic) }

    ClearSecretsOnBackgroundEffect {
        rawMnemonic = ""
        passphrase = ""
    }
    DisposableEffect(Unit) {
        onDispose {
            rawMnemonic = ""
            passphrase = ""
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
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
                IconButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Text(
                text = "Enter your 12-word or 24-word recovery phrase to restore your Mintlayer (ML) and Bitcoin (BTC) balances. Your phrase is encrypted locally on your device.",
                color = TextSecondary,
                fontSize = 13.sp
            )

            OutlinedTextField(
                value = rawMnemonic,
                onValueChange = { rawMnemonic = it },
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
                label = { Text("Wallet Label", color = TextSecondary) },
                singleLine = true,
                colors = walletFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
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

            Button(
                enabled = validation.isValid,
                onClick = {
                    val phraseToImport = validation.normalizedPhrase
                    val passToImport = passphrase.ifEmpty { null }
                    val labelToImport = walletName
                    rawMnemonic = ""
                    passphrase = ""
                    onConfirmImport(phraseToImport, passToImport, labelToImport)
                },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBackground),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 50.dp)
                    .testTag("import_wallet_confirm_btn")
            ) {
                Text("IMPORT & SCAN WALLET BALANCES", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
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
        properties = ModalBottomSheetProperties(securePolicy = LocalSecureDialogPolicy.current),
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
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Mintlayer Receive Address", address))
                        Toast.makeText(context, "Copied full Mainnet address", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = ObsidianBackground),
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
    SecureScreenEffect(enabled = true)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target -> !isWorking || target != SheetValue.Hidden }
    )

    val selectedToken = remember(selectedAssetKey, snapshot.tokenHoldings) {
        snapshot.tokenHoldings.firstOrNull { it.tokenId == selectedAssetKey }
    }
    val addrValidation = remember(recipientInput) { MintlayerBech32mCodec.validate(recipientInput) }

    ModalBottomSheet(
        onDismissRequest = { if (!isWorking) onDismiss() },
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(
            securePolicy = SecureFlagPolicy.SecureOn,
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
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBackground),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("VIEW TRANSACTION DETAILS", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                    }
                }

                preparedPlan != null -> {
                    val plan = preparedPlan!!
                    val assetLabel = when (val req = plan.assetRequest) {
                        is SendAssetRequest.NativeMl -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, 11)} ML"
                        is SendAssetRequest.Mls01TokenOrNft -> "${com.example.wallet.WalletAssetHolding.formatAtomsWithDecimals(req.amountAtoms, req.decimals)} ${req.symbol}"
                    }
                    val canonicalTokenId = (plan.assetRequest as? SendAssetRequest.Mls01TokenOrNft)?.tokenId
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
                        Button(
                            enabled = !isWorking,
                            onClick = {
                                if (isWorking) return@Button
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
                            colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = ObsidianBackground),
                            modifier = Modifier.weight(1.5f).defaultMinSize(minHeight = 48.dp).testTag("send_biometric_sign_btn")
                        ) {
                            if (isWorking) {
                                CircularProgressIndicator(color = ObsidianBackground, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            } else {
                                Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("SIGN & BROADCAST", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                            }
                        }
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

                    if (selectedToken != null) {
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
                        Text(
                            text = if (addrValidation.isValidMainnet) "✓ Valid Mainnet Bech32m address" else addrValidation.diagnosticMessage,
                            color = if (addrValidation.isValidMainnet) MintlayerGreen else FieryRed,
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
                            enabled = !isWorking && selectedToken?.isNft != true,
                            label = { Text("Amount (${selectedToken?.symbol ?: "ML"})", color = TextSecondary) },
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 15.sp),
                            colors = walletFieldColors(),
                            modifier = Modifier.weight(1f).testTag("send_amount_input")
                        )
                        if (selectedToken?.isNft != true) {
                            OutlinedButton(
                                enabled = !isWorking,
                                onClick = {
                                    amountInput = if (selectedToken == null) {
                                        val coinUtxos = snapshot.spendableUtxos.count { it.tokenId.isNullOrBlank() && it.coinAtoms > BigInteger.ZERO }.coerceAtLeast(1)
                                        computeFeeSafeMlAmountText(
                                            spendableMlAtoms = snapshot.spendableMlAtoms,
                                            spendableCoinUtxoCount = coinUtxos,
                                            fractionNumerator = 1L,
                                            fractionDenominator = 1L
                                        )
                                    } else {
                                        selectedToken.formatSpendable()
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

                    Button(
                        enabled = !isWorking && addrValidation.isValidMainnet && amountInput.isNotBlank(),
                        onClick = {
                            errorMsg = null
                            val req = if (selectedToken == null) {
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
                                val atoms = if (selectedToken.isNft) {
                                    BigInteger.ONE
                                } else {
                                    MintlayerTransactionBuilder.parseStrictTokenToAtoms(amountInput, selectedToken.decimals).getOrElse { err ->
                                        errorMsg = err.message ?: "Enter a valid ${selectedToken.symbol} amount."
                                        return@Button
                                    }
                                }
                                if (atoms <= BigInteger.ZERO) {
                                    errorMsg = "Enter a valid ${selectedToken.symbol} amount greater than 0."
                                    return@Button
                                }
                                SendAssetRequest.Mls01TokenOrNft(
                                    tokenId = selectedToken.tokenId,
                                    symbol = selectedToken.symbol,
                                    decimals = selectedToken.decimals,
                                    amountAtoms = atoms,
                                    isNft = selectedToken.isNft
                                )
                            }
                            isWorking = true
                            onPreparePlan(recipientInput.trim(), req) { res ->
                                isWorking = false
                                res.onSuccess { plan -> preparedPlan = plan }
                                    .onFailure { e -> errorMsg = e.message ?: "Unable to build transaction." }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = ObsidianBackground),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp).testTag("send_review_btn")
                    ) {
                        if (isWorking) {
                            CircularProgressIndicator(color = ObsidianBackground, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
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
    requiresHardwareCryptoObject: Boolean = false,
    onPrepareDecryptCipher: (() -> Result<PreparedVaultDecryptCipher>)? = null,
    onRevealPhraseWithCipher: ((unlockedCipher: Cipher?, onResult: (Result<String>) -> Unit) -> Unit)? = null
) {
    BackHandler { onDismiss() }
    SecureScreenEffect(enabled = true)
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var revealedMnemonic by remember { mutableStateOf<String?>(null) }
    var revealError by remember { mutableStateOf<String?>(null) }
    var confirmWipe by remember { mutableStateOf(false) }

    ClearSecretsOnBackgroundEffect {
        revealedMnemonic = null
        confirmWipe = false
    }

    DisposableEffect(Unit) {
        onDispose {
            revealedMnemonic = null
            confirmWipe = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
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
                IconButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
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
                Button(
                    onClick = {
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
                                    res.onSuccess { phrase -> revealedMnemonic = phrase }
                                        .onFailure { e -> revealError = e.message ?: "Failed to unlock vault." }
                                }
                                if (onRevealPhraseWithCipher != null) {
                                    onRevealPhraseWithCipher(unlockedCipher, handleResult)
                                } else {
                                    onRevealPhrase(handleResult)
                                }
                            },
                            onError = { err -> revealError = err }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WhaleGold, contentColor = ObsidianBackground),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("REVEAL RECOVERY PHRASE", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                }
            } else {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, WhaleGold, RoundedCornerShape(10.dp))
                        .padding(10.dp),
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

            HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

            if (!confirmWipe) {
                OutlinedButton(
                    onClick = { confirmWipe = true },
                    border = BorderStroke(1.dp, FieryRed.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("REMOVE WALLET FROM THIS DEVICE", color = FieryRed, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(FieryRed.copy(alpha = 0.14f))
                        .border(1.dp, FieryRed, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = FieryRed)
                        Text("Confirm permanent local wipe?", color = FieryRed, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    Text("Ensure your BIP-39 phrase is backed up offline before wiping Android Keystore.", color = TextSecondary, fontSize = 13.sp)
                    Button(
                        onClick = {
                            revealError = null
                            InAppAuthPromptGuard.authenticateGuarded(
                                context = context,
                                title = "Wipe Local Wallet Vault",
                                subtitle = "Authenticate to permanently remove this wallet from your device",
                                onSuccess = {
                                    revealedMnemonic = null
                                    onWipeWallet()
                                    onDismiss()
                                },
                                onError = { err ->
                                    revealError = err
                                }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = FieryRed, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("YES — WIPE LOCAL VAULT", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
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
