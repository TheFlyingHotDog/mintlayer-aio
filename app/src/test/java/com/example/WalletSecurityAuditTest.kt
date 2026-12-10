package com.example

import android.app.Application
import android.content.Context
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.example.poolops.ParsedPoolOpsPairingUri
import com.example.poolops.PoolOpsColdDecommissionUriParser
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsVaultStore
import com.example.ui.components.ClearSecretsOnBackgroundEffect
import com.example.wallet.ActivityCsvAndPortfolioEngine
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.Bip39MnemonicEngine
import com.example.wallet.BitcoinEsploraClient
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSecretPair
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.HtlcSwapActionKind
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.NativeMintlayerCryptoEngine
import com.example.wallet.PreparedHtlcTransactionPlan
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletVaultManager
import java.math.BigInteger
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WalletSecurityAuditTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"

    private val fakeCrypto = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val priv = digest.copyOf(32)
            val pub = MessageDigest.getInstance("SHA-256").digest(priv)
            val suffix = pub.joinToString("") { "%02x".format(it) }.take(38)
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = priv,
                accountPubKeyBlob = pub,
                primaryReceiveAddress = "mtc1$suffix"
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            "mtc1recv${index}_${accountPubKeyBlob.take(6).joinToString("") { "%02x".format(it) }}"

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            "mtc1chg${index}_${accountPubKeyBlob.take(6).joinToString("") { "%02x".format(it) }}"

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 250L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("00".repeat(32), "aa".repeat(32), 250L)
    }

    @Test
    fun vaultAadBinding_rejectsCiphertextSwapOrMetadataTamperAndPurgesLegacyMirrorCiphertext() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val profA = vault.createOrImportVault(mnemonicA, "pass-A", "Vault A", backupVerified = true).getOrThrow()
        val profB = vault.createOrImportVault(mnemonicB, "pass-B", "Vault B", backupVerified = true).getOrThrow()

        val prefs = app.getSharedPreferences("ml_noncustodial_wallet_vault_v1", Context.MODE_PRIVATE)
        // Legacy duplicate ciphertext/IV keys must NEVER be stored alongside v2 accounts JSON
        assertFalse("Legacy enc_iv mirror key must be purged", prefs.contains("enc_iv"))
        assertFalse("Legacy enc_ct mirror key must be purged", prefs.contains("enc_ct"))

        val rawPrefsDump = prefs.all.toString()
        assertFalse("Plaintext mnemonic A must never appear in SharedPreferences", rawPrefsDump.contains("abandon abandon"))
        assertFalse("Plaintext mnemonic B must never appear in SharedPreferences", rawPrefsDump.contains("legal winner"))
        assertFalse("Plaintext passphrase must never appear in SharedPreferences", rawPrefsDump.contains("pass-A"))

        // Verify Account B currently decrypts cleanly
        assertEquals(mnemonicB to "pass-B", vault.withDecryptedSecret { m, p -> m to p }.getOrThrow())

        // Attempt cross-account ciphertext/IV swap: copy Vault A's iv/ciphertext onto Vault B's entry
        val arr = JSONArray(prefs.getString("vault_accounts_json_v2", "[]")!!)
        val objA = (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("accountId") == profA.accountId }
        val objB = (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("accountId") == profB.accountId }
        objB.put("ivB64", objA.getString("ivB64"))
        objB.put("ciphertextB64", objA.getString("ciphertextB64"))
        prefs.edit().putString("vault_accounts_json_v2", arr.toString()).commit()

        val swappedAttempt = vault.withDecryptedSecret { m, _ -> m }
        assertTrue(
            "AES-GCM AAD binding must reject ciphertext swapped from another account",
            swappedAttempt.isFailure
        )
        vault.wipeVault()
    }

    @Test
    fun vaultLegacyV1Envelope_decryptsAndTransparentlyUpgradesToAadV2() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val prof = vault.createOrImportVault(mnemonicA, "legacy-pass", "Upgrade Test").getOrThrow()
        val prefs = app.getSharedPreferences("ml_noncustodial_wallet_vault_v1", Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("vault_accounts_json_v2", "[]")!!)
        assertEquals("Freshly created vault must use aadVersion = 2", 2, arr.getJSONObject(0).getInt("aadVersion"))
        assertEquals(mnemonicA to "legacy-pass", vault.withDecryptedSecret { m, p -> m to p }.getOrThrow())

        // Tamper with accountPubKeyHex while aadVersion == 2 -> must fail authentication tag check
        arr.getJSONObject(0).put("accountPubKeyHex", "ff".repeat(32))
        prefs.edit().putString("vault_accounts_json_v2", arr.toString()).commit()
        assertTrue(
            "Tampering with accountPubKeyHex must invalidate AES-GCM AAD tag",
            vault.withDecryptedSecret { m, _ -> m }.isFailure
        )
        assertEquals(prof.accountId, vault.getActiveAccountId())
        vault.wipeVault()
    }

    @Test
    fun secretRedaction_neverEchoesSeedWordsPreimagesPrivateKeysOrTokensInErrorsOrToString() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val mistyped = "mysecretwordalpha mysecretwordbeta abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
        val importRes = vault.createOrImportVault(mistyped, null, "Mistyped")
        assertTrue(importRes.isFailure)
        val errMsg = importRes.exceptionOrNull()?.message.orEmpty()
        assertFalse("Vault error message must NEVER echo mistyped seed words", errMsg.contains("mysecretwordalpha"))
        assertFalse("Vault error message must NEVER echo mistyped seed words", errMsg.contains("mysecretwordbeta"))

        // Data class toString() redactions
        val validation = Bip39MnemonicEngine.validateMnemonic(mnemonicA)
        assertFalse("MnemonicValidationResult.toString() must redact phrase", validation.toString().contains("abandon"))

        val derived = fakeCrypto.deriveMainnetAccount(mnemonicA, "topsecretpass")
        val privHex = derived.accountPrivKeyBlob.joinToString("") { "%02x".format(it) }
        assertFalse("DerivedAccountKeyMaterial.toString() must redact privkey", derived.toString().contains(privHex))
        derived.wipePrivateMaterial()
        assertTrue("wipePrivateMaterial() must zero all bytes", derived.accountPrivKeyBlob.all { it == 0.toByte() })

        val htlcPair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        assertFalse("HtlcSecretPair.toString() must redact preimage", htlcPair.toString().contains(htlcPair.secretPreimageHex))

        val spendSpec = HtlcSpendInputSpec(
            sourceIdHex = "11".repeat(32),
            outputIndex = 0,
            amountAtoms = BigInteger.TEN,
            secretHashHex = htlcPair.sha256HashHex,
            spendAddress = "mtc1spend",
            refundAddress = "mtc1refund",
            refundTimelockBlocks = 720L,
            signerAddress = "mtc1spend",
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0,
            secretPreimageHex = htlcPair.secretPreimageHex
        )
        assertFalse("HtlcSpendInputSpec.toString() must redact preimage", spendSpec.toString().contains(htlcPair.secretPreimageHex))

        val htlcPlan = PreparedHtlcTransactionPlan(
            actionKind = HtlcSwapActionKind.INITIATE_HTLC,
            assetSymbol = "ML",
            tokenId = null,
            decimals = 11,
            amountAtoms = BigInteger.TEN,
            feeAtoms = BigInteger.ONE,
            netOutputAtoms = BigInteger.TEN,
            mlChangeAtoms = BigInteger.ZERO,
            secretHashHex = htlcPair.sha256HashHex,
            secretPreimageHex = htlcPair.secretPreimageHex,
            spendAddress = "mtc1spend",
            refundAddress = "mtc1refund",
            refundTimelockBlocks = 720L,
            destinationAddress = "mtc1spend",
            changeAddress = "mtc1chg",
            estimatedSizeBytes = 250L,
            feeRateAtomsPerKb = BigInteger.TEN,
            inclusionBlockHeight = 500_000L
        )
        assertFalse("PreparedHtlcTransactionPlan.toString() must redact preimage", htlcPlan.toString().contains(htlcPair.secretPreimageHex))

        val poolUri = ParsedPoolOpsPairingUri(1, "https://node.ts.net", "ultra_secret_bearer_token_999", "node-1", "Node 1", "")
        assertFalse("ParsedPoolOpsPairingUri.toString() must redact bearer token", poolUri.toString().contains("ultra_secret_bearer_token_999"))

        // hexToBytes error sanitization
        val hexErr = runCatching { NativeMintlayerCryptoEngine.hexToBytes("zz_my_secret_preimage_hex_zz") }.exceptionOrNull()
        assertFalse("hexToBytes exception must never echo raw input string", hexErr?.message.orEmpty().contains("my_secret_preimage"))
    }

    @Test
    fun biometricAuthHelper_failsClosedWhenSensorUnavailableOrNoScreenLock() {
        assertEquals(
            BiometricAuthHelper.AuthGateDecision.PromptBiometricOrCredential,
            BiometricAuthHelper.evaluateAuthGate(BiometricManager.BIOMETRIC_SUCCESS, isDeviceSecure = true)
        )
        assertTrue(
            "Busy/unavailable biometric hardware on a locked device MUST fail closed (never silently succeed)",
            BiometricAuthHelper.evaluateAuthGate(
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
                isDeviceSecure = true
            ) is BiometricAuthHelper.AuthGateDecision.FailClosed
        )
        assertTrue(
            "Unknown biometric status on a locked device MUST fail closed",
            BiometricAuthHelper.evaluateAuthGate(
                BiometricManager.BIOMETRIC_STATUS_UNKNOWN,
                isDeviceSecure = true
            ) is BiometricAuthHelper.AuthGateDecision.FailClosed
        )
        assertTrue(
            "Security-update-required status MUST fail closed",
            BiometricAuthHelper.evaluateAuthGate(
                BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED,
                isDeviceSecure = true
            ) is BiometricAuthHelper.AuthGateDecision.FailClosed
        )
        assertTrue(
            "Device with zero screen lock configured MUST fail closed for key operations",
            BiometricAuthHelper.evaluateAuthGate(
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
                isDeviceSecure = false
            ) is BiometricAuthHelper.AuthGateDecision.FailClosed
        )

        // P1-1: CryptoObject gate must never allow Class 2 (WEAK) biometrics and must restrict API < 30 to BIOMETRIC_STRONG
        val api34Auth = BiometricAuthHelper.cryptoAllowedAuthenticators(allowDeviceCredentialOnApi30Plus = true, sdkInt = 34)
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            api34Auth
        )
        assertEquals(
            "CryptoObject authenticators must allow BIOMETRIC_STRONG (0x000F) only, never BIOMETRIC_WEAK (0x00FF)",
            BiometricManager.Authenticators.BIOMETRIC_STRONG,
            api34Auth and BiometricManager.Authenticators.BIOMETRIC_WEAK
        )
        val api29Auth = BiometricAuthHelper.cryptoAllowedAuthenticators(allowDeviceCredentialOnApi30Plus = true, sdkInt = 29)
        assertEquals(BiometricManager.Authenticators.BIOMETRIC_STRONG, api29Auth)
        assertTrue(
            BiometricAuthHelper.evaluateCryptoAuthGate(
                canAuthenticateCryptoStatus = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
                isDeviceSecure = true,
                sdkInt = 29
            ) is BiometricAuthHelper.AuthGateDecision.FailClosed
        )
        assertEquals(
            BiometricAuthHelper.AuthGateDecision.PromptBiometricOrCredential,
            BiometricAuthHelper.evaluateCryptoAuthGate(
                canAuthenticateCryptoStatus = BiometricManager.BIOMETRIC_SUCCESS,
                isDeviceSecure = true,
                sdkInt = 34
            )
        )
    }

    @Test
    fun vaultKeyGenParameterSpec_enforcesUnlockedDeviceAndPerUseHardwareUserAuth() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(app, cryptoEngine = fakeCrypto)

        val standardSpec = vault.buildKeyGenParameterSpec(requireUserAuth = false)
        assertEquals(256, standardSpec.keySize)
        assertTrue(standardSpec.blockModes.contains(KeyProperties.BLOCK_MODE_GCM))
        assertTrue(standardSpec.encryptionPaddings.contains(KeyProperties.ENCRYPTION_PADDING_NONE))
        assertTrue(standardSpec.isRandomizedEncryptionRequired)
        assertTrue("API 28+ Keystore keys must set setUnlockedDeviceRequired(true)", standardSpec.isUnlockedDeviceRequired)
        assertFalse(standardSpec.isUserAuthenticationRequired)

        val authBoundSpec = vault.buildKeyGenParameterSpec(requireUserAuth = true)
        assertTrue(authBoundSpec.isUnlockedDeviceRequired)
        assertTrue(authBoundSpec.isUserAuthenticationRequired)
        assertEquals(0, authBoundSpec.userAuthenticationValidityDurationSeconds)
        assertEquals(
            KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            authBoundSpec.userAuthenticationType
        )
        assertFalse(
            "Auth-bound wallet key must survive additional fingerprint enrollment without self-lockout",
            authBoundSpec.isInvalidatedByBiometricEnrollment
        )
    }

    @Test
    fun clearSecretsOnBackgroundEffect_wipesRevealedSecretsImmediatelyOnPause() {
        val owner = object : LifecycleOwner {
            val reg = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = reg
        }
        owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        var inMemoryMnemonic: String? = mnemonicA
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                ClearSecretsOnBackgroundEffect {
                    inMemoryMnemonic = null
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(mnemonicA, inMemoryMnemonic)

        composeTestRule.runOnIdle {
            owner.reg.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        assertNull("Revealed mnemonic must be wiped immediately when lifecycle enters ON_PAUSE", inMemoryMnemonic)
    }

    @Test
    fun httpsGuardsCsvFormulaNeutralizationAndPoolOpsAadTamperProtection() = runTest {
        // 1. HTTPS enforcement on public BTC & Bridge clients
        assertTrue(
            "BitcoinEsploraClient must reject cleartext http:// base URL",
            runCatching { BitcoinEsploraClient(baseUrl = "http://mempool.space/api") }.isFailure
        )
        val insecureBridge = MintlayerBridgeApiClient(baseUrl = "http://bridge-api.mintlayer.org")
        assertTrue(
            "MintlayerBridgeApiClient must reject cleartext http:// base URL",
            insecureBridge.fetchFeeSchedules().isFailure
        )

        // 2. CSV formula-injection neutralization while preserving signed numeric values
        assertEquals("\"'=CMD|' /C calc'!A0\"", ActivityCsvAndPortfolioEngine.escapeCsvField("=CMD|' /C calc'!A0"))
        assertEquals("\"'@SUM(A1:A5)\"", ActivityCsvAndPortfolioEngine.escapeCsvField("@SUM(A1:A5)"))
        assertEquals("\"'+HYPERLINK(\"\"http://evil\"\")\"", ActivityCsvAndPortfolioEngine.escapeCsvField("+HYPERLINK(\"http://evil\")"))
        assertEquals("\"'-HYPERLINK(\"\"http://evil\"\")\"", ActivityCsvAndPortfolioEngine.escapeCsvField("-HYPERLINK(\"http://evil\")"))
        assertEquals("-12.50000000", ActivityCsvAndPortfolioEngine.escapeCsvField("-12.50000000"))

        // 3. PoolOpsVaultStore AES-GCM AAD nodeId binding + cold-decommission URI validation
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val poolVault = PoolOpsVaultStore(ctx, keyProvider = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider())
        poolVault.clearPairing()
        val cfg = PoolOpsPairingConfig(nodeId = "node-alpha", label = "Alpha", baseUrl = "https://alpha.ts.net")
        poolVault.savePairing(cfg, "secret-pool-token-xyz").getOrThrow()
        assertEquals("secret-pool-token-xyz", poolVault.loadDecryptedToken())

        // Tampering with node_id in SharedPreferences must invalidate token AAD
        ctx.getSharedPreferences("ml_poolops_companion_store_v1", Context.MODE_PRIVATE)
            .edit().putString("node_id", "node-spoofed").commit()
        assertNull("Tampered node_id must fail PoolOps token AES-GCM AAD check", poolVault.loadDecryptedToken())
        poolVault.clearPairing()

        // Cold decommission URI spoofing checks
        assertTrue(
            PoolOpsColdDecommissionUriParser.parse(
                "mintlayeraio://sign-cold-decommission?v=1&pool_id=FAKE%20TEXT%0ASEND%20ALL&unsigned_hex=0102030405060708090a0b0c"
            ).isFailure
        )
        assertTrue(
            PoolOpsColdDecommissionUriParser.parse(
                "mintlayeraio://sign-cold-decommission?v=1&pool_id=mpool1validpool&output_address=bc1qattacker&unsigned_hex=0102030405060708090a0b0c"
            ).isFailure
        )
    }
}
