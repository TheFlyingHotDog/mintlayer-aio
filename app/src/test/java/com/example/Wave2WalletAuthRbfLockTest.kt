package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.remote.MintlayerApiV2Client
import com.example.ui.components.InAppAuthPromptGuard
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinEsploraPort
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedBtcAddressState
import com.example.wallet.EsploraAddressStats
import com.example.wallet.EsploraUtxoItem
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.PendingOutpoint
import com.example.wallet.PendingSpentChain
import com.example.wallet.PendingSpentUtxoTracker
import com.example.wallet.SendAssetRequest
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletVaultManager
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 2 security & correctness regression suite covering:
 *  - P1-1: Keystore hardware-auth CryptoObject binding, backward compatibility for existing wallets,
 *          fail-closed BTC derivation on vault creation, and no silent seed decryption on sync.
 *  - P1-4: PendingSpentUtxoTracker TTL/reconciliation & UTXO exclusion across consecutive BTC (RBF)
 *          and Mintlayer sends.
 *  - P1-5: InAppAuthPromptGuard deferred App Lock state machine closing the background/cancel/expiry
 *          bypass while preserving legitimate ConfirmDeviceCredentialActivity PIN/Pattern return.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Wave2WalletAuthRbfLockTest {

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 29 + index * 19 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private val validMlRecipient = deterministicMtc(0, 42)
    private val validMlChange = deterministicMtc(1, 0)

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
        ): Long = 220L + inputs.size * 100L + outputs.size * 48L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult {
            val tag = inputs.joinToString("|") { "${it.sourceIdHex}:${it.outputIndex}" }
            val txId = MessageDigest.getInstance("SHA-256").digest(tag.toByteArray())
                .joinToString("") { "%02x".format(it) }
            return SignedTransferTransactionResult(
                txId = txId,
                signedTxHex = "0100" + txId,
                estimatedSizeBytes = 250L
            )
        }
    }

    @After
    fun tearDown() {
        InAppAuthPromptGuard.resetForTests()
    }

    // =========================================================================
    // P1-1: KEYSTORE CRYPTOOBJECT, MIGRATION, FAIL-CLOSED BTC & NO SILENT SYNC
    // =========================================================================

    @Test
    fun p1_1_prepareDecryptCipher_roundTripsViaCryptoObjectAndRejectsCrossAccountCipher() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_wave2_crypto_obj_alias",
            prefsName = "test_wave2_crypto_obj_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val profA = vault.createOrImportVault(mnemonicA, "pass-A", "Account A", backupVerified = true).getOrThrow()
        val profB = vault.createOrImportVault(mnemonicB, "pass-B", "Account B", backupVerified = true).getOrThrow()

        val preparedB = vault.prepareDecryptCipher(expectedAccountId = profB.accountId).getOrThrow()
        assertEquals(profB.accountId, preparedB.accountId)
        assertTrue(preparedB.toCryptoObject().cipher === preparedB.cipher)

        val decryptedB = vault.withDecryptedSecret(
            expectedAccountId = profB.accountId,
            unlockedCipher = preparedB.cipher
        ) { m, p -> m to p }.getOrThrow()
        assertEquals(mnemonicB to "pass-B", decryptedB)

        // Prepare cipher for Account A, then switch active account to B and attempt to misuse A's cipher
        vault.switchActiveAccount(profA.accountId)
        val preparedA = vault.prepareDecryptCipher(expectedAccountId = profA.accountId).getOrThrow()
        vault.switchActiveAccount(profB.accountId)

        val wrongCipherAttempt = vault.withDecryptedSecret(
            expectedAccountId = profB.accountId,
            unlockedCipher = preparedA.cipher
        ) { m, _ -> m }
        assertTrue(
            "CryptoObject cipher prepared for Account A MUST be rejected when decrypting Account B",
            wrongCipherAttempt.isFailure
        )
        vault.wipeVault()
    }

    @Test
    fun p1_1_hardwareAuthBoundVault_enforcesCryptoObjectUnlockAndMigratesLegacyWalletSafely() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_wave2_hw_auth_alias",
            prefsName = "test_wave2_hw_auth_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        // Creating a hardware-auth-bound vault without an unlocked encrypt Cipher MUST fail closed
        val missingCipherCreate = vault.createOrImportVault(
            rawMnemonic = mnemonicA,
            passphrase = "secret",
            walletName = "HW Vault",
            requireHardwareUserAuth = true,
            unlockedEncryptCipher = null
        )
        assertTrue(missingCipherCreate.isFailure)
        assertFalse(vault.hasVault())

        // 1) Legacy account (existing device compatibility) decrypts cleanly without CryptoObject
        val legacyProfile = vault.createOrImportVault(
            rawMnemonic = mnemonicA,
            passphrase = "legacy-pass",
            walletName = "Legacy Wallet"
        ).getOrThrow()
        assertFalse(vault.requiresCryptoObjectUnlock(legacyProfile.accountId))
        assertEquals(
            mnemonicA to "legacy-pass",
            vault.withDecryptedSecret(expectedAccountId = legacyProfile.accountId) { m, p -> m to p }.getOrThrow()
        )

        // 2) Atomically migrate legacy account to dedicated hardware-auth-bound key alias
        val encryptCipher = vault.prepareEncryptCipherForHardwareAuth().getOrThrow()
        val migrated = vault.migrateAccountToHardwareAuth(
            expectedAccountId = legacyProfile.accountId,
            unlockedEncryptCipher = encryptCipher
        ).getOrThrow()
        assertEquals(legacyProfile.accountId, migrated.accountId)
        assertTrue(vault.requiresCryptoObjectUnlock(migrated.accountId))

        // 3) Attempting to decrypt hardware-auth-bound account WITHOUT unlockedCipher MUST fail closed
        val noCipherAttempt = vault.withDecryptedSecret(expectedAccountId = migrated.accountId) { m, _ -> m }
        assertTrue(
            "Hardware-auth-bound vault MUST fail closed when unlockedCipher is omitted",
            noCipherAttempt.isFailure
        )

        // 4) Decrypting with prepared CryptoObject Cipher succeeds cleanly
        val preparedDecrypt = vault.prepareDecryptCipher(expectedAccountId = migrated.accountId).getOrThrow()
        assertTrue(preparedDecrypt.hardwareAuthBound)
        assertEquals(
            mnemonicA to "legacy-pass",
            vault.withDecryptedSecret(
                expectedAccountId = migrated.accountId,
                unlockedCipher = preparedDecrypt.cipher
            ) { m, p -> m to p }.getOrThrow()
        )
        vault.wipeVault()
    }

    @Test
    fun p1_1_createOrImportVault_failsClosedWhenBitcoinAccountDerivationThrows() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_wave2_btc_failclosed_alias",
            prefsName = "test_wave2_btc_failclosed_prefs",
            btcAccountDeriver = { _, _ -> throw IllegalStateException("Simulated secp256k1 BTC failure") },
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val result = vault.createOrImportVault(mnemonicA, null, "Fail-Closed Vault")
        assertTrue("createOrImportVault MUST fail closed when BTC derivation throws", result.isFailure)
        assertFalse("Failed import MUST NOT persist a half-initialized vault", vault.hasVault())
        vault.wipeVault()
    }

    @Test
    fun p1_1_ensureBitcoinAccountsDerived_neverSilentlyDecryptsOnSyncAndSucceedsWhenAuthorized() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefsName = "test_wave2_no_silent_btc_prefs"
        val deriverCalls = AtomicInteger(0)
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_wave2_no_silent_btc_alias",
            prefsName = prefsName,
            btcAccountDeriver = { m, p ->
                deriverCalls.incrementAndGet()
                BitcoinCryptoEngine.deriveMainnetAccounts(m, p)
            },
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val created = vault.createOrImportVault(mnemonicA, null, "Legacy Pre-BTC").getOrThrow()
        assertEquals(1, deriverCalls.get())

        // Simulate a legacy vault stored before BTC BIP-84/BIP-49 xpubs existed
        val prefs = app.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString("vault_accounts_json_v2", "[]")!!)
        arr.getJSONObject(0).put("btcSegwitZpub", "")
        arr.getJSONObject(0).put("btcNestedSegwitYpub", "")
        prefs.edit().putString("vault_accounts_json_v2", arr.toString()).commit()

        assertTrue(vault.needsBitcoinAccountDerivation(created.accountId))

        // Passive sync call (userAuthorized = false, unlockedCipher = null) MUST NOT decrypt or derive!
        val passiveProfile = vault.ensureBitcoinAccountsDerived(targetAccountId = created.accountId)
        assertEquals("Passive sync MUST NOT decrypt seed or invoke BTC deriver", 1, deriverCalls.get())
        assertTrue(passiveProfile?.btcSegwitZpub.isNullOrBlank())
        assertTrue(vault.needsBitcoinAccountDerivation(created.accountId))

        // Explicit user-authorized call derives & persists watch-only BTC xpubs cleanly
        val authorizedProfile = vault.deriveBitcoinAccountsWithAuthorization(targetAccountId = created.accountId).getOrThrow()
        assertEquals(2, deriverCalls.get())
        assertTrue(authorizedProfile.btcSegwitZpub.startsWith("zpub"))
        assertTrue(authorizedProfile.btcNestedSegwitYpub.startsWith("ypub"))
        assertFalse(vault.needsBitcoinAccountDerivation(created.accountId))
        vault.wipeVault()
    }

    // =========================================================================
    // P1-4: PENDING SPENT UTXO TRACKER, BTC RBF PREVENTION & ML DOUBLE-SPEND
    // =========================================================================

    @Test
    fun p1_4_pendingSpentUtxoTracker_handlesTtlReconciliationAndAccountChainIsolation() {
        val nowMs = AtomicLong(1_000_000L)
        val tracker = PendingSpentUtxoTracker(ttlMs = 60_000L, clockMs = { nowMs.get() })

        val txA = "aa".repeat(32)
        val txB = "bb".repeat(32)
        tracker.markSpent(PendingSpentChain.BITCOIN, "acct_1", listOf(PendingOutpoint(txA, 0)), "spend_1")
        tracker.markSpent(PendingSpentChain.BITCOIN, "acct_2", listOf(PendingOutpoint(txB, 1)), "spend_2")
        tracker.markSpent(PendingSpentChain.MINTLAYER, "acct_1", listOf(PendingOutpoint(txA, 0)), "ml_spend_1")

        assertTrue(tracker.isSpent(PendingSpentChain.BITCOIN, txA, 0))
        assertTrue(tracker.isSpent(PendingSpentChain.BITCOIN, txB, 1))
        assertTrue(tracker.isSpent(PendingSpentChain.MINTLAYER, txA, 0))

        // Reconciling acct_2 with empty live set evicts acct_2's txB:1 without touching acct_1 or MINTLAYER
        tracker.reconcileWithChainUtxos(PendingSpentChain.BITCOIN, "acct_2", emptySet())
        assertFalse(tracker.isSpent(PendingSpentChain.BITCOIN, txB, 1))
        assertTrue(tracker.isSpent(PendingSpentChain.BITCOIN, txA, 0))
        assertTrue(tracker.isSpent(PendingSpentChain.MINTLAYER, txA, 0))

        // Lagging explorer STILL lists txA:0 -> tracker MUST retain it as pending-spent
        tracker.reconcileWithChainUtxos(PendingSpentChain.BITCOIN, "acct_1", setOf("$txA:0"))
        assertTrue(tracker.isSpent(PendingSpentChain.BITCOIN, txA, 0))

        // Once explorer reflects the spend (txA:0 absent), reconcile evicts it cleanly
        tracker.reconcileWithChainUtxos(PendingSpentChain.BITCOIN, "acct_1", emptySet())
        assertFalse(tracker.isSpent(PendingSpentChain.BITCOIN, txA, 0))
        assertTrue("Reconciling BITCOIN must never evict MINTLAYER entries", tracker.isSpent(PendingSpentChain.MINTLAYER, txA, 0))

        // TTL expiry releases dropped mempool tx automatically
        nowMs.addAndGet(60_000L)
        assertFalse("Expired pending-spent entry must auto-release after TTL", tracker.isSpent(PendingSpentChain.MINTLAYER, txA, 0))
    }

    @Test
    fun p1_4_bitcoinConsecutiveSends_excludePendingSpentUtxosAndPreventAccidentalRbf() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_wave2_btc_rbf_alias",
            prefsName = "test_wave2_btc_rbf_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(mnemonicA, null, "BTC RBF Test", backupVerified = true).getOrThrow()
        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val acctB = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicB, null)

        val utxo1 = BitcoinUtxoInputSpec(
            txid = "11".repeat(32),
            vout = 0,
            valueSats = 200_000L,
            address = acctA.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            confirmed = true
        )
        val utxo2 = BitcoinUtxoInputSpec(
            txid = "22".repeat(32),
            vout = 1,
            valueSats = 150_000L,
            address = acctA.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            confirmed = true
        )

        val failNextBroadcast = AtomicBoolean(true)
        val explorerStillShowsUtxo1 = AtomicBoolean(true)
        val broadcastCount = AtomicInteger(0)

        val fakeEsplora = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats {
                return if (address.equals(acctA.primarySegwitAddress, ignoreCase = true)) {
                    val sats = (if (explorerStillShowsUtxo1.get()) utxo1.valueSats else 0L) + utxo2.valueSats
                    EsploraAddressStats(address, confirmedFundedSats = sats, confirmedSpentSats = 0L, confirmedTxCount = 1)
                } else {
                    EsploraAddressStats(address)
                }
            }

            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> {
                if (!address.equals(acctA.primarySegwitAddress, ignoreCase = true)) return emptyList()
                return buildList {
                    if (explorerStillShowsUtxo1.get()) add(EsploraUtxoItem(utxo1.txid, utxo1.vout, utxo1.valueSats, true))
                    add(EsploraUtxoItem(utxo2.txid, utxo2.vout, utxo2.valueSats, true))
                }
            }

            override suspend fun fetchAddressTxsJson(address: String): JSONArray = JSONArray()
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations(10, 5, 2, 1, 1, true)
            override suspend fun fetchChainTipHeight(): Long = 890_000L
            override suspend fun fetchBtcSpotPriceUsd(): Double = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> {
                val n = broadcastCount.incrementAndGet()
                return if (failNextBroadcast.get()) {
                    Result.failure(IOException("Esplora mempool temporarily unavailable"))
                } else {
                    Result.success("%064x".format(n))
                }
            }
        }

        val engine = BitcoinWalletSyncAndTxEngine(esplora = fakeEsplora, gapLimit = 2, maxIndicesPerBranch = 4)
        val staleSnapshot = BitcoinWalletSnapshot(
            primarySegwitAddress = acctA.primarySegwitAddress,
            primaryNestedSegwitAddress = acctA.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = acctA.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = acctA.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 1,
            nextUnusedNestedSegwitReceiveAddress = acctA.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 1,
            nextUnusedSegwitChangeAddress = acctA.primarySegwitAddress,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = utxo1.valueSats + utxo2.valueSats,
            unconfirmedDeltaSats = 0L,
            chainTipHeight = 890_000L,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = BitcoinFeeRecommendations(10, 5, 2, 1, 1, true),
            derivedAddresses = listOf(
                DerivedBtcAddressState(
                    address = acctA.primarySegwitAddress,
                    addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                    chainType = HdChainType.EXTERNAL,
                    index = 0,
                    confirmedSats = utxo1.valueSats + utxo2.valueSats,
                    txCount = 1
                )
            ),
            spendableUtxos = listOf(utxo1, utxo2),
            transactions = emptyList()
        )

        // 1) Prepare tx1 -> selects largest UTXO (utxo1). Broadcast FAILS -> utxo1 MUST remain spendable!
        val plan1 = engine.prepareBtcSend(staleSnapshot, acctB.primarySegwitAddress, 50_000L, 5, profile.accountId).getOrThrow()
        assertEquals(listOf(utxo1.txid), plan1.selectedInputs.map { it.txid })
        val failedBroadcast = engine.signAndBroadcastBtcSend(vault, plan1)
        assertTrue(failedBroadcast.isFailure)
        assertFalse(
            "Failed broadcast must NEVER lock inputs as pending-spent",
            engine.pendingSpentTracker.isSpent(PendingSpentChain.BITCOIN, utxo1.txid, utxo1.vout)
        )

        // 2) Retry tx1 -> succeeds -> utxo1 is immediately marked pending-spent
        failNextBroadcast.set(false)
        val ok1 = engine.signAndBroadcastBtcSend(vault, plan1)
        assertTrue("Tx1 broadcast should succeed: ${ok1.exceptionOrNull()}", ok1.isSuccess)
        assertTrue(engine.pendingSpentTracker.isSpent(PendingSpentChain.BITCOIN, utxo1.txid, utxo1.vout))

        // 3) Sync against lagging Esplora (still returning utxo1) -> snapshot MUST exclude utxo1!
        val syncedLagging = engine.syncBitcoinWallet(profile)
        assertEquals(listOf(utxo2.txid), syncedLagging.spendableUtxos.map { it.txid })

        // 4) Consecutive send on the SAME stale snapshot MUST exclude utxo1 and select utxo2 (no RBF collision!)
        val plan2 = engine.prepareBtcSend(staleSnapshot, acctB.primarySegwitAddress, 50_000L, 5, profile.accountId).getOrThrow()
        assertEquals(listOf(utxo2.txid), plan2.selectedInputs.map { it.txid })
        assertNotEquals(plan1.selectedInputs.first().txid, plan2.selectedInputs.first().txid)

        val ok2 = engine.signAndBroadcastBtcSend(vault, plan2)
        assertTrue("Tx2 broadcast should succeed: ${ok2.exceptionOrNull()}", ok2.isSuccess)

        // 5) Third send on stale snapshot when both UTXOs are pending-spent MUST fail with clear mempool message
        val plan3 = engine.prepareBtcSend(staleSnapshot, acctB.primarySegwitAddress, 50_000L, 5, profile.accountId)
        assertTrue(plan3.isFailure)
        assertTrue(plan3.exceptionOrNull()?.message.orEmpty().contains("pending mempool", ignoreCase = true))

        // 6) Once Esplora stops returning utxo1, sync reconciles and evicts utxo1 from tracker
        explorerStillShowsUtxo1.set(false)
        engine.syncBitcoinWallet(profile)
        assertFalse(engine.pendingSpentTracker.isSpent(PendingSpentChain.BITCOIN, utxo1.txid, utxo1.vout))
        vault.wipeVault()
    }

    @Test
    fun p1_4_mintlayerConsecutiveSends_excludePendingSpentCoinAndTokenUtxos() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCrypto,
            keyStoreAlias = "test_wave2_ml_utxo_alias",
            prefsName = "test_wave2_ml_utxo_prefs",
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(mnemonicA, null, "ML Pending Test", backupVerified = true).getOrThrow()

        val failNextSubmit = AtomicBoolean(true)
        val submitCount = AtomicInteger(0)
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val n = submitCount.incrementAndGet()
                val code = if (failNextSubmit.get()) 500 else 200
                val body = if (code == 200) """{"tx_id":"${"%064x".format(n)}"}""" else """{"error":"mempool busy"}"""
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val apiClient = MintlayerApiV2Client(httpClient = mockHttp)
        val txBuilder = MintlayerTransactionBuilder(cryptoEngine = fakeCrypto, apiClient = apiClient)

        val coin1 = SpendableUtxoInputSpec(
            sourceIdHex = "a1".repeat(32),
            outputIndex = 0,
            ownerAddress = profile.primaryReceiveAddress,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = BigInteger("50000000000000") // 500 ML
        )
        val coin2 = SpendableUtxoInputSpec(
            sourceIdHex = "b2".repeat(32),
            outputIndex = 1,
            ownerAddress = profile.primaryReceiveAddress,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = BigInteger("30000000000000") // 300 ML
        )
        val tok1 = SpendableUtxoInputSpec(
            sourceIdHex = "c3".repeat(32),
            outputIndex = 0,
            ownerAddress = profile.primaryReceiveAddress,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            coinAtoms = BigInteger.ZERO,
            tokenId = "tmltk1demo",
            tokenAtoms = BigInteger("1000")
        )
        val staleMlSnapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = profile.primaryReceiveAddress,
            nextUnusedReceiveAddress = profile.primaryReceiveAddress,
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = validMlChange,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 700_000L,
            spendableMlAtoms = coin1.coinAtoms + coin2.coinAtoms,
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = listOf(coin1, coin2, tok1),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val feeRate = BigInteger("100000000000")

        // 1) Prepare Native ML send 1 (uses coin1), broadcast FAILS -> coin1 NOT locked
        val plan1 = txBuilder.prepareSendPlan(
            snapshot = staleMlSnapshot,
            recipientAddress = validMlRecipient,
            assetRequest = SendAssetRequest.NativeMl(BigInteger("10000000000000")),
            feeRateOverrideAtomsPerKb = feeRate,
            accountId = profile.accountId
        ).getOrThrow()
        assertEquals(listOf(coin1.sourceIdHex), plan1.selectedInputs.map { it.sourceIdHex })
        assertTrue(txBuilder.signAndBroadcast(vault, plan1).isFailure)
        assertFalse(txBuilder.pendingSpentTracker.isSpent(PendingSpentChain.MINTLAYER, coin1.sourceIdHex, coin1.outputIndex))

        // 2) Broadcast succeeds -> coin1 marked pending-spent
        failNextSubmit.set(false)
        assertTrue(txBuilder.signAndBroadcast(vault, plan1).isSuccess)
        assertTrue(txBuilder.pendingSpentTracker.isSpent(PendingSpentChain.MINTLAYER, coin1.sourceIdHex, coin1.outputIndex))

        // 3) Token send on SAME stale snapshot MUST exclude coin1 and pick tok1 + coin2 for fee
        val tokenPlan = txBuilder.prepareSendPlan(
            snapshot = staleMlSnapshot,
            recipientAddress = validMlRecipient,
            assetRequest = SendAssetRequest.Mls01TokenOrNft(
                tokenId = "tmltk1demo",
                symbol = "DEMO",
                decimals = 2,
                amountAtoms = BigInteger("500")
            ),
            feeRateOverrideAtomsPerKb = feeRate,
            accountId = profile.accountId
        ).getOrThrow()
        val tokenPlanSources = tokenPlan.selectedInputs.map { it.sourceIdHex }.toSet()
        assertFalse("Pending-spent coin1 must be excluded from consecutive ML send", coin1.sourceIdHex in tokenPlanSources)
        assertTrue(tok1.sourceIdHex in tokenPlanSources)
        assertTrue(coin2.sourceIdHex in tokenPlanSources)
        assertTrue(txBuilder.signAndBroadcast(vault, tokenPlan).isSuccess)

        // 4) Third send on SAME stale snapshot fails cleanly because all coin UTXOs are pending-spent
        val plan3 = txBuilder.prepareSendPlan(
            snapshot = staleMlSnapshot,
            recipientAddress = validMlRecipient,
            assetRequest = SendAssetRequest.NativeMl(BigInteger("1000000000000")),
            feeRateOverrideAtomsPerKb = feeRate,
            accountId = profile.accountId
        )
        assertTrue(plan3.isFailure)
        assertTrue(plan3.exceptionOrNull()?.message.orEmpty().contains("pending mempool", ignoreCase = true))
        vault.wipeVault()
    }

    // =========================================================================
    // P1-5: IN-APP AUTH PROMPT GUARD APP LOCK BYPASS CLOSURE
    // =========================================================================

    @Test
    fun p1_5_inAppAuthPromptGuard_closesBackgroundCancelExpiryAndScreenOffBypassesWhilePreservingPinSuccess() {
        val fakeClockMs = AtomicLong(10_000L)
        InAppAuthPromptGuard.resetForTests { fakeClockMs.get() }
        val deferredLockCallbacks = AtomicInteger(0)
        val listener: () -> Unit = { deferredLockCallbacks.incrementAndGet() }
        InAppAuthPromptGuard.setDeferredLockListener(listener)

        // 1) No prompt active -> onHostStoppedWhileAppLockEnabled returns false (caller locks immediately)
        assertFalse(InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled())
        assertFalse(InAppAuthPromptGuard.isPendingLockAfterPrompt())

        // 2) Legitimate PIN/Pattern flow (ConfirmDeviceCredentialActivity stops MainActivity, then succeeds)
        InAppAuthPromptGuard.begin()
        assertTrue(InAppAuthPromptGuard.isPromptActive())
        assertTrue("Active prompt defers immediate lock during ConfirmDeviceCredentialActivity", InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled())
        assertTrue(InAppAuthPromptGuard.isPendingLockAfterPrompt())
        InAppAuthPromptGuard.end(succeeded = true)
        assertFalse("Successful PIN/biometric auth must clear pending lock", InAppAuthPromptGuard.isPendingLockAfterPrompt())
        assertFalse(InAppAuthPromptGuard.consumePendingLockAfterPrompt())
        assertEquals("Successful auth must NOT fire deferred lock listener", 0, deferredLockCallbacks.get())

        // 3) BYPASS ATTACK: User presses Home while prompt is active, OS cancels prompt (end(succeeded = false))
        InAppAuthPromptGuard.begin()
        assertTrue(InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled())
        InAppAuthPromptGuard.end(succeeded = false)
        assertEquals("Cancelled prompt after backgrounding MUST fire deferred lock listener immediately", 1, deferredLockCallbacks.get())
        assertTrue("onResume MUST also observe pending lock if listener did not already consume it", InAppAuthPromptGuard.consumePendingLockAfterPrompt())
        assertFalse(InAppAuthPromptGuard.consumePendingLockAfterPrompt())

        // 4) BYPASS ATTACK: Prompt abandoned past SAFETY_EXPIRY_MS after backgrounding
        InAppAuthPromptGuard.begin()
        assertTrue(InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled())
        fakeClockMs.addAndGet(InAppAuthPromptGuard.SAFETY_EXPIRY_MS + 1L)
        assertFalse("Expired prompt must no longer report active", InAppAuthPromptGuard.isPromptActive())
        assertEquals("Expired backgrounded prompt MUST fire deferred lock listener", 2, deferredLockCallbacks.get())
        assertTrue(InAppAuthPromptGuard.consumePendingLockAfterPrompt())

        // 5) Screen turned off / device locked during active prompt -> immediate force cancel + lock
        InAppAuthPromptGuard.begin()
        assertTrue(InAppAuthPromptGuard.isPromptActive())
        InAppAuthPromptGuard.forceCancelOnDeviceLock()
        assertFalse(InAppAuthPromptGuard.isPromptActive())
        assertTrue(InAppAuthPromptGuard.consumePendingLockAfterPrompt())

        // 6) clearDeferredLockListenerIfSame only clears matching reference
        val otherListener: () -> Unit = {}
        InAppAuthPromptGuard.clearDeferredLockListenerIfSame(otherListener)
        InAppAuthPromptGuard.begin()
        InAppAuthPromptGuard.onHostStoppedWhileAppLockEnabled()
        InAppAuthPromptGuard.end(succeeded = false)
        assertEquals(3, deferredLockCallbacks.get())
        InAppAuthPromptGuard.clearDeferredLockListenerIfSame(listener)
    }
}
