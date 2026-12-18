package com.example

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.ui.components.DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
import com.example.ui.components.SensitiveClipboardGuard
import com.example.ui.components.copyPlainTextToClipboardSafe
import com.example.ui.components.copySensitiveToClipboardSafe
import com.example.ui.screens.PoolOperatorKeysAndPhraseDialog
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import com.example.util.SharedNetworkPool
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.BridgeDirection
import com.example.wallet.BridgeTransferPersistenceStore
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.HtlcSwapChainLeg
import com.example.wallet.HtlcSwapPersistenceStore
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerBridgeApiClient
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.PoolOperatorWalletRole
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TrackedBridgeTransfer
import com.example.wallet.TransferOutputSpec
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PostAuditHardeningTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        SensitiveClipboardGuard.resetForTests()
        app.getSharedPreferences("ml_cold_decomm_vault_v1", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("ml_pool_payouts_vault_v1", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        SensitiveClipboardGuard.resetForTests()
    }

    @Test
    fun sensitiveClipboardGuard_api29PlusBackgroundClear_wipesOnceOnExpiryAndVerifiesOnWindowFocus() {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        var fakeClockMs = 100_000L
        var scheduledTask: Runnable? = null

        SensitiveClipboardGuard.elapsedClockMs = { fakeClockMs }
        SensitiveClipboardGuard.sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE }
        SensitiveClipboardGuard.scheduleDelayed = { _, task -> scheduledTask = task }
        SensitiveClipboardGuard.cancelScheduled = { task ->
            if (scheduledTask === task) scheduledTask = null
        }

        val clipChangeEvents = AtomicInteger(0)
        val listener = ClipboardManager.OnPrimaryClipChangedListener {
            clipChangeEvents.incrementAndGet()
        }
        cm.addPrimaryClipChangedListener(listener)
        try {
            val secret = "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
            assertTrue(copySensitiveToClipboardSafe(app, "Cold Vault Recovery Phrase", secret))
            assertNotNull(scheduledTask)
            assertTrue(SensitiveClipboardGuard.hasPendingAutoClear())

            // Simulate Android 10+ background clipboard redaction where primaryClip returns null
            cm.clearPrimaryClip()
            val eventsBeforeTimer = clipChangeEvents.get()

            // 1. At T+45s while backgrounded (primaryClip == null, hasWindowFocus == false):
            //    SensitiveClipboardGuard MUST invoke clearPrimaryClip() immediately once AND retain
            //    pending state for final window-focus verification.
            fakeClockMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
            scheduledTask!!.run()
            assertTrue(
                "API 29+ background expiry must attempt clearPrimaryClip() immediately",
                clipChangeEvents.get() > eventsBeforeTimer
            )
            assertTrue(
                "Pending state must remain armed until onWindowFocusChanged(true) confirms clear",
                SensitiveClipboardGuard.hasPendingAutoClear()
            )

            // 2. Subsequent onResume() before window focus (hasWindowFocus == false) must NOT double-wipe
            val eventsAfterTimer = clipChangeEvents.get()
            SensitiveClipboardGuard.clearExpiredIfNeeded(app, hasWindowFocus = false)
            assertEquals(
                "onResume() before window focus must not redundantly re-wipe after background clear",
                eventsAfterTimer,
                clipChangeEvents.get()
            )
            assertTrue(SensitiveClipboardGuard.hasPendingAutoClear())

            // 3. Simulate OEM that ignored background clear so secret is still present when window focus returns
            cm.setPrimaryClip(ClipData.newPlainText("Cold Vault Recovery Phrase", secret))
            SensitiveClipboardGuard.clearExpiredIfNeeded(app, hasWindowFocus = true)
            val remainingAfterFocus = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()
            assertTrue("Window-focus verification must wipe secret if OEM ignored background clear", remainingAfterFocus.isEmpty())
            assertFalse("Pending state must retire once window-focus sweep finishes", SensitiveClipboardGuard.hasPendingAutoClear())

            // 4. If user copied unrelated text before returning to focus, onWindowFocusChanged(true) preserves it
            assertTrue(copySensitiveToClipboardSafe(app, "Cold Vault Recovery Phrase", secret))
            cm.clearPrimaryClip()
            fakeClockMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
            scheduledTask!!.run()
            cm.setPrimaryClip(ClipData.newPlainText("Other App", "unrelated-user-text"))
            SensitiveClipboardGuard.clearExpiredIfNeeded(app, hasWindowFocus = true)
            assertEquals(
                "Unrelated user copy must be preserved when window focus regains clipboard read access",
                "unrelated-user-text",
                cm.primaryClip?.getItemAt(0)?.text?.toString()
            )
            assertFalse(SensitiveClipboardGuard.hasPendingAutoClear())

            // 5. Non-sensitive copyPlainTextToClipboardSafe with autoClearMs does NOT blindly clear when backgrounded
            assertTrue(copyPlainTextToClipboardSafe(app, "Public Address", "mtc1qexamplepublicaddress", autoClearMs = 45_000L))
            cm.clearPrimaryClip()
            val eventsBeforePlainTimer = clipChangeEvents.get()
            fakeClockMs += 45_000L
            scheduledTask!!.run()
            assertEquals(
                "Non-sensitive copy with autoClearMs must wait for focus rather than blindly clearing while backgrounded",
                eventsBeforePlainTimer,
                clipChangeEvents.get()
            )
            assertTrue(SensitiveClipboardGuard.hasPendingAutoClear())
            // Focus regain on empty clipboard cleanly retires pending tracking
            SensitiveClipboardGuard.onWindowFocusChanged(app, hasFocus = true)
            assertFalse(SensitiveClipboardGuard.hasPendingAutoClear())

            // 6. Frozen-process resume scenario: process was frozen before T+45s so background timer never ran;
            //    user copied unrelated password in another app and returns to Mintlayer AIO.
            //    onActivityResumed(hasWindowFocus = false) AND any overdue timer firing before onWindowFocusChanged(true)
            //    MUST NOT blindly wipe the unreadable clipboard — they wait for onWindowFocusChanged(true) to check SHA-256!
            SensitiveClipboardGuard.onActivityStopped(app)
            assertTrue(copySensitiveToClipboardSafe(app, "Cold Vault Recovery Phrase", secret))
            cm.clearPrimaryClip() // Simulate API 29+ redacted read before window focus
            fakeClockMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS + 10_000L
            val eventsBeforeFrozenResume = clipChangeEvents.get()
            SensitiveClipboardGuard.onActivityResumed(app, hasWindowFocus = false)
            assertEquals(
                "onResume() before window focus must NEVER blindly wipe unreadable clipboard after cached-app freeze",
                eventsBeforeFrozenResume,
                clipChangeEvents.get()
            )
            // Even if overdue timer executes between onResume() and onWindowFocusChanged(true), it must defer to focus gain
            scheduledTask!!.run()
            assertEquals(
                "Overdue timer firing after onResume() before window focus must not blindly wipe",
                eventsBeforeFrozenResume,
                clipChangeEvents.get()
            )
            assertTrue(SensitiveClipboardGuard.hasPendingAutoClear())
            // Now window focus arrives with user's unrelated password -> SHA-256 mismatch -> preserved!
            cm.setPrimaryClip(ClipData.newPlainText("Password Manager", "unrelated-password-after-freeze"))
            SensitiveClipboardGuard.onWindowFocusChanged(app, hasFocus = true)
            assertEquals(
                "Window focus after frozen resume must preserve unrelated clipboard contents",
                "unrelated-password-after-freeze",
                cm.primaryClip?.getItemAt(0)?.text?.toString()
            )
            assertFalse(SensitiveClipboardGuard.hasPendingAutoClear())

            // 7. Non-sensitive copyPlainTextToClipboardSafe (autoClearMs = 0L) MUST disarm any prior sensitive timer
            //    so backgrounding after copying a public address does NOT wipe that public address at T+45s!
            SensitiveClipboardGuard.onActivityStopped(app)
            assertTrue(copySensitiveToClipboardSafe(app, "Cold Vault Recovery Phrase", secret))
            assertTrue(SensitiveClipboardGuard.hasPendingAutoClear())
            assertTrue(copyPlainTextToClipboardSafe(app, "Cold Vault Address", "mtc1qpublicreceiveaddress"))
            assertFalse(
                "Non-sensitive copyPlainTextToClipboardSafe must cancel prior armed sensitive auto-clear",
                SensitiveClipboardGuard.hasPendingAutoClear()
            )

            // 8. Foreground focus timer with manually emptied clipboard cleanly retires without redundant wipe
            SensitiveClipboardGuard.onActivityResumed(app, hasWindowFocus = true)
            assertTrue(copySensitiveToClipboardSafe(app, "Cold Vault Recovery Phrase", secret))
            cm.clearPrimaryClip()
            val eventsBeforeFgEmpty = clipChangeEvents.get()
            fakeClockMs += DEFAULT_SENSITIVE_CLIPBOARD_AUTO_CLEAR_MS
            scheduledTask!!.run()
            assertEquals(
                "Foreground focused timer on already-empty clipboard must not redundantly wipe",
                eventsBeforeFgEmpty,
                clipChangeEvents.get()
            )
            assertFalse(
                "Foreground focused timer on empty clipboard must cleanly retire pending state",
                SensitiveClipboardGuard.hasPendingAutoClear()
            )
        } finally {
            cm.removePrimaryClipChangedListener(listener)
        }
    }

    @Test
    fun networkTransport_enforcesModernTlsOnlyAndBridgePublicDnsWithoutRedirects() {
        assertEquals(
            "tlsOnlyConnectionSpecs must enforce MODERN_TLS only (no TLS 1.0/1.1 COMPATIBLE_TLS)",
            listOf(ConnectionSpec.MODERN_TLS),
            SharedNetworkPool.tlsOnlyConnectionSpecs
        )
        assertFalse(SharedNetworkPool.tlsOnlyConnectionSpecs.contains(ConnectionSpec.COMPATIBLE_TLS))
        assertFalse(SharedNetworkPool.tlsOnlyConnectionSpecs.contains(ConnectionSpec.CLEARTEXT))

        val bridgeClient = MintlayerBridgeApiClient()
        val httpField = MintlayerBridgeApiClient::class.java.getDeclaredField("httpClient")
        httpField.isAccessible = true
        val okHttp = httpField.get(bridgeClient) as OkHttpClient
        assertTrue(
            "MintlayerBridgeApiClient default OkHttpClient must use publicOnlyDns",
            okHttp.dns === SharedNetworkPool.publicOnlyDns
        )
        assertFalse("MintlayerBridgeApiClient must disable HTTP redirects", okHttp.followRedirects)
        assertFalse("MintlayerBridgeApiClient must disable SSL redirects", okHttp.followSslRedirects)
        assertEquals(listOf(ConnectionSpec.MODERN_TLS), okHttp.connectionSpecs)
    }

    @Test
    fun persistenceStores_publicConstructorsFailClosedWithoutRobolectricSoftwareAesFallback() {
        assertTrue(
            "Sanity: test runs under Robolectric fingerprint",
            Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        )

        val htlcPrefsName = "test_post_audit_htlc_fail_closed"
        val bridgePrefsName = "test_post_audit_bridge_fail_closed"
        app.getSharedPreferences(htlcPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(bridgePrefsName, Context.MODE_PRIVATE).edit().clear().commit()

        val htlcStore = HtlcSwapPersistenceStore(app, prefsName = htlcPrefsName)
        val htlcRes = htlcStore.upsertBeforeBroadcast(
            PersistedHtlcSwapRecord(
                swapId = "ml_fail_closed",
                chainLeg = HtlcSwapChainLeg.MINTLAYER,
                role = HtlcSwapRole.INITIATOR,
                secretPreimageHex = "ab".repeat(32),
                secretHashHex = "cd".repeat(20)
            )
        )
        assertTrue("Public HtlcSwapPersistenceStore must fail closed when AndroidKeyStore is absent", htlcRes.isFailure)
        assertTrue(
            "Failure must be SecurityException, got ${htlcRes.exceptionOrNull()}",
            htlcRes.exceptionOrNull() is SecurityException
        )
        assertFalse(
            "Zero software AES fallback key may be written to SharedPreferences",
            app.getSharedPreferences(htlcPrefsName, Context.MODE_PRIVATE).contains("test_fallback_aes")
        )

        val bridgeStore = BridgeTransferPersistenceStore(app, prefsName = bridgePrefsName)
        val bridgeRes = bridgeStore.upsert(
            TrackedBridgeTransfer(
                requestUuid = "uuid-fail-closed-1",
                direction = BridgeDirection.MINTLAYER_TO_EVM,
                assetSymbol = "ML",
                amountDecimal = 100.0,
                amountAfterFeesDecimal = 99.0,
                receiverAddress = "0x1111111111111111111111111111111111111111",
                depositAddress = "mtc1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq"
            )
        )
        assertTrue("Public BridgeTransferPersistenceStore must fail closed when AndroidKeyStore is absent", bridgeRes.isFailure)
        assertTrue(
            "Failure must be SecurityException, got ${bridgeRes.exceptionOrNull()}",
            bridgeRes.exceptionOrNull() is SecurityException
        )
        assertFalse(
            "Zero software AES fallback key may be written to SharedPreferences",
            app.getSharedPreferences(bridgePrefsName, Context.MODE_PRIVATE).contains("test_fallback_aes")
        )

        // BiometricAuthHelper.canOfferHardwareVaultBinding delegates cleanly to canAuthenticateWithCryptoObject
        assertEquals(
            BiometricAuthHelper.canAuthenticateWithCryptoObject(app),
            BiometricAuthHelper.canOfferHardwareVaultBinding(app)
        )
    }

    @Test
    fun coldDecommissionKeysDialog_showsHardwareAuthUpgradeCardOnlyWhenEligible() {
        val sampleProfile = NonCustodialVaultProfile(
            walletName = "Cold Decommission Vault",
            primaryReceiveAddress = "mtc1qyqszqgpqyqszqgpqyqszqgpqyqszqgpq9z6p8u",
            accountPubKeyHex = "00".repeat(32),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true,
            hardwareAuthBound = false
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                PoolOperatorKeysAndPhraseDialog(
                    role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                    profile = sampleProfile,
                    onRevealPhrase = { it(Result.failure(IllegalStateException("unused"))) },
                    onMarkVerified = {},
                    onWipeWallet = {},
                    onDismiss = {},
                    canUpgradeHardwareAuth = true,
                    onPrepareEncryptCipher = { Result.failure(IllegalStateException("mock")) },
                    onUpgradeToHardwareAuth = { _, cb -> cb(Result.success("Upgraded")) }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_operator_upgrade_hw_auth_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("pool_operator_upgrade_hw_auth_btn").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun coldDecommissionKeysDialog_hidesHardwareAuthUpgradeCardWhenAlreadyBound() {
        val sampleProfile = NonCustodialVaultProfile(
            walletName = "Cold Decommission Vault",
            primaryReceiveAddress = "mtc1qyqszqgpqyqszqgpqyqszqgpqyqszqgpq9z6p8u",
            accountPubKeyHex = "00".repeat(32),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            backupVerified = true,
            hardwareAuthBound = true
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                PoolOperatorKeysAndPhraseDialog(
                    role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                    profile = sampleProfile,
                    onRevealPhrase = { it(Result.failure(IllegalStateException("unused"))) },
                    onMarkVerified = {},
                    onWipeWallet = {},
                    onDismiss = {},
                    canUpgradeHardwareAuth = false,
                    onPrepareEncryptCipher = { Result.failure(IllegalStateException("mock")) },
                    onUpgradeToHardwareAuth = { _, cb -> cb(Result.success("Upgraded")) }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pool_operator_upgrade_hw_auth_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("pool_operator_upgrade_hw_auth_btn").assertDoesNotExist()
    }

    @Test
    fun viewModel_upgradePoolOperatorToHardwareAuth_migratesColdDecommissionVault() {
        val fakeCrypto = object : MintlayerCryptoEngine {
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

        val vm = MintlayerSurveillanceViewModel(
            application = app,
            autoStartNetworkSync = false,
            cryptoEngine = fakeCrypto,
            walletKeyProviderOverride = TestVaultKeyProviders.inMemoryWalletKeyProvider(),
            poolOpsKeyProviderOverride = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider()
        )
        try {
            val mnemonic24 =
                "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon " +
                    "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon art"

            val createRes = AtomicReference<Result<NonCustodialVaultProfile>?>(null)
            vm.createOrImportPoolOperatorWallet(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                rawMnemonic = mnemonic24,
                backupVerified = true,
                requireHardwareUserAuth = false
            ) { createRes.set(it) }

            val deadline1 = System.currentTimeMillis() + 5_000L
            while (createRes.get() == null && System.currentTimeMillis() < deadline1) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10L)
            }
            assertTrue("Cold vault creation must succeed", createRes.get()?.isSuccess == true)
            assertFalse(
                "Newly created legacy cold vault starts without hardware CryptoObject requirement",
                vm.requiresPoolOperatorCryptoObjectUnlock(PoolOperatorWalletRole.COLD_DECOMMISSION)
            )

            val wrongAcctCipher = vm.preparePoolOperatorEncryptCipher(PoolOperatorWalletRole.COLD_DECOMMISSION).getOrThrow()
            val wrongAcctRes = AtomicReference<Result<NonCustodialVaultProfile>?>(null)
            vm.upgradePoolOperatorToHardwareAuth(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                unlockedEncryptCipher = wrongAcctCipher,
                expectedAccountId = "mismatched_account_id"
            ) { wrongAcctRes.set(it) }
            val deadlineMismatch = System.currentTimeMillis() + 5_000L
            while (wrongAcctRes.get() == null && System.currentTimeMillis() < deadlineMismatch) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10L)
            }
            assertTrue(
                "Hardware-auth upgrade with mismatched expectedAccountId must fail closed",
                wrongAcctRes.get()?.isFailure == true
            )

            val activeAccountId = vm.coldDecommWalletState.value.profile!!.accountId
            val encryptCipher = vm.preparePoolOperatorEncryptCipher(PoolOperatorWalletRole.COLD_DECOMMISSION).getOrThrow()
            val upgradeRes = AtomicReference<Result<NonCustodialVaultProfile>?>(null)
            vm.upgradePoolOperatorToHardwareAuth(
                role = PoolOperatorWalletRole.COLD_DECOMMISSION,
                unlockedEncryptCipher = encryptCipher,
                expectedAccountId = activeAccountId
            ) { upgradeRes.set(it) }

            val deadline2 = System.currentTimeMillis() + 5_000L
            while (upgradeRes.get() == null && System.currentTimeMillis() < deadline2) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10L)
            }
            assertTrue(
                "Cold vault hardware-auth upgrade must succeed: ${upgradeRes.get()?.exceptionOrNull()}",
                upgradeRes.get()?.isSuccess == true
            )
            assertTrue(
                "Upgraded Cold Decommission Vault must require CryptoObject unlock",
                vm.requiresPoolOperatorCryptoObjectUnlock(PoolOperatorWalletRole.COLD_DECOMMISSION)
            )
            assertTrue(
                "UI state profile must reflect hardwareAuthBound = true",
                vm.coldDecommWalletState.value.profile?.hardwareAuthBound == true
            )
        } finally {
            vm.closeForTest()
        }
    }
}
