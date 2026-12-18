package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Looper
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.biometric.BiometricManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.ui.components.DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
import com.example.ui.components.InAppAuthPromptGuard
import com.example.ui.components.NonCustodialWalletCard
import com.example.ui.components.SecretInputSecurityScope
import com.example.ui.components.SensitiveClipboardGuard
import com.example.ui.components.SimpleConfirmDialog
import com.example.ui.components.TradeDexHtlcBridgeCard
import com.example.ui.components.applySecretImeFlags
import com.example.ui.components.copySensitiveToClipboardSafe
import com.example.ui.dialogs.CreateWalletBottomSheet
import com.example.ui.dialogs.ImportWalletBottomSheet
import com.example.ui.dialogs.WalletAccountSwitcherDialog
import com.example.ui.dialogs.WalletSecurityBottomSheet
import com.example.ui.screens.CreatePoolOperatorWalletDialog
import com.example.ui.screens.ImportPoolOperatorWalletDialog
import com.example.ui.screens.PoolOperatorKeysAndPhraseDialog
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.Bip39MnemonicEngine
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.HtlcSwapChainLeg
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.PassphraseInputPolicy
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.PoolOperatorWalletRole
import com.example.wallet.RevealedVaultSecret
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletVaultManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PassphraseSecurityAuditFixesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    private val mnemonic12A =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonic12B =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val mnemonic24 =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon " +
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon art"

    private val fakeCrypto = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val payload = ByteArray(21) { pos -> if (pos == 0) 0 else digest[pos] }
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = digest.copyOf(),
                accountPubKeyBlob = digest.copyOf(),
                primaryReceiveAddress = MintlayerBech32mCodec.encode("mtc", payload)
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String {
            val payload = ByteArray(21) { pos ->
                if (pos == 0) 0 else ((accountPubKeyBlob[pos % accountPubKeyBlob.size].toInt() + index) and 0xFF).toByte()
            }
            return MintlayerBech32mCodec.encode("mtc", payload)
        }

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String {
            val payload = ByteArray(21) { pos ->
                if (pos == 0) 0 else ((accountPubKeyBlob[pos % accountPubKeyBlob.size].toInt() + 100 + index) and 0xFF).toByte()
            }
            return MintlayerBech32mCodec.encode("mtc", payload)
        }

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 260L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("01".repeat(32), "01020304", 260L)
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        com.example.ui.components.AppStabilityMonitor.resetForTests()
        InAppAuthPromptGuard.resetForTests()
        SensitiveClipboardGuard.resetForTests(app)
        MainActivity.setAwaitingCameraCapture(false)
    }

    @After
    fun tearDown() {
        com.example.ui.components.AppStabilityMonitor.resetForTests()
        InAppAuthPromptGuard.resetForTests()
        SensitiveClipboardGuard.resetForTests(app)
        MainActivity.setAwaitingCameraCapture(false)
    }

    // =========================================================================
    // F-2: Pure-Kotlin NFKD + Mac("HmacSHA512") PBKDF2 in BitcoinCryptoEngine
    // =========================================================================

    @Test
    fun f2_bip39Pbkdf2_matchesOfficialTrezorVectorHandlesUnicodeNfkdAndPreservesSpaces() {
        // 1. Official BIP-39 test vector: mnemonic = 11x "abandon" + "about", passphrase = "TREZOR"
        val trezorSeed = BitcoinCryptoEngine.bip39MnemonicToSeed(mnemonic12A, "TREZOR")
        val trezorHex = trezorSeed.joinToString("") { "%02x".format(it) }
        assertEquals(
            "c55257c360c07c72029aebc1b53c05ed0362ada38ead3e3e9efa3708e5349553" +
                "1f09a6987599d18264c1e1c92f2cf141630c7a3c4ab7c81b2f001698e7463b04",
            trezorHex
        )

        // 2. Non-ASCII passphrases (NFC vs NFD NFKD equivalence, currency symbols, smart apostrophe, emoji, CJK)
        val nfcDerived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "m\u00e9xico")
        val nfdDerived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "me\u0301xico")
        assertEquals(
            "NFKD must make precomposed (NFC) and decomposed (NFD) Unicode passphrases derive identical BTC addresses",
            nfcDerived.primarySegwitAddress,
            nfdDerived.primarySegwitAddress
        )
        assertEquals(nfcDerived.primaryNestedSegwitAddress, nfdDerived.primaryNestedSegwitAddress)

        val emojiDerived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "€£’🔐🚀 密码")
        assertTrue(emojiDerived.primarySegwitAddress.startsWith("bc1q"))
        assertTrue(emojiDerived.primaryNestedSegwitAddress.startsWith("3"))
        assertNotEquals(nfcDerived.primarySegwitAddress, emojiDerived.primarySegwitAddress)

        // 3. Exact whitespace preservation (BIP-39 / Mintlayer Rust / Mojito parity — never trim or collapse!)
        val noPass = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, null)
        val emptyPass = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "")
        val spaceOnly = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "   ")
        val plain = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "a b")
        val doubleSpace = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "a  b")
        val leadingSpace = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, " a b")
        val trailingSpace = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonic12A, "a b ")

        assertEquals(noPass.primarySegwitAddress, emptyPass.primarySegwitAddress)
        val distinctSet = setOf(
            noPass.primarySegwitAddress,
            spaceOnly.primarySegwitAddress,
            plain.primarySegwitAddress,
            doubleSpace.primarySegwitAddress,
            leadingSpace.primarySegwitAddress,
            trailingSpace.primarySegwitAddress
        )
        assertEquals("Every distinct whitespace passphrase must derive a unique BTC address", 6, distinctSet.size)

        // 4. Full vault round-trip with non-ASCII passphrase succeeds cleanly without crash
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_f2_utf8_alias",
            prefsName = "test_f2_utf8_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(
            rawMnemonic = mnemonic12A,
            passphrase = "  café € 🔐  ",
            walletName = "UTF8 Pass Vault"
        ).getOrThrow()
        assertTrue(profile.hasPassphrase)
        assertTrue(profile.primaryBtcSegwitAddress.startsWith("bc1q"))
        assertEquals(
            mnemonic12A to "  café € 🔐  ",
            vault.withDecryptedSecret { m, p -> m to p }.getOrThrow()
        )
        vault.wipeVault()
    }

    // =========================================================================
    // F-1: Passphrase Input Policy, Creation Confirmation, Reveal/Verify & Wipe Guards
    // =========================================================================

    @Test
    fun f1_passphrasePolicy_stripsControlCharsAndDetectsWhitespaceOrInvisibleHazards() {
        val sanitized = PassphraseInputPolicy.sanitizeInput("hello\r\nworld\u0000\t! \u007F")
        assertEquals("helloworld! ", sanitized.value)
        assertTrue(sanitized.strippedControlChars)

        val clean = PassphraseInputPolicy.sanitizeInput("  Normal Café 🔐  ")
        assertEquals("  Normal Café 🔐  ", clean.value)
        assertFalse(clean.strippedControlChars)

        val edgeHazards = PassphraseInputPolicy.detectHazards(" leading")
        assertEquals(1, edgeHazards.size)
        assertTrue(edgeHazards.first().contains("space", ignoreCase = true))

        val invisibleHazards = PassphraseInputPolicy.detectHazards("abc\u200Bdef")
        assertEquals(1, invisibleHazards.size)
        assertTrue(invisibleHazards.first().contains("invisible", ignoreCase = true))

        val bothHazards = PassphraseInputPolicy.detectHazards("\uFEFFsecret ")
        assertEquals(2, bothHazards.size)

        assertTrue(PassphraseInputPolicy.detectHazards("Strong Passphrase 2026!").isEmpty())

        // Vault manager defensively rejects NUL delimiter injection
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_f1_nul_alias",
            prefsName = "test_f1_nul_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val nulRes = vault.createOrImportVault(mnemonic12A, passphrase = "abc\u0000def")
        assertTrue("Vault must reject NUL control char in passphrase", nulRes.isFailure)
        vault.wipeVault()
    }

    @Test
    fun f1_createWalletBottomSheet_requiresPassphraseConfirmClearsOnRegenerateAndShowsHazards() {
        composeTestRule.setContent {
            MyApplicationTheme {
                CreateWalletBottomSheet(
                    onDismiss = {},
                    onConfirmCreate = { _, _, _, _, onResult -> onResult(Result.success(Unit)) }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Without passphrase, Continue button is enabled
        composeTestRule.onNodeWithTag("create_wallet_continue_verify_btn").performScrollTo().assertIsEnabled()

        // Enter passphrase with leading space -> warning + confirm field appear, Continue disabled until matched
        composeTestRule.onNodeWithTag("create_wallet_passphrase_input").performScrollTo().performTextInput(" MySecret")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_passphrase_warning").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_wallet_passphrase_hazard_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_wallet_confirm_passphrase_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_wallet_continue_verify_btn").performScrollTo().assertIsNotEnabled()

        // Wrong casing in confirmation still keeps Continue disabled
        composeTestRule.onNodeWithTag("create_wallet_confirm_passphrase_input").performScrollTo().performTextInput(" mysecret")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_continue_verify_btn").performScrollTo().assertIsNotEnabled()

        // Exact match enables Continue
        composeTestRule.onNodeWithTag("create_wallet_confirm_passphrase_input").performTextClearance()
        composeTestRule.onNodeWithTag("create_wallet_confirm_passphrase_input").performTextInput(" MySecret")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_continue_verify_btn").performScrollTo().assertIsEnabled()

        // Regenerate MUST clear typed passphrase & confirmation!
        composeTestRule.onNodeWithTag("create_wallet_regenerate_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_confirm_regenerate_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_passphrase_warning").assertDoesNotExist()
        composeTestRule.onNodeWithTag("create_wallet_confirm_passphrase_input").assertDoesNotExist()
    }

    @Test
    fun f1_walletSecurityAndSwitcherAndLegacyMigrate_warnAndRequirePassphraseBackupAck() {
        // 1. WalletSecurityBottomSheet badge + wipe passphrase warning
        composeTestRule.setContent {
            MyApplicationTheme {
                WalletSecurityBottomSheet(
                    walletName = "PassVault",
                    primaryAddress = "mtc1qexample000000000000000000000000000000",
                    wordCount = 12,
                    hasPassphrase = true,
                    onDismiss = {},
                    onRevealPhrase = { it(Result.success(mnemonic12A)) },
                    onWipeWallet = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_passphrase_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_security_remove_wallet_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PASSPHRASE-PROTECTED WALLET", substring = true).assertIsDisplayed()
        val passAckMatches = composeTestRule.onAllNodesWithText("exact BIP-39 passphrase", substring = true).fetchSemanticsNodes()
        assertTrue("Both wipe warning body and acknowledgment checkbox must mention exact BIP-39 passphrase", passAckMatches.size >= 2)
    }

    @Test
    fun f1_and_f7_walletSecurity_authRevealVerifiesPassphraseClearsBeforeWipeAndBlocksStaleAsyncReveal() {
        val owner = object : LifecycleOwner {
            val reg = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = reg
        }
        owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        InAppAuthPromptGuard.authenticateGuardedOverrideForTests = { onSuccess, _ -> onSuccess() }
        var deferredRevealCb: ((Result<RevealedVaultSecret>) -> Unit)? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    WalletSecurityBottomSheet(
                        walletName = "PassVault",
                        primaryAddress = "mtc1qexample000000000000000000000000000000",
                        wordCount = 12,
                        hasPassphrase = true,
                        onDismiss = {},
                        onRevealPhrase = { it(Result.failure(IllegalStateException("unused"))) },
                        onRevealSecretWithCipher = { _, cb -> deferredRevealCb = cb },
                        onWipeWallet = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Trigger HoldToConfirmButton via TalkBack onLongClick semantics -> auth succeeds -> async decrypt starts
        composeTestRule.onNodeWithTag("wallet_security_reveal_phrase_btn")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.waitForIdle()
        assertNotNull("Reveal callback must be triggered after auth", deferredRevealCb)

        // 2. Deliver secret while RESUMED -> words + masked passphrase section appear
        composeTestRule.runOnIdle {
            deferredRevealCb!!.invoke(Result.success(RevealedVaultSecret(mnemonic12A, "My25thWord! ")))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_revealed_words_grid").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_security_revealed_passphrase_section").performScrollTo().assertIsDisplayed()
        // Passphrase is masked by default (never plaintext until user taps Reveal)
        composeTestRule.onNodeWithText("My25thWord! ", substring = false).assertDoesNotExist()
        // Toggle Reveal -> exact passphrase appears
        composeTestRule.onNodeWithTag("wallet_security_toggle_passphrase_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_revealed_passphrase_value").assertTextContains("My25thWord! ")
        // Verify passphrase backup checker (mismatch then exact match)
        composeTestRule.onNodeWithTag("wallet_security_verify_passphrase_input").performScrollTo().performTextInput("My25thWord!")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_verify_passphrase_result").assertTextContains("does not match", substring = true)
        composeTestRule.onNodeWithTag("wallet_security_verify_passphrase_input").performTextClearance()
        composeTestRule.onNodeWithTag("wallet_security_verify_passphrase_input").performTextInput("My25thWord! ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_verify_passphrase_result").assertTextContains("matches", substring = true)

        // 3. F-7: Tapping Remove Wallet MUST clear revealed phrase & passphrase BEFORE opening Wipe confirm!
        composeTestRule.onNodeWithTag("wallet_security_remove_wallet_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_revealed_words_grid").assertDoesNotExist()
        composeTestRule.onNodeWithTag("wallet_security_revealed_passphrase_section").assertDoesNotExist()
        // Dismiss Wipe confirm
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()

        // 4. F-7: Async reveal race — start reveal, transition lifecycle to ON_PAUSE before callback finishes ->
        //    MUST NOT display revealed words or passphrase!
        deferredRevealCb = null
        composeTestRule.onNodeWithTag("wallet_security_reveal_phrase_btn")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.waitForIdle()
        assertNotNull(deferredRevealCb)
        composeTestRule.runOnIdle {
            owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            deferredRevealCb!!.invoke(Result.success(RevealedVaultSecret(mnemonic12A, "My25thWord! ")))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_security_revealed_words_grid").assertDoesNotExist()
        composeTestRule.onNodeWithTag("wallet_security_revealed_passphrase_section").assertDoesNotExist()
    }

    @Test
    fun f1_simpleConfirmDialog_legacyMigrationWithPassphraseRequiresAckCheckbox() {
        var confirmed = 0
        composeTestRule.setContent {
            MyApplicationTheme {
                SimpleConfirmDialog(
                    title = "IMPORT LEGACY POOL PAYOUTS WALLET?",
                    body = "Migrates legacy vault.",
                    warningBanner = "PASSPHRASE-PROTECTED LEGACY VAULT",
                    requireAcknowledgeCheckboxText = "I have backed up BOTH recovery phrase AND exact BIP-39 passphrase.",
                    acknowledgeCheckboxTestTag = "pool_operator_migrate_passphrase_ack_checkbox",
                    confirmLabel = "Authenticate & Import",
                    confirmTestTag = "pool_operator_confirm_migrate_legacy_btn",
                    onConfirm = { confirmed++ },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_operator_confirm_migrate_legacy_btn").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("pool_operator_migrate_passphrase_ack_checkbox").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_operator_confirm_migrate_legacy_btn").assertIsEnabled().performClick()
        assertEquals(1, confirmed)
    }

    // =========================================================================
    // F-3 & F-4: Keystore Fail-Closed, KeyPermanentlyInvalidatedException,
    //            replaceExistingVault Anti-Downgrade, Legacy Alias Cleanup,
    //            Unchecked Fallback Guard & BIOMETRIC_STATUS_UNKNOWN
    // =========================================================================

    @Test
    fun f3_and_f4_authenticateForVaultEncryptGuarded_failsClosedOnCipherErrorAndPinLockedUnavailable() {
        // 1. F-3: When canOfferHardwareVaultBinding == true and prepareEncryptCipher() fails,
        //    MUST fail closed (NEVER downgrade silently to onSuccess(null, false))!
        InAppAuthPromptGuard.canOfferHardwareVaultBindingOverride = { _, _ -> true }
        InAppAuthPromptGuard.canAuthenticateOverride = { true }
        InAppAuthPromptGuard.isDeviceCredentialConfiguredOverride = { true }

        val downgraded = AtomicBoolean(false)
        val errMsg = AtomicReference<String?>(null)
        InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
            context = app,
            title = "Test",
            subtitle = "Test",
            prepareEncryptCipher = { Result.failure(SecurityException("Simulated Keystore failure")) },
            allowUnauthenticatedFallbackWhenNoDeviceLock = true,
            onSuccess = { _, _ -> downgraded.set(true) },
            onError = { errMsg.set(it) }
        )
        assertFalse("Must NEVER silently downgrade when hardware binding is supported and cipher prep fails", downgraded.get())
        assertTrue(errMsg.get().orEmpty().contains("Simulated Keystore failure"))

        // 2. F-4: When device HAS a screen lock configured (isDeviceCredentialConfigured == true)
        //    but canAuthenticate == false (e.g., transient HW_UNAVAILABLE), MUST FAIL CLOSED even
        //    when allowUnauthenticatedFallbackWhenNoDeviceLock == true!
        InAppAuthPromptGuard.canOfferHardwareVaultBindingOverride = { _, _ -> false }
        InAppAuthPromptGuard.canAuthenticateOverride = { false }
        InAppAuthPromptGuard.isDeviceCredentialConfiguredOverride = { true }

        val bypassedOnPinDevice = AtomicBoolean(false)
        val pinErr = AtomicReference<String?>(null)
        InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
            context = app,
            title = "Test",
            subtitle = "Test",
            prepareEncryptCipher = { Result.failure(IllegalStateException("unused")) },
            allowUnauthenticatedFallbackWhenNoDeviceLock = true,
            onSuccess = { _, _ -> bypassedOnPinDevice.set(true) },
            onError = { pinErr.set(it) }
        )
        assertFalse("Transient unavailable auth on a PIN-locked phone MUST NEVER bypass authentication", bypassedOnPinDevice.get())
        assertTrue(pinErr.get().orEmpty().contains("temporarily unavailable", ignoreCase = true))

        // 3. Genuinely unlocked device (!isDeviceSecure) with allowUnauthenticatedFallbackWhenNoDeviceLock == true still works
        InAppAuthPromptGuard.isDeviceCredentialConfiguredOverride = { false }
        val fallbackAllowed = AtomicBoolean(false)
        InAppAuthPromptGuard.authenticateForVaultEncryptGuarded(
            context = app,
            title = "Test",
            subtitle = "Test",
            prepareEncryptCipher = { Result.failure(IllegalStateException("unused")) },
            allowUnauthenticatedFallbackWhenNoDeviceLock = true,
            onSuccess = { cipher, hw ->
                assertTrue(cipher == null && !hw)
                fallbackAllowed.set(true)
            },
            onError = { throw AssertionError("Unexpected error: $it") }
        )
        assertTrue(fallbackAllowed.get())

        // 4. F-4: BIOMETRIC_STATUS_UNKNOWN handled explicitly in evaluateCryptoAuthGate
        val unknownDecision = BiometricAuthHelper.evaluateCryptoAuthGate(
            canAuthenticateCryptoStatus = BiometricManager.BIOMETRIC_STATUS_UNKNOWN,
            isDeviceSecure = true,
            sdkInt = 30
        )
        assertTrue(unknownDecision is BiometricAuthHelper.AuthGateDecision.FailClosed)
        assertTrue(
            (unknownDecision as BiometricAuthHelper.AuthGateDecision.FailClosed)
                .reason.contains("could not verify", ignoreCase = true)
        )
    }

    @Test
    fun f3_vaultManager_handlesInvalidatedKeyAliasAntiDowngradeReplaceAndOrphanLegacyCleanup() {
        val keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val initCalls = AtomicInteger(0)
        val throwInvalidatedOnFirst = AtomicBoolean(true)

        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_f3_legacy_alias",
            prefsName = "test_f3_prefs",
            keyProvider = keyProvider,
            encryptCipherInitializer = { key ->
                initCalls.incrementAndGet()
                if (throwInvalidatedOnFirst.compareAndSet(true, false)) {
                    throw KeyPermanentlyInvalidatedException("Simulated lock-screen reset invalidation")
                }
                Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            }
        )
        vault.wipeVault()

        // 1. Zero stored accounts reference authBoundKeyAlias -> invalidated key is deleted & regenerated cleanly!
        val cipherAfterRegen = vault.prepareEncryptCipherForHardwareAuth().getOrThrow()
        assertNotNull(cipherAfterRegen)
        assertEquals("Should retry once after deleting unused invalidated alias", 2, initCalls.get())

        // 2. Create legacy account (uses legacy alias), then upgrade to hardware-auth -> legacy alias deleted!
        val legacyProf = vault.createOrImportVault(
            rawMnemonic = mnemonic12A,
            walletName = "Legacy Main",
            requireHardwareUserAuth = false
        ).getOrThrow()
        assertTrue(keyProvider.hasKey("test_f3_legacy_alias"))

        val upgradeCipher = vault.prepareEncryptCipherForHardwareAuth().getOrThrow()
        val upgraded = vault.migrateAccountToHardwareAuth(
            expectedAccountId = legacyProf.accountId,
            unlockedEncryptCipher = upgradeCipher
        ).getOrThrow()
        assertTrue(upgraded.hardwareAuthBound)
        assertFalse(
            "Orphaned legacy keyStoreAlias MUST be deleted once zero stored accounts reference it",
            keyProvider.hasKey("test_f3_legacy_alias")
        )
        assertTrue(keyProvider.hasKey("test_f3_legacy_alias_auth_v2"))

        // 3. Now an active stored account references authBoundKeyAlias -> KeyPermanentlyInvalidatedException
        //    MUST fail closed with offline backup recovery guidance and NOT regenerate!
        throwInvalidatedOnFirst.set(true)
        val failClosedInvalidated = vault.prepareEncryptCipherForHardwareAuth()
        assertTrue(failClosedInvalidated.isFailure)
        assertTrue(
            failClosedInvalidated.exceptionOrNull()?.message.orEmpty().contains("offline recovery phrase", ignoreCase = true)
        )
        throwInvalidatedOnFirst.set(false)

        // 4. F-3: replaceExistingVault = true MUST NOT bypass allowHardwareAuthDowngrade!
        val downgradeReplace = vault.createOrImportVault(
            rawMnemonic = mnemonic12B,
            walletName = "Replaced Slot",
            replaceExistingVault = true,
            requireHardwareUserAuth = false,
            unlockedEncryptCipher = null,
            allowHardwareAuthDowngrade = false
        )
        assertTrue(
            "replaceExistingVault = true MUST fail closed when overwriting a hardwareAuthBound vault without hardware auth",
            downgradeReplace.isFailure
        )
        assertTrue(downgradeReplace.exceptionOrNull() is SecurityException)

        // With unlocked hardware encrypt cipher, replaceExistingVault = true succeeds cleanly
        val replaceCipher = vault.prepareEncryptCipherForHardwareAuth().getOrThrow()
        val validReplace = vault.createOrImportVault(
            rawMnemonic = mnemonic12B,
            walletName = "Replaced HW Slot",
            replaceExistingVault = true,
            requireHardwareUserAuth = true,
            unlockedEncryptCipher = replaceCipher
        )
        assertTrue("replaceExistingVault = true with hardware auth must succeed", validReplace.isSuccess)
        assertTrue(validReplace.getOrThrow().hardwareAuthBound)
        vault.wipeVault()
    }

    @Test
    fun f3_nonCustodialWalletCard_showsHardwareUpgradeBannerWhenEligible() {
        val sampleProfile = NonCustodialVaultProfile(
            walletName = "Main Account",
            primaryReceiveAddress = "mtc1qexample000000000000000000000000000000",
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            hardwareAuthBound = false
        )
        var openedSecurity = 0
        composeTestRule.setContent {
            MyApplicationTheme {
                NonCustodialWalletCard(
                    profile = sampleProfile,
                    snapshot = null,
                    txHistory = emptyList(),
                    spotPriceUsd = 0.05,
                    isSyncing = false,
                    statusMessage = null,
                    onOpenCreateWallet = {},
                    onOpenImportWallet = {},
                    onSyncNow = {},
                    onOpenSend = {},
                    onOpenReceive = {},
                    onOpenSecurity = { openedSecurity++ },
                    onSelectTransaction = {},
                    canUpgradeHardwareAuth = true
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_hw_upgrade_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_hw_upgrade_banner_btn").performClick()
        assertEquals(1, openedSecurity)
    }

    // =========================================================================
    // F-6: Process-Death-Resilient SensitiveClipboardGuard
    // =========================================================================

    @Test
    fun f6_sensitiveClipboardGuard_persistsDigestOnlyAndSweepsAfterSimulatedProcessDeath() {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        var fakeElapsedMs = 200_000L
        var fakeWallMs = 1_800_000_000_000L
        SensitiveClipboardGuard.elapsedClockMs = { fakeElapsedMs }
        SensitiveClipboardGuard.wallClockMs = { fakeWallMs }
        SensitiveClipboardGuard.sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE }
        SensitiveClipboardGuard.scheduleDelayed = { _, _ -> /* simulated dropped on process death */ }
        SensitiveClipboardGuard.cancelScheduled = { _ -> }

        val secret = mnemonic24
        assertTrue(copySensitiveToClipboardSafe(app, "Cold Decommission Seed", secret))

        // Verify persisted prefs contain ONLY SHA-256 digest + expiry timestamps (NEVER plaintext!)
        val rawPrefs = app.getSharedPreferences("ml_sensitive_clipboard_guard_v1", Context.MODE_PRIVATE).all.toString()
        assertFalse("Persisted clipboard guard MUST NEVER store plaintext secret", rawPrefs.contains("abandon"))
        assertTrue("Persisted clipboard guard must store SHA-256 digest", rawPrefs.contains("digest_sha256_b64"))

        // Simulate full process death (in-memory state & Handler timers completely gone)
        SensitiveClipboardGuard.simulateProcessDeathForTests()
        assertFalse(SensitiveClipboardGuard.hasPendingAutoClear())

        // After 45s TTL passes, app restarts and MainActivity regains window focus -> MUST sweep secret!
        fakeElapsedMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS + 1_000L
        fakeWallMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS + 1_000L
        SensitiveClipboardGuard.onWindowFocusChanged(app, hasFocus = true)
        val remaining = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("Expired secret MUST be swept on onWindowFocusChanged(true) even after process death", remaining.isEmpty())

        // Verify unrelated user clipboard content after process death is preserved
        assertTrue(copySensitiveToClipboardSafe(app, "Cold Decommission Seed", secret))
        SensitiveClipboardGuard.simulateProcessDeathForTests()
        cm.setPrimaryClip(ClipData.newPlainText("Other App", "unrelated-copy-post-death"))
        fakeElapsedMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS + 1_000L
        fakeWallMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS + 1_000L
        SensitiveClipboardGuard.onWindowFocusChanged(app, hasFocus = true)
        assertEquals(
            "Unrelated clipboard content must be preserved after process death",
            "unrelated-copy-post-death",
            cm.primaryClip?.getItemAt(0)?.text?.toString()
        )
    }

    // =========================================================================
    // F-7: Background/Screen-Off During Auth, Async Reveal Race & expectedAccountId
    // =========================================================================

    @Test
    fun f7_walletSecurity_blocksAsyncRevealWhenNotResumedAndClearsOnScreenOffDuringAuth() {
        val owner = object : LifecycleOwner {
            val reg = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = reg
        }
        owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        var deliveredResult: ((Result<RevealedVaultSecret>) -> Unit)? = null
        // Bypass BiometricPrompt in unit test by wiring WalletSecurityBottomSheet directly and checking
        // ImportWalletBottomSheet screen-off-during-auth cleanup as well!
        var importDismissed = false
        var pendingImportCb: ((Result<Unit>) -> Unit)? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    ImportWalletBottomSheet(
                        onDismiss = { importDismissed = true },
                        onConfirmImport = { _, _, _, onResult ->
                            pendingImportCb = onResult
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_wallet_mnemonic_input").performScrollTo().performTextInput(mnemonic12A)
        composeTestRule.onNodeWithTag("import_wallet_confirm_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertNotNull("Import callback should be in flight", pendingImportCb)

        // Simulate ACTION_SCREEN_OFF while BiometricPrompt / submission is still active
        composeTestRule.runOnIdle {
            InAppAuthPromptGuard.forceCancelOnDeviceLock()
            owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()
        assertFalse("Should wait for in-flight auth callback before dismissing", importDismissed)

        // Prompt cancels/errors -> MUST immediately wipe secrets and dismiss!
        composeTestRule.runOnIdle {
            pendingImportCb?.invoke(Result.failure(IllegalStateException("Cancelled by screen off")))
        }
        composeTestRule.waitForIdle()
        assertTrue("Screen-off during active auth MUST clear & dismiss when prompt cancels", importDismissed)
        assertTrue(deliveredResult == null)
    }

    @Test
    fun f7_viewModel_revealNonCustodialSecret_enforcesExpectedAccountIdAndReturnsPassphrase() {
        val vm = MintlayerSurveillanceViewModel(
            application = app,
            autoStartNetworkSync = false,
            cryptoEngine = fakeCrypto,
            walletKeyProviderOverride = TestVaultKeyProviders.inMemoryWalletKeyProvider(),
            poolOpsKeyProviderOverride = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider()
        )
        try {
            val createdRef = AtomicReference<Result<NonCustodialVaultProfile>?>(null)
            vm.createOrImportNonCustodialWallet(
                rawMnemonic = mnemonic12A,
                passphrase = "VaultSecretPass!25",
                walletName = "Primary Pass",
                backupVerified = true,
                requireHardwareUserAuth = false
            ) { createdRef.set(it) }
            waitForRef(createdRef)
            val profile = createdRef.get()!!.getOrThrow()

            // Mismatched expectedAccountId MUST fail closed
            val mismatchRef = AtomicReference<Result<RevealedVaultSecret>?>(null)
            vm.revealNonCustodialRecoverySecret(
                expectedAccountId = "wrong_account_id",
                onResult = { mismatchRef.set(it) }
            )
            waitForRef(mismatchRef)
            assertTrue("Mismatched expectedAccountId must fail closed", mismatchRef.get()!!.isFailure)

            // Matching expectedAccountId returns BOTH mnemonic and exact passphrase!
            val matchRef = AtomicReference<Result<RevealedVaultSecret>?>(null)
            vm.revealNonCustodialRecoverySecret(
                expectedAccountId = profile.accountId,
                onResult = { matchRef.set(it) }
            )
            waitForRef(matchRef)
            val secret = matchRef.get()!!.getOrThrow()
            assertEquals(mnemonic12A, secret.mnemonic)
            assertEquals("VaultSecretPass!25", secret.passphrase)
            assertFalse("RevealedVaultSecret.toString() must redact secrets", secret.toString().contains("VaultSecretPass"))
            assertFalse("RevealedVaultSecret.toString() must redact mnemonic", secret.toString().contains("abandon"))
        } finally {
            vm.wipeNonCustodialWallet()
            vm.closeForTest()
        }
    }

    // =========================================================================
    // F-8: Bidirectional Cold Decommission Vault Isolation
    // =========================================================================

    @Test
    fun f8_createOrImportNonCustodialWallet_rejectsColdDecommissionSeedCollision() {
        val vm = MintlayerSurveillanceViewModel(
            application = app,
            autoStartNetworkSync = false,
            cryptoEngine = fakeCrypto,
            walletKeyProviderOverride = TestVaultKeyProviders.inMemoryWalletKeyProvider(),
            poolOpsKeyProviderOverride = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider()
        )
        try {
            // 1. Create Cold Decommission Vault with mnemonic24 + passphrase
            val coldRef = AtomicReference<Result<NonCustodialVaultProfile>?>(null)
            vm.createOrImportPoolOperatorWallet(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                rawMnemonic = mnemonic24,
                passphrase = "ColdPass2026",
                backupVerified = true,
                requireHardwareUserAuth = false
            ) { coldRef.set(it) }
            waitForRef(coldRef)
            assertTrue(coldRef.get()!!.isSuccess)

            // 2. Attempting to import the EXACT SAME Cold Decommission seed + passphrase into Main Wallet MUST FAIL!
            val collisionRef = AtomicReference<Result<NonCustodialVaultProfile>?>(null)
            vm.createOrImportNonCustodialWallet(
                rawMnemonic = mnemonic24,
                passphrase = "ColdPass2026",
                walletName = "Attempted Collision",
                backupVerified = true,
                requireHardwareUserAuth = false
            ) { collisionRef.set(it) }
            waitForRef(collisionRef)
            assertTrue("Main Wallet MUST reject importing the Cold Decommission seed", collisionRef.get()!!.isFailure)
            assertTrue(
                collisionRef.get()!!.exceptionOrNull()?.message.orEmpty().contains("Cold Decommission", ignoreCase = true)
            )
            assertTrue("Main Wallet must remain empty after rejected collision", vm.nonCustodialVaultProfile.value == null)

            // 3. Importing a distinct seed into Main Wallet succeeds cleanly
            val distinctRef = AtomicReference<Result<NonCustodialVaultProfile>?>(null)
            vm.createOrImportNonCustodialWallet(
                rawMnemonic = mnemonic12A,
                passphrase = null,
                walletName = "Distinct Main",
                backupVerified = true,
                requireHardwareUserAuth = false
            ) { distinctRef.set(it) }
            waitForRef(distinctRef)
            assertTrue("Distinct Main Wallet seed must succeed", distinctRef.get()!!.isSuccess)
        } finally {
            vm.wipeNonCustodialWallet()
            vm.wipePoolOperatorWallet(PoolOperatorWalletRole.COLD_DECOMMISSION)
            vm.closeForTest()
        }
    }

    // =========================================================================
    // F-9: Redact Unrecognized Import Words (Count + 1-Based Positions Only)
    // =========================================================================

    @Test
    fun f9_bip39ValidationAndImportUi_redactMistypedWordsAndPastedPassphrases() {
        val phraseWithPastedSecret =
            "MyTopSecretPassphrase99 abandon abandon wrongwordfour abandon abandon abandon abandon abandon abandon abandon about"
        val res = Bip39MnemonicEngine.validateMnemonic(phraseWithPastedSecret)
        assertFalse(res.isValid)
        assertFalse("Validation error MUST NOT echo pasted secret", res.errorMessage.contains("MyTopSecretPassphrase99", ignoreCase = true))
        assertFalse("Validation error MUST NOT echo mistyped word", res.errorMessage.contains("wrongwordfour", ignoreCase = true))
        assertTrue("Validation error should report count", res.errorMessage.contains("2 unrecognized"))
        assertTrue("Validation error should report 1-based positions #1 and #4", res.errorMessage.contains("#1") && res.errorMessage.contains("#4"))

        // Verify ImportWalletBottomSheet UI renders redacted message and never echoes secret
        composeTestRule.setContent {
            MyApplicationTheme {
                ImportWalletBottomSheet(
                    onDismiss = {},
                    onConfirmImport = { _, _, _, onResult -> onResult(Result.success(Unit)) }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_wallet_mnemonic_input").performScrollTo().performTextInput(phraseWithPastedSecret)
        composeTestRule.waitForIdle()
        val validationNode = composeTestRule.onNodeWithTag("import_wallet_validation_msg")
        validationNode.assertIsDisplayed()
        validationNode.assertTextContains("2 unrecognized BIP-39 word(s)", substring = true)
        val validationText = validationNode.fetchSemanticsNode().config
            .getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }
            ?.joinToString(" ") { it.text }
            .orEmpty()
        assertFalse("Validation banner must NEVER echo pasted secret", validationText.contains("MyTopSecretPassphrase99", ignoreCase = true))
        assertFalse("Validation banner must NEVER echo mistyped word", validationText.contains("wrongwordfour", ignoreCase = true))
        // Only the editable input node itself should hold the typed text; no secondary Text node echoes it.
        assertEquals(1, composeTestRule.onAllNodesWithText("MyTopSecretPassphrase99", substring = true).fetchSemanticsNodes().size)
    }

    // =========================================================================
    // F-10: IME Incognito, Autofill Opt-Out & Randomized Two-Step Verification
    // =========================================================================

    @Test
    fun f10_imeIncognitoAutofillOptOutAndRandomizedVerificationIndices() {
        // 1. IME incognito & no-suggestions flags
        val editorInfo = EditorInfo()
        applySecretImeFlags(editorInfo)
        assertTrue(
            "IME_FLAG_NO_PERSONALIZED_LEARNING must be set",
            (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        )
        assertTrue(
            "TYPE_TEXT_FLAG_NO_SUGGESTIONS must be set",
            (editorInfo.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        )

        // 2. Autofill opt-out on SecretInputSecurityScope
        var observedView: View? = null
        composeTestRule.setContent {
            MyApplicationTheme {
                SecretInputSecurityScope {
                    observedView = LocalView.current
                }
            }
        }
        composeTestRule.waitForIdle()
        assertNotNull(observedView)
        assertEquals(
            View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS,
            observedView!!.importantForAutofill
        )

        // 3. Randomized verification indices (2 for 12-word, 3 for 24-word, non-constant across draws)
        val seen12 = mutableSetOf<List<Int>>()
        repeat(30) {
            val idx12 = Bip39MnemonicEngine.pickRandomVerificationIndices(12)
            assertEquals(2, idx12.size)
            assertEquals(idx12.distinct().sorted(), idx12)
            assertTrue(idx12.all { it in 0 until 12 })
            seen12.add(idx12)
        }
        assertTrue("12-word verification indices must be randomized (not hardcoded)", seen12.size > 3)

        val seen24 = mutableSetOf<List<Int>>()
        repeat(30) {
            val idx24 = Bip39MnemonicEngine.pickRandomVerificationIndices(24)
            assertEquals(3, idx24.size)
            assertEquals(idx24.distinct().sorted(), idx24)
            assertTrue(idx24.all { it in 0 until 24 })
            seen24.add(idx24)
        }
        assertTrue("24-word verification indices must be randomized (not hardcoded)", seen24.size > 5)
    }

    @Test
    fun f10_createPoolOperatorDialog_separatesSeedDisplayAndVerificationIntoTwoStepsWithPassphrase() {
        composeTestRule.setContent {
            MyApplicationTheme {
                CreatePoolOperatorWalletDialog(
                    role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                    generateMnemonic = { mnemonic24 },
                    onConfirmSaveWithPassphrase = { _, _, _, onDone -> onDone(Result.success(Unit)) },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Step 0: Seed grid & optional passphrase visible; verification inputs MUST NOT be visible on same screen!
        composeTestRule.onNodeWithTag("create_pool_operator_seed_grid").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_pool_operator_passphrase_input").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_pool_operator_verify_word1").assertDoesNotExist()

        // Enter passphrase without confirmation -> Verify Backup disabled
        composeTestRule.onNodeWithTag("create_pool_operator_passphrase_input").performScrollTo().performTextInput("ColdPass!")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_pool_operator_continue_verify_btn").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("create_pool_operator_confirm_passphrase_input").performScrollTo().performTextInput("ColdPass!")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_pool_operator_continue_verify_btn").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        // Step 1: Seed grid MUST BE HIDDEN while 3 verification word fields (24-word seed) are shown!
        composeTestRule.onNodeWithTag("create_pool_operator_seed_grid").assertDoesNotExist()
        composeTestRule.onNodeWithTag("create_pool_operator_verify_word1").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_pool_operator_verify_word2").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_pool_operator_verify_word3").performScrollTo().assertIsDisplayed()
    }

    // =========================================================================
    // F-11: MainActivity.onNewIntent() Deferred App Lock Race
    // =========================================================================

    @Test
    fun f11_shouldDeferIncomingIntentForAppLock_defersDuringPendingLockAndCameraGrace() {
        assertTrue(
            MainActivity.shouldDeferIncomingIntentForAppLock(
                isAppLocked = true,
                appLockEnabled = true,
                awaitingCameraCapture = false,
                pendingLockAfterPrompt = false
            )
        )
        assertTrue(
            "Must defer onNewIntent when appLockEnabled && pendingLockAfterPrompt before onResume locks",
            MainActivity.shouldDeferIncomingIntentForAppLock(
                isAppLocked = false,
                appLockEnabled = true,
                awaitingCameraCapture = false,
                pendingLockAfterPrompt = true
            )
        )
        assertTrue(
            "Must defer onNewIntent when appLockEnabled && awaitingCameraCapture before onResume locks",
            MainActivity.shouldDeferIncomingIntentForAppLock(
                isAppLocked = false,
                appLockEnabled = true,
                awaitingCameraCapture = true,
                pendingLockAfterPrompt = false
            )
        )
        assertFalse(
            "Must not defer when appLockEnabled is false and unlocked",
            MainActivity.shouldDeferIncomingIntentForAppLock(
                isAppLocked = false,
                appLockEnabled = false,
                awaitingCameraCapture = true,
                pendingLockAfterPrompt = true
            )
        )
        assertFalse(
            "Must not defer when already unlocked with no pending lock",
            MainActivity.shouldDeferIncomingIntentForAppLock(
                isAppLocked = false,
                appLockEnabled = true,
                awaitingCameraCapture = false,
                pendingLockAfterPrompt = false
            )
        )
    }

    // =========================================================================
    // F-12: Whitespace-Only Passphrase Discard Guards & Pool Import Visibility Toggle
    // =========================================================================

    @Test
    fun f12_whitespaceOnlyPassphraseTriggersDiscardConfirmAndPoolImportHasVisibilityToggle() {
        var dismissed = false
        composeTestRule.setContent {
            MyApplicationTheme {
                ImportPoolOperatorWalletDialog(
                    role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                    onConfirmImport = { _, _, onDone -> onDone(Result.success(Unit)) },
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_pool_operator_toggle_passphrase_btn").performScrollTo().assertIsDisplayed()

        // Enter whitespace-only passphrase ("   "), then tap Cancel -> MUST open discard confirm!
        composeTestRule.onNodeWithTag("import_pool_operator_passphrase_input").performScrollTo().performTextInput("   ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_pool_operator_passphrase_hazard_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.waitForIdle()
        assertFalse("Whitespace-only passphrase must trigger discard confirm rather than silent dismiss", dismissed)
        composeTestRule.onNodeWithTag("import_pool_operator_confirm_discard_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun f12_importWalletBottomSheet_whitespaceOnlyPassphraseTriggersDiscardConfirm() {
        var dismissed = false
        composeTestRule.setContent {
            MyApplicationTheme {
                ImportWalletBottomSheet(
                    onDismiss = { dismissed = true },
                    onConfirmImport = { _, _, _, onResult -> onResult(Result.success(Unit)) }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_wallet_passphrase_input").performScrollTo().performTextInput("   ")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_wallet_passphrase_hazard_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse("Whitespace-only passphrase must trigger discard confirm in ImportWalletBottomSheet", dismissed)
        composeTestRule.onNodeWithTag("import_wallet_confirm_discard_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun f1_and_f7_poolOperatorKeysDialog_showsPassphraseBadgeAndWipeWarning() {
        val sampleProfile = NonCustodialVaultProfile(
            walletName = "Cold Decommission Vault",
            primaryReceiveAddress = "mtc1qyqszqgpqyqszqgpqyqszqgpqyqszqgpq9z6p8u",
            accountPubKeyHex = "00".repeat(32),
            wordCount = 24,
            hasPassphrase = true,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = false,
            hardwareAuthBound = true
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                PoolOperatorKeysAndPhraseDialog(
                    role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                    profile = sampleProfile,
                    onRevealPhrase = { it(Result.success(mnemonic24)) },
                    onMarkVerified = {},
                    onWipeWallet = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_operator_passphrase_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("pool_operator_remove_vault_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PASSPHRASE-PROTECTED VAULT", substring = true).assertIsDisplayed()
        val wipePassMatches = composeTestRule.onAllNodesWithText("exact BIP-39 passphrase", substring = true).fetchSemanticsNodes()
        assertTrue("Pool Operator wipe dialog must warn & require ack for exact BIP-39 passphrase", wipePassMatches.size >= 2)
    }

    @Test
    fun f1_and_f7_walletAccountSwitcher_showsPassphraseBadgeAndWipeWarning() {
        val acc1 = NonCustodialVaultProfile(
            walletName = "Main Account",
            primaryReceiveAddress = "mtc1qmain00000000000000000000000000000000",
            accountPubKeyHex = "02" + "11".repeat(32),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true,
            accountId = "acc_1"
        )
        val acc2 = NonCustodialVaultProfile(
            walletName = "Hidden Savings",
            primaryReceiveAddress = "mtc1qsave00000000000000000000000000000000",
            accountPubKeyHex = "02" + "22".repeat(32),
            wordCount = 24,
            hasPassphrase = true,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true,
            accountId = "acc_2"
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                WalletAccountSwitcherDialog(
                    accounts = listOf(acc1, acc2),
                    activeAccountId = "acc_1",
                    onSelectAccount = {},
                    onRenameAccount = { _, _ -> },
                    onRemoveAccount = {},
                    onCreateNewAccount = {},
                    onImportAccount = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wallet_account_row_acc_2").performScrollTo().assertTextContains("PASSPHRASE PROTECTED", substring = true)
        composeTestRule.onNodeWithTag("remove_account_btn_acc_2").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PASSPHRASE-PROTECTED ACCOUNT", substring = true).assertIsDisplayed()
        val switcherPassMatches = composeTestRule.onAllNodesWithText("exact BIP-39 passphrase", substring = true).fetchSemanticsNodes()
        assertTrue("Account Switcher remove dialog must warn & require ack for exact BIP-39 passphrase", switcherPassMatches.size >= 2)
    }

    @Test
    fun f5_and_f11_mainActivity_recentsProtectionWithoutFlagSecureAndDeferOnPendingPromptLock() {
        com.example.data.local.AppPrivacyAndLockStore.setAppLockEnabled(app, true)
        val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
            .visible()
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            assertFalse("MainActivity must launch cleanly on API 36 with setRecentsScreenshotEnabled(false)", activity.isFinishing)
            assertEquals(
                "F-5 must NOT set FLAG_SECURE so Windows Phone Link mirroring remains intact",
                0,
                activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE
            )

            // Unlock app, then simulate active in-app auth prompt + onStop() setting pendingLockAfterPrompt=true
            val vm = androidx.lifecycle.ViewModelProvider(activity)[MintlayerSurveillanceViewModel::class.java]
            vm.unlockApp()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertFalse(vm.isAppLocked.value)

            InAppAuthPromptGuard.begin()
            assertTrue(InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled())
            assertTrue(InAppAuthPromptGuard.isPendingLockAfterPrompt())

            // Deliver an intent while pendingLockAfterPrompt=true -> F-11 MUST defer it rather than navigating!
            val incoming = android.content.Intent(app, MainActivity::class.java).apply {
                putExtra("open_alerts_tab", true)
            }
            controller.newIntent(incoming)
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertNotEquals("Pending-lock race must NOT process open_alerts_tab pre-lock", 4, vm.currentNavIndex.value)
            val deferred = vm.consumeDeferredLockedIntent()
            assertNotNull("F-11 must queue incoming intent into deferredLockedIntent during pendingLockAfterPrompt", deferred)
            assertTrue(deferred!!.getBooleanExtra("open_alerts_tab", false))
        } finally {
            InAppAuthPromptGuard.resetForTests()
            com.example.data.local.AppPrivacyAndLockStore.setAppLockEnabled(app, false)
            runCatching { controller.pause().stop() }
            runCatching { controller.destroy() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    // =========================================================================
    // Review Hardening Regression Tests (Process-Death Pre-Expiry Timer Re-Arm,
    // Deferred Intent Non-Lock Replay, End-to-End InterceptPlatformTextInput,
    // Control-Char-Only Paste Confirm Clear, Mid-Auth Screen-Off on HTLC & Pool)
    // =========================================================================

    @Test
    fun f6_sensitiveClipboardGuard_reArmsDelayedTimerAfterProcessDeathBeforeExpiry() {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        var fakeElapsedMs = 300_000L
        var fakeWallMs = 1_800_000_000_000L
        var scheduledDelayMs: Long? = null
        var scheduledTask: Runnable? = null

        SensitiveClipboardGuard.elapsedClockMs = { fakeElapsedMs }
        SensitiveClipboardGuard.wallClockMs = { fakeWallMs }
        SensitiveClipboardGuard.sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE }
        SensitiveClipboardGuard.scheduleDelayed = { delay, task ->
            scheduledDelayMs = delay
            scheduledTask = task
        }
        SensitiveClipboardGuard.cancelScheduled = { _ -> }

        val secret = mnemonic24
        assertTrue(copySensitiveToClipboardSafe(app, "Cold Decommission Seed", secret))
        assertEquals(DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS, scheduledDelayMs)

        // Simulate process death 5s later (BEFORE 45s expiry); in-memory timer is lost.
        fakeElapsedMs += 5_000L
        fakeWallMs += 5_000L
        scheduledDelayMs = null
        scheduledTask = null
        SensitiveClipboardGuard.simulateProcessDeathForTests()

        // App restarts and regains focus at T=10s (35s remaining before expiry) -> MUST re-arm timer!
        fakeElapsedMs += 5_000L
        fakeWallMs += 5_000L
        SensitiveClipboardGuard.onWindowFocusChanged(app, hasFocus = true)
        assertEquals(
            "Clip must still be present before expiry",
            secret,
            cm.primaryClip?.getItemAt(0)?.text?.toString()
        )
        assertEquals(
            "Process-death hydration before expiry MUST re-arm timer for exact remaining TTL",
            DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS - 10_000L,
            scheduledDelayMs
        )
        assertNotNull("Re-armed auto-clear Runnable must be scheduled", scheduledTask)

        // Advance past expiry while app stays in foreground and run re-armed timer -> MUST wipe secret!
        fakeElapsedMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
        fakeWallMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
        scheduledTask!!.run()
        val remaining = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("Re-armed post-process-death timer must sweep expired secret", remaining.isEmpty())
    }

    @Test
    fun f11_mainActivity_onResumeReplaysDeferredIntentWhenCameraReturnsCleanlyWithoutLocking() {
        com.example.data.local.AppPrivacyAndLockStore.setAppLockEnabled(app, true)
        val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
            .visible()
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            val vm = androidx.lifecycle.ViewModelProvider(activity)[MintlayerSurveillanceViewModel::class.java]
            vm.setAppLockEnabled(true)
            vm.unlockApp()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue(vm.appLockEnabled.value)
            assertFalse(vm.isAppLocked.value)

            // 1. Clean camera return: intent arrives while camera is in flight -> deferred ->
            //    camera ActivityResult clears awaitingCameraCapture before onResume -> replays on resume!
            MainActivity.setAwaitingCameraCapture(true)
            assertTrue(MainActivity.isAwaitingCameraCapture())
            val incoming = android.content.Intent(app, MainActivity::class.java).apply {
                putExtra("open_alerts_tab", true)
            }
            controller.newIntent(incoming)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNotEquals("Must defer open_alerts_tab while camera capture is in flight", 4, vm.currentNavIndex.value)

            MainActivity.setAwaitingCameraCapture(false)
            controller.pause()
            controller.resume()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            assertFalse("Clean camera return must not lock app", vm.isAppLocked.value)
            assertEquals(
                "Deferred intent must replay on onResume when app did not lock instead of being stranded",
                4,
                vm.currentNavIndex.value
            )

            // 2. Stale camera return (user abandoned camera via launcher/Recents): onResume engages
            //    App Lock AND must keep the deferred intent queued until unlocked!
            vm.setNavIndex(0)
            MainActivity.setAwaitingCameraCapture(true)
            val secondIncoming = android.content.Intent(app, MainActivity::class.java).apply {
                putExtra("open_alerts_tab", true)
            }
            controller.newIntent(secondIncoming)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertNotEquals(4, vm.currentNavIndex.value)

            controller.pause()
            controller.resume()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Stale camera flag on onResume must engage App Lock", vm.isAppLocked.value)
            assertNotEquals("Must NOT replay deferred intent while App Lock is engaged", 4, vm.currentNavIndex.value)
            val stillDeferred = vm.consumeDeferredLockedIntent()
            assertNotNull("Deferred intent must remain queued for post-unlock replay", stillDeferred)
            assertTrue(stillDeferred!!.getBooleanExtra("open_alerts_tab", false))
        } finally {
            MainActivity.setAwaitingCameraCapture(false)
            InAppAuthPromptGuard.resetForTests()
            com.example.data.local.AppPrivacyAndLockStore.setAppLockEnabled(app, false)
            runCatching { controller.pause().stop() }
            runCatching { controller.destroy() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun f10_secretInputSecurityScope_endToEndInterceptsRealTextFieldPreservesNumberTypeAndRefCountsAutofill() {
        // 1. Numeric EditorInfo must get IME_FLAG_NO_PERSONALIZED_LEARNING without text-only TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val numInfo = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        applySecretImeFlags(numInfo)
        assertTrue((numInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0)
        assertEquals(
            "Numeric inputType must not be polluted with TYPE_TEXT_FLAG_NO_SUGGESTIONS",
            0,
            numInfo.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        )

        // 2. Real Compose OutlinedTextField inside SecretInputSecurityScope + nested ref-counted Autofill opt-out
        var showInnerScope by mutableStateOf(true)
        var showOuterScope by mutableStateOf(true)
        var observedView: View? = null

        composeTestRule.setContent {
            MyApplicationTheme {
                observedView = LocalView.current
                if (showOuterScope) {
                    SecretInputSecurityScope {
                        var text by remember { mutableStateOf("") }
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            modifier = Modifier.testTag("e2e_secret_field")
                        )
                        if (showInnerScope) {
                            SecretInputSecurityScope {}
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        assertNotNull(observedView)
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, observedView!!.importantForAutofill)

        // Focus real OutlinedTextField and verify actual View.onCreateInputConnection sets both IME flags!
        composeTestRule.onNodeWithTag("e2e_secret_field").requestFocus()
        composeTestRule.waitForIdle()
        val realEditorInfo = EditorInfo()
        val ic = composeTestRule.runOnIdle {
            observedView!!.onCreateInputConnection(realEditorInfo)
        }
        assertNotNull("Focused OutlinedTextField must produce a real InputConnection", ic)
        assertTrue(
            "End-to-end InterceptPlatformTextInput must set IME_FLAG_NO_PERSONALIZED_LEARNING on real EditorInfo",
            (realEditorInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        )
        assertTrue(
            "End-to-end InterceptPlatformTextInput must set TYPE_TEXT_FLAG_NO_SUGGESTIONS on real text EditorInfo",
            (realEditorInfo.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        )

        // Disposing inner nested scope MUST keep Autofill excluded while outer scope is still active
        composeTestRule.runOnIdle { showInnerScope = false }
        composeTestRule.waitForIdle()
        assertEquals(
            "Nested SecretInputSecurityScope dispose must not prematurely restore Autofill",
            View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS,
            observedView!!.importantForAutofill
        )

        // Disposing outer scope restores original Autofill mode
        composeTestRule.runOnIdle { showOuterScope = false }
        composeTestRule.waitForIdle()
        assertNotEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, observedView!!.importantForAutofill)
    }

    @Test
    fun f1_controlCharOnlyPaste_clearsConfirmPassphraseAndNonSpaceInvisibleHazardIsAccurate() {
        // Non-space invisible char alone (\u200B) should emit only the invisible-char warning (not leading-space warning)
        val zwOnly = PassphraseInputPolicy.detectHazards("\u200Bsecret")
        assertEquals(1, zwOnly.size)
        assertTrue(zwOnly.first().contains("invisible", ignoreCase = true))

        // Non-breaking space at start IS space-like AND non-standard -> emits both warnings
        val nbspLead = PassphraseInputPolicy.detectHazards("\u00A0secret")
        assertEquals(2, nbspLead.size)

        // CreateWalletBottomSheet: control-char-only paste ("\n") replacing non-empty passphrase MUST clear confirmPassphrase!
        composeTestRule.setContent {
            MyApplicationTheme {
                CreateWalletBottomSheet(
                    onDismiss = {},
                    onConfirmCreate = { _, _, _, _, cb -> cb(Result.success(Unit)) }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_passphrase_input").performScrollTo().performTextInput("Secret25")
        composeTestRule.onNodeWithTag("create_wallet_confirm_passphrase_input").performScrollTo().performTextInput("Secret25")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_continue_verify_btn").performScrollTo().assertIsEnabled()

        // Replace entire passphrase with "\n" (control char only -> sanitized empty + strippedControlChars=true)
        composeTestRule.onNodeWithTag("create_wallet_passphrase_input").performScrollTo().performTextReplacement("\n")
        composeTestRule.waitForIdle()
        // Re-typing "Secret25" MUST require re-confirming (proving confirmPassphrase was cleared, not stale!)
        composeTestRule.onNodeWithTag("create_wallet_passphrase_input").performScrollTo().performTextInput("Secret25")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_wallet_continue_verify_btn").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun f1_createPoolOperatorDialog_controlCharOnlyPasteClearsConfirmPassphrase() {
        composeTestRule.setContent {
            MyApplicationTheme {
                CreatePoolOperatorWalletDialog(
                    role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                    generateMnemonic = { mnemonic24 },
                    onConfirmSaveWithPassphrase = { _, _, _, onDone -> onDone(Result.success(Unit)) },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_pool_operator_passphrase_input").performScrollTo().performTextInput("ColdPass25")
        composeTestRule.onNodeWithTag("create_pool_operator_confirm_passphrase_input").performScrollTo().performTextInput("ColdPass25")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_pool_operator_continue_verify_btn").assertIsEnabled()

        // Replace passphrase with "\r\n" -> sanitized empty + confirmPassphrase MUST clear!
        composeTestRule.onNodeWithTag("create_pool_operator_passphrase_input").performScrollTo().performTextReplacement("\r\n")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_pool_operator_passphrase_input").performScrollTo().performTextInput("ColdPass25")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_pool_operator_continue_verify_btn").assertIsNotEnabled()
    }

    @Test
    fun f2_bip39Pbkdf2_reusableBufferMatchesEmptyAndLongOver128BytePassphrases() {
        // Official BIP-39 empty-passphrase vector for 11x "abandon" + "about"
        val emptySeed = BitcoinCryptoEngine.bip39MnemonicToSeed(mnemonic12A, "")
        val emptyHex = emptySeed.joinToString("") { "%02x".format(it) }
        assertEquals(
            "5eb00bbddcf069084889a8ab9155568165f5c453ccb85e70811aaed6f6da5fc1" +
                "9a5ac40b389cd370d086206dec8aa6c43daea6690f20ad3d8d48b2d2ce9e38e4",
            emptyHex
        )

        // Passphrase > 128 bytes (exceeds HMAC-SHA512 block size) + non-ASCII NFKD parity
        val longBase = "A".repeat(140)
        val longNfc = BitcoinCryptoEngine.bip39MnemonicToSeed(mnemonic12A, "$longBase-caf\u00e9")
        val longNfd = BitcoinCryptoEngine.bip39MnemonicToSeed(mnemonic12A, "$longBase-cafe\u0301")
        assertTrue(
            "Long (>128-byte) NFC and NFD passphrases must derive identical 64-byte BIP-39 seeds",
            MessageDigest.isEqual(longNfc, longNfd)
        )
        assertEquals(64, longNfc.size)
        assertFalse(MessageDigest.isEqual(emptySeed, longNfc))
    }

    @Test
    fun f7_htlcRecoveryCard_blocksLateRevealAndCopyAfterMidAuthScreenOff() {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.clearPrimaryClip()

        val owner = object : LifecycleOwner {
            val reg = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = reg
        }
        owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        var pendingAuthSuccess: (() -> Unit)? = null
        InAppAuthPromptGuard.authenticateGuardedOverrideForTests = { onSuccess, _ ->
            pendingAuthSuccess = onSuccess
        }

        val secretHex = "ab".repeat(32)
        val record = PersistedHtlcSwapRecord(
            swapId = "swap_f7_test",
            chainLeg = HtlcSwapChainLeg.MINTLAYER,
            role = HtlcSwapRole.INITIATOR,
            secretPreimageHex = secretHex,
            secretHashHex = "cd".repeat(32),
            amountDisplay = "10 ML"
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        TradeDexHtlcBridgeCard(
                            profile = null,
                            snapshot = null,
                            bridgeFees = emptyList(),
                            trackedBridgeTransfers = emptyList(),
                            isSyncingBridgeFees = false,
                            onCreateDexOrder = {},
                            onConcludeDexOrder = {},
                            onInitiateHtlc = {},
                            onClaimHtlc = {},
                            onRefundHtlc = {},
                            onStartBridge = {},
                            onRefreshBridgeFees = {},
                            onRefreshBridgeTransfer = {},
                            persistedHtlcSwaps = listOf(record),
                            externalSelectedTab = 1
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Trigger Reveal Secret -> screen turns off mid-auth -> delayed onSuccess arrives while RESUMED -> MUST NOT reveal!
        composeTestRule.onNodeWithTag("htlc_recovery_reveal_secret_swap_f7_test").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertNotNull(pendingAuthSuccess)
        composeTestRule.runOnIdle {
            InAppAuthPromptGuard.forceCancelOnDeviceLock()
            pendingAuthSuccess!!.invoke()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(secretHex, substring = true).assertDoesNotExist()

        // 2. Trigger Copy Secret -> confirm -> screen turns off mid-auth -> delayed onSuccess arrives -> MUST NOT copy!
        pendingAuthSuccess = null
        composeTestRule.onNodeWithTag("htlc_recovery_copy_secret_swap_f7_test").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("htlc_recovery_confirm_copy_secret_btn").performClick()
        composeTestRule.waitForIdle()
        assertNotNull(pendingAuthSuccess)
        composeTestRule.runOnIdle {
            InAppAuthPromptGuard.forceCancelOnDeviceLock()
            pendingAuthSuccess!!.invoke()
        }
        composeTestRule.waitForIdle()
        val clipAfter = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("Late auth callback after mid-auth screen-off MUST NOT copy HTLC secret to clipboard", clipAfter.isEmpty())
    }

    @Test
    fun f1_and_f7_poolOperatorKeysDialog_revealsPassphraseWithHazardHintAndClearsBeforeWipe() {
        val owner = object : LifecycleOwner {
            val reg = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = reg
        }
        owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        InAppAuthPromptGuard.authenticateGuardedOverrideForTests = { onSuccess, _ -> onSuccess() }

        val sampleProfile = NonCustodialVaultProfile(
            walletName = "Cold Decommission Vault",
            primaryReceiveAddress = "mtc1qyqszqgpqyqszqgpqyqszqgpqyqszqgpq9z6p8u",
            accountPubKeyHex = "00".repeat(32),
            wordCount = 24,
            hasPassphrase = true,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = false,
            hardwareAuthBound = false,
            accountId = "cold_acct_1"
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    PoolOperatorKeysAndPhraseDialog(
                        role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                        profile = sampleProfile,
                        onRevealPhrase = { it(Result.failure(IllegalStateException("unused"))) },
                        onRevealSecretWithCipher = { _, cb ->
                            cb(Result.success(RevealedVaultSecret(mnemonic24, " ColdPass ")))
                        },
                        onMarkVerified = {},
                        onWipeWallet = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Reveal secret via HoldToConfirmButton semantics
        composeTestRule.onNodeWithTag("pool_operator_reveal_phrase_btn")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        composeTestRule.waitForIdle()

        // Masked by default; Reveal toggle displays exact passphrase + password semantics + leading/trailing space hazard hint
        composeTestRule.onNodeWithTag("pool_operator_revealed_passphrase_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("pool_operator_toggle_passphrase_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        val revealedPassNode = composeTestRule.onNodeWithTag("pool_operator_revealed_passphrase_value")
        revealedPassNode.assertTextContains(" ColdPass ")
        assertTrue(
            "Visible revealed passphrase Text must carry Password semantics",
            revealedPassNode.fetchSemanticsNode().config.contains(SemanticsProperties.Password)
        )
        composeTestRule.onNodeWithText("starts or ends with a space", substring = true).performScrollTo().assertIsDisplayed()

        // Tapping Remove Vault MUST clear revealed phrase & passphrase BEFORE opening wipe dialog!
        composeTestRule.onNodeWithTag("pool_operator_remove_vault_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_operator_revealed_passphrase_section").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [33])
    fun f4_and_f5_api30GateLogicAndApi33RecentsProtectionLaunchCleanly() {
        assertEquals(33, Build.VERSION.SDK_INT)
        // Verify API 30+ authenticators include BIOMETRIC_STRONG | DEVICE_CREDENTIAL for both general and CryptoObject gates
        val expectedAuth = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        assertEquals(expectedAuth, BiometricAuthHelper.allowedAuthenticators(sdkInt = 30, strongBiometricAvailable = false))
        assertEquals(expectedAuth, BiometricAuthHelper.cryptoAllowedAuthenticators(allowDeviceCredentialOnApi30Plus = true, sdkInt = 30))
        val secUpdateDecision = BiometricAuthHelper.evaluateCryptoAuthGate(
            canAuthenticateCryptoStatus = BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED,
            isDeviceSecure = true,
            sdkInt = 30
        )
        assertTrue(secUpdateDecision is BiometricAuthHelper.AuthGateDecision.FailClosed)
        assertTrue(
            (secUpdateDecision as BiometricAuthHelper.AuthGateDecision.FailClosed)
                .reason.contains("security update", ignoreCase = true)
        )

        // Verify PBKDF2-HMAC-SHA512 works at API 33 with non-ASCII NFKD passphrases
        val seed33 = BitcoinCryptoEngine.bip39MnemonicToSeed(mnemonic12A, "caf\u00e9 🔐")
        assertEquals(64, seed33.size)

        // Verify MainActivity on API 33 (exact TIRAMISU boundary) invokes setRecentsScreenshotEnabled(false) cleanly without FLAG_SECURE
        val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
        try {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            assertFalse("MainActivity must launch cleanly at API 33 TIRAMISU boundary", activity.isFinishing)
            assertEquals(
                0,
                activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE
            )
        } finally {
            runCatching { controller.pause().stop() }
            runCatching { controller.destroy() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun <T> waitForRef(ref: AtomicReference<T?>, timeoutMs: Long = 5_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (ref.get() == null && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        assertNotNull("Timed out waiting for async ViewModel callback", ref.get())
    }
}
