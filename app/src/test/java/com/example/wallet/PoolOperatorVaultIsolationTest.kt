package com.example.wallet

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.TestVaultKeyProviders
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsVaultStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class PoolOperatorVaultIsolationTest {

    private class FakeCryptoEngine : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = digest.copyOf(),
                accountPubKeyBlob = digest.copyOf(),
                primaryReceiveAddress = "mtc1q${hex.take(36)}"
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            "mtc1qrecv$index"

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            "mtc1qchg$index"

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
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("00", "00", 250L)
    }

    private val mainMnemonic =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val payoutsMnemonic =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"
    private val coldDecommMnemonic =
        "letter advice cage absurd amount doctor acoustic avoid letter advice cage above"

    @Test
    fun mainWalletAndPoolOperatorRoleVaultsStayStrictlyIsolated() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = FakeCryptoEngine()

        val keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val mainVault = WalletVaultManager(context, cryptoEngine = engine, keyProvider = keyProvider)
        val payoutsVault = WalletVaultManager(
            context = context,
            cryptoEngine = engine,
            keyStoreAlias = WalletVaultManager.POOL_PAYOUTS_KEYSTORE_ALIAS,
            prefsName = WalletVaultManager.POOL_PAYOUTS_PREFS_NAME,
            keyProvider = keyProvider
        )
        val coldVault = WalletVaultManager(
            context = context,
            cryptoEngine = engine,
            keyStoreAlias = WalletVaultManager.COLD_DECOMM_KEYSTORE_ALIAS,
            prefsName = WalletVaultManager.COLD_DECOMM_PREFS_NAME,
            keyProvider = keyProvider
        )

        mainVault.wipeVault()
        payoutsVault.wipeVault()
        coldVault.wipeVault()

        val mainProfile = mainVault.createOrImportVault(mainMnemonic, walletName = "My Main Funds").getOrThrow()
        val payoutsProfile = payoutsVault.createOrImportVault(
            payoutsMnemonic,
            walletName = PoolOperatorWalletRole.PAYOUTS.title,
            backupVerified = false
        ).getOrThrow()
        val coldProfile = coldVault.createOrImportVault(
            coldDecommMnemonic,
            walletName = PoolOperatorWalletRole.COLD_DECOMMISSION.title,
            backupVerified = true
        ).getOrThrow()

        // 1. All 3 wallets derive distinct addresses and never leak across SharedPreferences vaults
        assertNotEquals(mainProfile.primaryReceiveAddress, payoutsProfile.primaryReceiveAddress)
        assertNotEquals(mainProfile.primaryReceiveAddress, coldProfile.primaryReceiveAddress)
        assertNotEquals(payoutsProfile.primaryReceiveAddress, coldProfile.primaryReceiveAddress)

        // 2. Main Wallet switcher ONLY contains Main Wallet (zero Pool Operator accounts mixed in)
        assertEquals(1, mainVault.listAccounts().size)
        assertEquals(mainProfile.primaryReceiveAddress, mainVault.loadProfile()?.primaryReceiveAddress)

        // 3. Recovery phrases decrypt strictly from their own isolated vault
        assertEquals(mainMnemonic, mainVault.withDecryptedSecret { m, _ -> m }.getOrThrow())
        assertEquals(payoutsMnemonic, payoutsVault.withDecryptedSecret { m, _ -> m }.getOrThrow())
        assertEquals(coldDecommMnemonic, coldVault.withDecryptedSecret { m, _ -> m }.getOrThrow())

        // 4. Backup verification on Payouts does not mutate Main Wallet
        assertFalse(payoutsVault.loadProfile()!!.backupVerified)
        payoutsVault.markBackupVerified()
        assertTrue(payoutsVault.loadProfile()!!.backupVerified)
        assertFalse(mainVault.loadProfile()!!.backupVerified)

        // 5. Distinct-role validator rejects reusing Main or other Pool Operator addresses
        val mainReuseErr = WalletVaultManager.validateDistinctRoleAddress(
            candidateAddress = mainProfile.primaryReceiveAddress,
            mainWalletAddresses = listOf(mainProfile.primaryReceiveAddress),
            otherRoleAddress = coldProfile.primaryReceiveAddress
        )
        assertNotNull(mainReuseErr)

        val crossRoleErr = WalletVaultManager.validateDistinctRoleAddress(
            candidateAddress = coldProfile.primaryReceiveAddress,
            mainWalletAddresses = listOf(mainProfile.primaryReceiveAddress),
            otherRoleAddress = coldProfile.primaryReceiveAddress
        )
        assertNotNull(crossRoleErr)

        val distinctOk = WalletVaultManager.validateDistinctRoleAddress(
            candidateAddress = payoutsProfile.primaryReceiveAddress,
            mainWalletAddresses = listOf(mainProfile.primaryReceiveAddress),
            otherRoleAddress = coldProfile.primaryReceiveAddress
        )
        assertNull(distinctOk)

        // 6. Wiping Pool Payouts leaves Main Wallet and Cold Decommission completely intact
        payoutsVault.wipeVault()
        assertFalse(payoutsVault.hasVault())
        assertTrue(mainVault.hasVault())
        assertTrue(coldVault.hasVault())
        assertEquals(mainMnemonic, mainVault.withDecryptedSecret { m, _ -> m }.getOrThrow())
        assertEquals(coldDecommMnemonic, coldVault.withDecryptedSecret { m, _ -> m }.getOrThrow())
    }

    @Test
    fun legacyPayoutsVaultMigratesIntoMainWalletWithoutHijackingActiveAccountOrTouchingColdVault() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = FakeCryptoEngine()

        val keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val mainVault = WalletVaultManager(context, cryptoEngine = engine, keyProvider = keyProvider)
        val legacyPayoutsVault = WalletVaultManager(
            context = context,
            cryptoEngine = engine,
            keyStoreAlias = WalletVaultManager.POOL_PAYOUTS_KEYSTORE_ALIAS,
            prefsName = WalletVaultManager.POOL_PAYOUTS_PREFS_NAME,
            keyProvider = keyProvider
        )
        val coldVault = WalletVaultManager(
            context = context,
            cryptoEngine = engine,
            keyStoreAlias = WalletVaultManager.COLD_DECOMM_KEYSTORE_ALIAS,
            prefsName = WalletVaultManager.COLD_DECOMM_PREFS_NAME,
            keyProvider = keyProvider
        )

        mainVault.wipeVault()
        legacyPayoutsVault.wipeVault()
        coldVault.wipeVault()

        val mainProfile = mainVault.createOrImportVault(mainMnemonic, walletName = "Main Personal").getOrThrow()
        val legacyProfile = legacyPayoutsVault.createOrImportVault(
            payoutsMnemonic,
            walletName = PoolOperatorWalletRole.PAYOUTS.title,
            backupVerified = true
        ).getOrThrow()
        val coldProfile = coldVault.createOrImportVault(
            coldDecommMnemonic,
            walletName = PoolOperatorWalletRole.COLD_DECOMMISSION.title,
            backupVerified = true
        ).getOrThrow()

        // Migrate legacy Pool Payouts vault into Main Wallet without switching away from active Main account
        val migratedProfile = legacyPayoutsVault.withDecryptedSecret { mnemonic, passphrase ->
            mainVault.createOrImportVault(
                rawMnemonic = mnemonic,
                passphrase = passphrase,
                walletName = "Pool Payouts (Imported)",
                backupVerified = legacyProfile.backupVerified,
                switchToNewAccount = false
            ).getOrThrow()
        }.getOrThrow()

        assertEquals(legacyProfile.primaryReceiveAddress, migratedProfile.primaryReceiveAddress)
        assertEquals(2, mainVault.listAccounts().size)
        // Active Main Wallet account stays "Main Personal"
        assertEquals(mainProfile.accountId, mainVault.getActiveAccountId())
        // After verified import, legacy isolated slot is wiped cleanly
        legacyPayoutsVault.wipeVault()
        assertFalse(legacyPayoutsVault.hasVault())

        // Cold Decommission Vault remains strictly isolated and cannot reuse any Main Wallet address
        assertTrue(coldVault.hasVault())
        assertEquals(coldProfile.primaryReceiveAddress, coldVault.loadProfile()?.primaryReceiveAddress)
        assertNotNull(
            WalletVaultManager.validateDistinctRoleAddress(
                candidateAddress = migratedProfile.primaryReceiveAddress,
                mainWalletAddresses = mainVault.listAccounts().map { it.primaryReceiveAddress },
                otherRoleAddress = null
            )
        )
    }

    @Test
    fun poolOpsCompanionVaultStoreRemainsStrictlyIsolatedFromAllWalletVaults() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = FakeCryptoEngine()
        val walletKeyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val poolOpsKeyProvider = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider()

        // 1. Verify PoolOpsVaultStore uses strictly disjoint SharedPreferences file & Keystore alias
        val allPrefsNames = setOf(
            "ml_noncustodial_wallet_vault_v1",
            WalletVaultManager.POOL_PAYOUTS_PREFS_NAME,
            WalletVaultManager.COLD_DECOMM_PREFS_NAME,
            PoolOpsVaultStore.PREFS_NAME
        )
        assertEquals("Every vault and PoolOps store must use a distinct SharedPreferences file", 4, allPrefsNames.size)

        val allKeystoreAliases = setOf(
            WalletVaultManager.DEFAULT_KEYSTORE_ALIAS,
            WalletVaultManager.POOL_PAYOUTS_KEYSTORE_ALIAS,
            WalletVaultManager.COLD_DECOMM_KEYSTORE_ALIAS,
            PoolOpsVaultStore.DEFAULT_KEYSTORE_ALIAS
        )
        assertEquals("Every vault and PoolOps store must use a distinct AndroidKeyStore alias", 4, allKeystoreAliases.size)

        val mainVault = WalletVaultManager(context, cryptoEngine = engine, keyProvider = walletKeyProvider)
        val coldVault = WalletVaultManager(
            context = context,
            cryptoEngine = engine,
            keyStoreAlias = WalletVaultManager.COLD_DECOMM_KEYSTORE_ALIAS,
            prefsName = WalletVaultManager.COLD_DECOMM_PREFS_NAME,
            keyProvider = walletKeyProvider
        )
        val poolOpsVault = PoolOpsVaultStore(context, keyProvider = poolOpsKeyProvider)

        mainVault.wipeVault()
        coldVault.wipeVault()
        poolOpsVault.clearPairing()

        mainVault.createOrImportVault(mainMnemonic, walletName = "Main Isolated").getOrThrow()
        coldVault.createOrImportVault(coldDecommMnemonic, walletName = "Cold Isolated").getOrThrow()
        poolOpsVault.savePairing(
            PoolOpsPairingConfig(
                nodeId = "staker-prod-01",
                label = "Production Staker",
                baseUrl = "https://staker-prod.ts.net:3001",
                certFingerprintSha256 = "ab".repeat(32)
            ),
            rawBearerToken = "mlpo_companion_isolated_secret_token"
        ).getOrThrow()

        // 2. Verify zero cross-contamination between PoolOpsVaultStore prefs and wallet vault prefs
        val poolOpsRawDump = context.getSharedPreferences(PoolOpsVaultStore.PREFS_NAME, Context.MODE_PRIVATE).all.toString()
        val mainRawDump = context.getSharedPreferences("ml_noncustodial_wallet_vault_v1", Context.MODE_PRIVATE).all.toString()
        assertFalse("PoolOps prefs must never contain wallet seed phrases or accounts", poolOpsRawDump.contains("vault_accounts_json"))
        assertFalse("PoolOps prefs must never store plaintext bearer token", poolOpsRawDump.contains("mlpo_companion_isolated_secret_token"))
        assertFalse("Main wallet prefs must never contain PoolOps bearer token or node_id", mainRawDump.contains("staker-prod-01"))

        // 3. Clearing PoolOpsVaultStore pairing MUST NOT affect Main or Cold Decommission vaults
        poolOpsVault.clearPairing()
        assertFalse(poolOpsVault.isPaired())
        assertNull(poolOpsVault.loadDecryptedToken())
        assertTrue(mainVault.hasVault())
        assertTrue(coldVault.hasVault())
        assertEquals(mainMnemonic, mainVault.withDecryptedSecret { m, _ -> m }.getOrThrow())
        assertEquals(coldDecommMnemonic, coldVault.withDecryptedSecret { m, _ -> m }.getOrThrow())

        // 4. Re-pair PoolOpsVaultStore, then wipe Cold Decommission vault -> PoolOps pairing stays intact
        poolOpsVault.savePairing(
            PoolOpsPairingConfig(
                nodeId = "staker-prod-01",
                label = "Production Staker",
                baseUrl = "https://staker-prod.ts.net:3001",
                certFingerprintSha256 = "ab".repeat(32)
            ),
            rawBearerToken = "mlpo_companion_isolated_secret_token"
        ).getOrThrow()
        coldVault.wipeVault()
        assertFalse(coldVault.hasVault())
        assertTrue(poolOpsVault.isPaired())
        assertEquals("mlpo_companion_isolated_secret_token", poolOpsVault.loadDecryptedToken())

        mainVault.wipeVault()
        poolOpsVault.clearPairing()
    }
}
