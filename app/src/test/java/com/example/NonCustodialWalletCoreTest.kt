package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerOutpoint
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.PreviousAddressSyncHint
import com.example.data.remote.UtxoReconciliationStatus
import com.example.ui.components.NonCustodialWalletCard
import com.example.ui.dialogs.TransactionDetailBottomSheet
import com.example.ui.theme.MyApplicationTheme
import com.example.wallet.Bip39MnemonicEngine
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.StakingPositionFilterPrefs
import com.example.wallet.SendAssetRequest
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletHdIndexerPort
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletIndexerTransientException
import com.example.wallet.WalletTransactionHistoryEngine
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import com.example.wallet.WalletVaultManager
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class NonCustodialWalletCoreTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testMnemonic24 =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon art"

    private fun deterministicMtcAddress(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = (index ushr 8).toByte()
        payload[3] = (index and 0xFF).toByte()
        for (i in 4 until 21) payload[i] = ((branch * 31 + index * 17 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private val fakeCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = ByteArray(32) { 0x11 },
                accountPubKeyBlob = ByteArray(33) { 0x22 },
                primaryReceiveAddress = deterministicMtcAddress(0, 0)
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtcAddress(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtcAddress(1, index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = (160L + inputs.size * 110L + outputs.size * 44L)

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "aa".repeat(32),
            signedTxHex = "deadbeef".repeat(16),
            estimatedSizeBytes = estimateTransferSizeBytes(inputs, outputs)
        )
    }

    @Test
    fun `Bip39MnemonicEngine generates valid 12 and 24 word phrases and validates checksums`() {
        val m12 = Bip39MnemonicEngine.generateMnemonic(12)
        val v12 = Bip39MnemonicEngine.validateMnemonic(m12)
        assertTrue("12-word mnemonic must pass BIP-39 checksum: ${v12.errorMessage}", v12.isValid)
        assertEquals(12, v12.wordCount)

        val m24 = Bip39MnemonicEngine.generateMnemonic(24)
        val v24 = Bip39MnemonicEngine.validateMnemonic(m24)
        assertTrue("24-word mnemonic must pass BIP-39 checksum: ${v24.errorMessage}", v24.isValid)
        assertEquals(24, v24.wordCount)

        // Official BIP-39 vector
        assertTrue(Bip39MnemonicEngine.validateMnemonic(testMnemonic24).isValid)

        // Mutated last word breaks checksum
        val badChecksum = testMnemonic24.replace("art", "abandon")
        assertFalse(Bip39MnemonicEngine.validateMnemonic(badChecksum).isValid)
        assertFalse(Bip39MnemonicEngine.validateMnemonic("notaword ".repeat(12)).isValid)
    }

    @Test
    fun `WalletVaultManager encrypts, decrypts, and wipes mnemonic while keeping watch-only xpub`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCryptoEngine,
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()
        assertFalse(vault.hasVault())

        val created = vault.createOrImportVault(
            rawMnemonic = testMnemonic24,
            passphrase = "secret-pass",
            walletName = "Mojito Test Vault",
            backupVerified = true
        )
        assertTrue(created.isSuccess)
        val profile = created.getOrThrow()
        assertEquals("Mojito Test Vault", profile.walletName)
        assertEquals(deterministicMtcAddress(0, 0), profile.primaryReceiveAddress)
        assertTrue(profile.hasPassphrase)
        assertTrue(vault.hasVault())

        val decrypted = vault.withDecryptedSecret { m, p -> m to p }.getOrThrow()
        assertEquals(testMnemonic24, decrypted.first)
        assertEquals("secret-pass", decrypted.second)

        vault.wipeVault()
        assertFalse(vault.hasVault())
    }

    @Test
    fun `WalletHdSyncEngine performs 20-gap external and change discovery with atom-exact Mojito parity`() = runTest {
        val recv0 = deterministicMtcAddress(0, 0)
        val recv2 = deterministicMtcAddress(0, 2)
        val change1 = deterministicMtcAddress(1, 1)
        val atoms100Ml = BigInteger("10000000000000") // 100 ML
        val atoms50Ml = BigInteger("5000000000000")   // 50 ML
        val atoms25Ml = BigInteger("2500000000000")   // 25 ML
        val atoms400Ml = BigInteger("40000000000000") // 400 ML staked
        val atoms10Ml = BigInteger("1000000000000")   // 10 ML DEX locked

        val fakeIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 740_000L

            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return when (address) {
                    recv0 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = 740_000L,
                        liquidAtoms = atoms100Ml,
                        lockedAtoms = atoms25Ml,
                        lockedOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", "11".repeat(32), 1, true),
                                utxoType = "LockThenTransfer",
                                destination = address,
                                isTokenV1 = false,
                                coinAtoms = atoms25Ml,
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7200L
                            )
                        ),
                        transactionHistoryIds = listOf("aa".repeat(32))
                    )
                    recv2 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = 740_000L,
                        liquidAtoms = BigInteger.ZERO,
                        transactionHistoryIds = listOf("bb".repeat(32))
                    )
                    change1 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = 740_000L,
                        liquidAtoms = atoms50Ml,
                        transactionHistoryIds = listOf("aa".repeat(32), "cc".repeat(32))
                    )
                    else -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 404
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = when (address) {
                recv0 -> listOf(
                    MintlayerParsedUtxo(
                        outpoint = MintlayerOutpoint("Transaction", "11".repeat(32), 0, true),
                        utxoType = "Transfer",
                        destination = address,
                        isTokenV1 = false,
                        coinAtoms = atoms100Ml
                    )
                )
                change1 -> listOf(
                    MintlayerParsedUtxo(
                        outpoint = MintlayerOutpoint("Transaction", "22".repeat(32), 0, true),
                        utxoType = "Transfer",
                        destination = address,
                        isTokenV1 = false,
                        coinAtoms = atoms50Ml
                    )
                )
                else -> emptyList()
            }

            override suspend fun fetchDelegations(address: String): JSONArray? = if (address == recv0) {
                JSONArray().put(
                    JSONObject()
                        .put("delegation_id", "mdelg1qtestdelegation000000000000000000000001")
                        .put("pool_id", "mpool1qtestpool00000000000000000000000000001")
                        .put("spend_destination", recv0)
                        .put("balance", JSONObject().put("atoms", atoms400Ml.toString()))
                )
            } else null

            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? = JSONArray().put(
                JSONObject()
                    .put("order_id", "mordr1qtestorder000000000000000000000000001")
                    .put("conclude_destination", recv2)
                    .put("give_currency", JSONObject().put("type", "Coin"))
                    .put("ask_currency", JSONObject().put("type", "Token"))
                    .put("give_balance", JSONObject().put("atoms", atoms10Ml.toString()))
            )

            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> =
                Triple("GOLD", 8, "")

            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(
            cryptoEngine = fakeCryptoEngine,
            indexer = fakeIndexer,
            gapLimit = 20
        )
        val snap = engine.syncAccount(ByteArray(33) { 0x22 })

        // Verify 20-gap discovery stopped accurately after last used index + 20
        assertEquals(3, snap.nextUnusedReceiveIndex)
        assertEquals(2, snap.nextUnusedChangeIndex)
        assertEquals(deterministicMtcAddress(0, 3), snap.nextUnusedReceiveAddress)
        assertEquals(deterministicMtcAddress(1, 2), snap.nextUnusedChangeAddress)

        // Verify atom-exact Mojito parity buckets
        assertEquals(atoms100Ml + atoms50Ml, snap.spendableMlAtoms) // 150 ML spendable
        assertEquals(atoms400Ml, snap.stakedMlAtoms)                // 400 ML staked
        assertEquals(atoms25Ml, snap.unbondingLockedMlAtoms)        // 25 ML unbonding
        assertEquals(atoms10Ml, snap.dexLockedMlAtoms)              // 10 ML DEX locked
        assertEquals(BigInteger("58500000000000"), snap.totalControlledMlAtoms) // 585 ML total

        // Merged deduplicated tx IDs across 0/0, 0/2, and 1/1 -> 3 unique IDs
        assertEquals(3, snap.mergedTransactionIds.size)

        // Verify MintlayerTransactionBuilder prepares Native ML send plan with exact fee and change
        val txBuilder = MintlayerTransactionBuilder(cryptoEngine = fakeCryptoEngine)
        val recipient = deterministicMtcAddress(0, 99)
        val planRes = txBuilder.prepareSendPlan(
            snapshot = snap,
            recipientAddress = recipient,
            assetRequest = SendAssetRequest.NativeMl(BigInteger("12000000000000")), // 120 ML (needs both UTXOs!)
            feeRateOverrideAtomsPerKb = BigInteger("100000000000") // 1 ML/KB
        )
        assertTrue("Expected valid send plan: ${planRes.exceptionOrNull()}", planRes.isSuccess)
        val plan = planRes.getOrThrow()
        assertEquals(2, plan.selectedInputs.size)
        assertEquals(BigInteger("100000000000"), plan.feeAtoms) // 1 KB -> 1.0 ML fee
        assertEquals(BigInteger("2900000000000"), plan.mlChangeAtoms) // 150 - 120 - 1 = 29 ML change
        assertEquals(deterministicMtcAddress(1, 2), plan.changeAddress)
    }

    @Test
    fun `WalletTransactionHistoryEngine decodes staking tx, exact fees, and promotes MEMPOOL to CONFIRMED`() {
        val ownAddr0 = deterministicMtcAddress(0, 0)
        val ownChange0 = deterministicMtcAddress(1, 0)
        val ownMap = mapOf(ownAddr0.lowercase() to "0/0", ownChange0.lowercase() to "1/0")
        val txId = "cc".repeat(32)

        val rawStakeTx = JSONObject()
            .put("id", txId)
            .put("block_height", 740_120L)
            .put("block_id", "00".repeat(32))
            .put("timestamp", 1796200000L)
            .put(
                "inputs",
                JSONArray().put(
                    JSONObject()
                        .put("input", JSONObject().put("input_type", "UTXO").put("source_id", "11".repeat(32)).put("index", 0))
                        .put(
                            "utxo",
                            JSONObject()
                                .put("type", "Transfer")
                                .put("destination", ownAddr0)
                                .put("value", JSONObject().put("type", "Coin").put("amount", JSONObject().put("atoms", "10000000000000")))
                        )
                )
            )
            .put(
                "outputs",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "DelegateStaking")
                            .put("delegation_id", "mdelg1qstaked0000000000000000000000000001")
                            .put("amount", JSONObject().put("atoms", "8000000000000"))
                    )
                    .put(
                        JSONObject()
                            .put("type", "Transfer")
                            .put("destination", ownChange0)
                            .put("value", JSONObject().put("type", "Coin").put("amount", JSONObject().put("atoms", "1900000000000")))
                    )
            )

        val decoded = WalletTransactionHistoryEngine.decodeTransactionJson(
            txId = txId,
            json = rawStakeTx,
            ownAddressToPathMap = ownMap,
            chainTipHeight = 740_125L
        )
        assertEquals(WalletTxConfirmationStatus.CONFIRMED, decoded.status)
        assertEquals(6L, decoded.confirmations)
        assertEquals(WalletTxActionType.STAKED_DELEGATION, decoded.actionType)
        assertEquals(BigInteger("100000000000"), decoded.feeAtoms) // 100 - (80 + 19) = 1.0 ML exact fee
        assertTrue(decoded.inputs.first().isOwnDerivedAddress)
        assertEquals("0/0", decoded.inputs.first().derivedPathLabel)
        assertTrue(decoded.outputs[1].isOwnDerivedAddress)
        assertEquals("1/0", decoded.outputs[1].derivedPathLabel)
        assertNotNull(decoded.stakingMeta)
        assertEquals("mdelg1qstaked0000000000000000000000000001", decoded.stakingMeta?.delegationId)

        // Verify MEMPOOL -> CONFIRMED promotion deduplicates cleanly
        val pendingVersion = decoded.copy(
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            blockHeight = null,
            blockId = null
        )
        val merged = WalletTransactionHistoryEngine.mergeAndSortRecords(
            primary = listOf(decoded),
            secondary = listOf(pendingVersion)
        )
        assertEquals(1, merged.size)
        assertEquals(WalletTxConfirmationStatus.CONFIRMED, merged.first().status)
    }

    @Test
    fun `NonCustodialWalletCard and TransactionDetailBottomSheet display merged HD activity and copy full txId`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val ownAddr = deterministicMtcAddress(0, 0)
        val txId = "dd".repeat(32)

        val sampleRecord = TransactionDetailRecord(
            txId = txId,
            status = WalletTxConfirmationStatus.MEMPOOL,
            confirmations = 0L,
            timestampMs = System.currentTimeMillis(),
            actionType = WalletTxActionType.STAKED_DELEGATION,
            netMlDeltaAtoms = BigInteger("-5000000000000"),
            feeAtoms = BigInteger("100000000000"),
            counterpartyPrimary = "mdelg1qstaked0000000000000000000000000001",
            stakingMeta = com.example.wallet.DecodedStakingTxMeta(
                poolId = "mpool1qpool0000000000000000000000000000001",
                delegationId = "mdelg1qstaked0000000000000000000000000001",
                actionSummary = "Delegate ML Stake to Pool"
            )
        )

        val profile = NonCustodialVaultProfile(
            walletName = "Mojito Parity Wallet",
            primaryReceiveAddress = ownAddr,
            accountPubKeyHex = "22".repeat(33),
            wordCount = 24,
            hasPassphrase = false,
            createdAtMs = System.currentTimeMillis()
        )
        val snapshot = NonCustodialWalletSnapshot(
            primaryReceiveAddress = ownAddr,
            nextUnusedReceiveAddress = deterministicMtcAddress(0, 1),
            nextUnusedReceiveIndex = 1,
            nextUnusedChangeAddress = deterministicMtcAddress(1, 0),
            nextUnusedChangeIndex = 0,
            chainTipHeight = 740_125L,
            spendableMlAtoms = BigInteger("15000000000000"),
            stakedMlAtoms = BigInteger("40000000000000"),
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = emptyList(),
            spendableUtxos = emptyList(),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = listOf(txId)
        )

        var selectedTx by mutableStateOf<TransactionDetailRecord?>(null)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    NonCustodialWalletCard(
                        profile = profile,
                        snapshot = snapshot,
                        txHistory = listOf(sampleRecord),
                        spotPriceUsd = 0.01,
                        isSyncing = false,
                        statusMessage = "Synced",
                        onOpenCreateWallet = {},
                        onOpenImportWallet = {},
                        onSyncNow = {},
                        onOpenSend = {},
                        onOpenReceive = {},
                        onOpenSecurity = {},
                        onSelectTransaction = { selectedTx = it }
                    )
                }
                selectedTx?.let { tx ->
                    TransactionDetailBottomSheet(
                        tx = tx,
                        spotPriceUsd = 0.01,
                        onDismiss = { selectedTx = null }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("non_custodial_wallet_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wallet_tx_row_$txId").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tx_detail_bottom_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tx_detail_staking_card").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("MEMPOOL", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        composeTestRule.onNodeWithTag("tx_detail_copy_txid_btn").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(txId, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun `WalletHdSyncEngine reuses embedded spendable UTXOs skips unused order scans and rejects silent zero snapshot on transient errors`() = runTest {
        val recv0 = deterministicMtcAddress(0, 0)
        val atoms75Ml = BigInteger("7500000000000")
        var duplicateSpendableCalls = 0
        var openOrdersCalls = 0

        // 1. Embedded spendable UTXOs avoid duplicate /spendable-utxos calls
        val embeddedIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 750_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address == recv0) {
                    val coinUtxo = MintlayerParsedUtxo(
                        outpoint = MintlayerOutpoint("Transaction", "aa".repeat(32), 0, true),
                        utxoType = "Transfer",
                        destination = address,
                        isTokenV1 = false,
                        coinAtoms = atoms75Ml
                    )
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = atoms75Ml,
                        spendableOutpoints = listOf(coinUtxo),
                        spendableAllOutpoints = listOf(coinUtxo),
                        hasEmbeddedSpendableUtxos = true,
                        transactionHistoryIds = listOf("aa".repeat(32))
                    )
                } else {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                        httpStatus = 404
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> {
                duplicateSpendableCalls++
                return emptyList()
            }

            override suspend fun fetchDelegations(address: String): JSONArray? = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? {
                openOrdersCalls++
                return JSONArray()
            }
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> = Triple("ML", 11, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engineEmbedded = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = embeddedIndexer)
        val snapEmbedded = engineEmbedded.syncAccount(ByteArray(33) { 0x22 })
        assertEquals("Duplicate fetchSpendableUtxos must not be called when embedded", 0, duplicateSpendableCalls)
        assertEquals(atoms75Ml, snapEmbedded.spendableMlAtoms)
        assertEquals(1, snapEmbedded.spendableUtxos.size)
        assertTrue(snapEmbedded.isCompleteGapVerified)

        // 2. Completely empty wallet (all 404) must skip /order pagination
        openOrdersCalls = 0
        val emptyIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 750_000L
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
                AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                    httpStatus = 404
                )
            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray? = JSONArray()
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? {
                openOrdersCalls++
                return JSONArray()
            }
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> = Triple("ML", 11, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }
        val emptySnap = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = emptyIndexer)
            .syncAccount(ByteArray(33) { 0x22 })
        assertEquals("Empty wallet must skip open order pagination", 0, openOrdersCalls)
        assertEquals(BigInteger.ZERO, emptySnap.totalControlledMlAtoms)
        assertTrue(emptySnap.isCompleteGapVerified)

        // 3. Persistent HTTP 429 transient errors must throw WalletIndexerTransientException instead of returning fake 0 ML
        var transientCalls = 0
        val failingIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long? = null
            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                transientCalls++
                return AddressUtxoReconciliationReport(
                    address = address,
                    status = UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR,
                    httpStatus = 429
                )
            }
            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()
            override suspend fun fetchDelegations(address: String): JSONArray? = null
            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? = null
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> = Triple("ML", 11, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }
        var caughtTransient: WalletIndexerTransientException? = null
        try {
            WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = failingIndexer)
                .syncAccount(ByteArray(33) { 0x22 })
        } catch (e: WalletIndexerTransientException) {
            caughtTransient = e
        }
        assertNotNull("Transient API errors must throw WalletIndexerTransientException", caughtTransient)
        assertEquals(429, caughtTransient!!.httpStatus)
        assertTrue("Early abort on consecutive transient errors must avoid firing 40+ calls (got $transientCalls)", transientCalls <= 16)
    }

    @Test
    fun `NonCustodialSnapshotCacheStore persists snapshots, filter prefs, and WalletHdSyncEngine performs delta sync`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NonCustodialSnapshotCacheStore.clearAllWalletCaches(context)

        val recv0 = deterministicMtcAddress(0, 0)
        val recv1 = deterministicMtcAddress(0, 1)
        val recv2 = deterministicMtcAddress(0, 2)
        val atoms50Ml = BigInteger("5000000000000")
        val atoms200Ml = BigInteger("20000000000000")

        val delegationCalls = java.util.Collections.synchronizedList(mutableListOf<String>())
        val receivedHints = java.util.concurrent.ConcurrentHashMap<String, PreviousAddressSyncHint>()

        val deltaIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 760_000L

            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
                reconcileAddressWithHint(address, null)

            override suspend fun reconcileAddressWithHint(
                address: String,
                previousHint: PreviousAddressSyncHint?
            ): AddressUtxoReconciliationReport {
                if (previousHint != null) {
                    receivedHints[address] = previousHint
                }
                return when (address) {
                    recv0 -> {
                        val utxo = MintlayerParsedUtxo(
                            outpoint = MintlayerOutpoint("Transaction", "a1".repeat(32), 0, true),
                            utxoType = "Transfer",
                            destination = address,
                            isTokenV1 = false,
                            coinAtoms = atoms50Ml
                        )
                        AddressUtxoReconciliationReport(
                            address = address,
                            status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                            httpStatus = 200,
                            liquidAtoms = atoms50Ml,
                            spendableOutpoints = listOf(utxo),
                            spendableAllOutpoints = listOf(utxo),
                            hasEmbeddedSpendableUtxos = true,
                            transactionHistoryIds = listOf("a1".repeat(32))
                        )
                    }
                    recv1 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger.ZERO,
                        hasEmbeddedSpendableUtxos = true,
                        transactionHistoryIds = listOf("b2".repeat(32))
                    )
                    recv2 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger.ZERO,
                        hasEmbeddedSpendableUtxos = true,
                        transactionHistoryIds = listOf("c3".repeat(32))
                    )
                    else -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                        httpStatus = 404
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()

            override suspend fun fetchDelegations(address: String): JSONArray? {
                delegationCalls.add(address)
                return if (address == recv2) {
                    JSONArray().put(
                        JSONObject()
                            .put("delegation_id", "mdelg1qdelta000000000000000000000000000001")
                            .put("pool_id", "mpool1qdelta000000000000000000000000000001")
                            .put("spend_destination", recv2)
                            .put("balance", JSONObject().put("atoms", atoms200Ml.toString()))
                            .put("next_nonce", 1L)
                    )
                } else {
                    JSONArray()
                }
            }

            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> = Triple("ML", 11, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = deltaIndexer)
        val firstSnap = engine.syncAccount(ByteArray(33) { 0x33 })
        assertTrue(firstSnap.isCompleteGapVerified)
        assertEquals(atoms50Ml, firstSnap.spendableMlAtoms)
        assertEquals(atoms200Ml, firstSnap.stakedMlAtoms)
        assertEquals(1, firstSnap.delegations.size)
        assertEquals(recv2, firstSnap.delegations.first().discoveredAtAddress)

        // Round-trip persist & reload from NonCustodialSnapshotCacheStore
        NonCustodialSnapshotCacheStore.saveMlSnapshot(context, "acct_delta_test", firstSnap)
        val reloaded = NonCustodialSnapshotCacheStore.loadMlSnapshot(context, "acct_delta_test")
        assertNotNull(reloaded)
        assertEquals(firstSnap.spendableMlAtoms, reloaded!!.spendableMlAtoms)
        assertEquals(firstSnap.stakedMlAtoms, reloaded.stakedMlAtoms)
        assertEquals(firstSnap.delegations.first().discoveredAtAddress, reloaded.delegations.first().discoveredAtAddress)
        assertEquals(firstSnap.derivedAddresses.size, reloaded.derivedAddresses.size)

        // Filter preferences round-trip
        val savedFilter = StakingPositionFilterPrefs(
            hideResidual = false,
            residualThresholdMl = 10.0,
            hiddenDelegationIds = setOf("MDELG1QABC")
        )
        NonCustodialSnapshotCacheStore.saveStakingFilterPrefs(context, savedFilter)
        val loadedFilter = NonCustodialSnapshotCacheStore.loadStakingFilterPrefs(context)
        assertEquals(false, loadedFilter.hideResidual)
        assertEquals(10.0, loadedFilter.residualThresholdMl, 0.001)
        assertTrue("mdelg1qabc" in loadedFilter.hiddenDelegationIds)

        // Second (delta) sync using cached snapshot: passes PreviousAddressSyncHint and skips /delegations on unchanged non-delegated recv1
        delegationCalls.clear()
        receivedHints.clear()
        val deltaSnap = engine.syncAccount(ByteArray(33) { 0x33 }, previousSnapshot = reloaded)
        assertTrue("Delta sync should pass previous hint for recv0", receivedHints.containsKey(recv0))
        assertTrue("Delta sync should re-check known delegation address recv2", recv2 in delegationCalls)
        assertTrue("Delta sync should skip /delegations for unchanged non-delegated recv1", recv1 !in delegationCalls)
        assertEquals(atoms200Ml, deltaSnap.stakedMlAtoms)
        assertEquals(atoms50Ml, deltaSnap.spendableMlAtoms)
    }

    @Test
    fun `WalletHdSyncEngine Stage 1 fast-path updates direct delegations and frontier UTXOs while skipping cold addresses and Stage 2 reuses reports`() = runTest {
        val recv0 = deterministicMtcAddress(0, 0)
        val recv1 = deterministicMtcAddress(0, 1) // cold spent historical address
        val recv2 = deterministicMtcAddress(0, 2)
        val recv3 = deterministicMtcAddress(0, 3) // frontier receiving address (receives new ML!)
        val atoms50Ml = BigInteger("5000000000000")
        val atoms25Ml = BigInteger("2500000000000")
        val atoms200Ml = BigInteger("20000000000000")
        val atoms215Ml = BigInteger("21500000000000") // +15 ML staking rewards accrued!
        val dlgId = "mdelg1qfast0000000000000000000000000000001"
        val poolId = "mpool1qfast0000000000000000000000000000001"

        val reconciledAddresses = java.util.Collections.synchronizedList(mutableListOf<String>())
        val directDelegationDetailCalls = java.util.Collections.synchronizedList(mutableListOf<String>())
        var frontierFunded = false
        var delegationRewardAccrued = false

        val indexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = if (delegationRewardAccrued) 760_050L else 760_000L

            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport =
                reconcileAddressWithHint(address, null)

            override suspend fun reconcileAddressWithHint(
                address: String,
                previousHint: PreviousAddressSyncHint?
            ): AddressUtxoReconciliationReport {
                reconciledAddresses.add(address)
                return when {
                    address == recv0 -> {
                        val utxo = MintlayerParsedUtxo(
                            outpoint = MintlayerOutpoint("Transaction", "a1".repeat(32), 0, true),
                            utxoType = "Transfer",
                            destination = address,
                            isTokenV1 = false,
                            coinAtoms = atoms50Ml
                        )
                        AddressUtxoReconciliationReport(
                            address = address,
                            status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                            httpStatus = 200,
                            liquidAtoms = atoms50Ml,
                            spendableOutpoints = listOf(utxo),
                            spendableAllOutpoints = listOf(utxo),
                            hasEmbeddedSpendableUtxos = true,
                            transactionHistoryIds = listOf("a1".repeat(32))
                        )
                    }
                    address == recv1 || address == recv2 -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        liquidAtoms = BigInteger.ZERO,
                        hasEmbeddedSpendableUtxos = true,
                        transactionHistoryIds = listOf("b2".repeat(32))
                    )
                    address == recv3 && frontierFunded -> {
                        val utxo = MintlayerParsedUtxo(
                            outpoint = MintlayerOutpoint("Transaction", "f3".repeat(32), 0, true),
                            utxoType = "Transfer",
                            destination = address,
                            isTokenV1 = false,
                            coinAtoms = atoms25Ml
                        )
                        AddressUtxoReconciliationReport(
                            address = address,
                            status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                            httpStatus = 200,
                            liquidAtoms = atoms25Ml,
                            spendableOutpoints = listOf(utxo),
                            spendableAllOutpoints = listOf(utxo),
                            hasEmbeddedSpendableUtxos = true,
                            transactionHistoryIds = listOf("f3".repeat(32))
                        )
                    }
                    else -> AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                        httpStatus = 404
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> = emptyList()

            override suspend fun fetchDelegations(address: String): JSONArray? {
                return if (address == recv2) {
                    JSONArray().put(
                        JSONObject()
                            .put("delegation_id", dlgId)
                            .put("pool_id", poolId)
                            .put("spend_destination", recv2)
                            .put("balance", JSONObject().put("atoms", (if (delegationRewardAccrued) atoms215Ml else atoms200Ml).toString()))
                            .put("next_nonce", 1L)
                    )
                } else {
                    JSONArray()
                }
            }

            override suspend fun fetchDelegationDetail(delegationId: String): JSONObject? {
                directDelegationDetailCalls.add(delegationId)
                if (delegationId == dlgId) {
                    return JSONObject()
                        .put("pool_id", poolId)
                        .put("spend_destination", recv2)
                        .put("balance", JSONObject().put("atoms", (if (delegationRewardAccrued) atoms215Ml else atoms200Ml).toString()))
                        .put("next_nonce", 2L)
                }
                return null
            }

            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray? = JSONArray()
            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> = Triple("ML", 11, "")
            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val engine = WalletHdSyncEngine(cryptoEngine = fakeCryptoEngine, indexer = indexer)
        val initialSnap = engine.syncAccount(ByteArray(33) { 0x44 })
        assertEquals(3, initialSnap.nextUnusedReceiveIndex)
        assertEquals(atoms50Ml, initialSnap.spendableMlAtoms)
        assertEquals(atoms200Ml, initialSnap.stakedMlAtoms)

        // Now simulate new staking rewards (+15 ML) + new incoming deposit (+25 ML) on frontier recv3
        frontierFunded = true
        delegationRewardAccrued = true
        reconciledAddresses.clear()
        directDelegationDetailCalls.clear()

        val fastRes = engine.refreshFastPathWithReports(ByteArray(33) { 0x44 }, initialSnap)
        assertNotNull("Stage 1 fast-path should succeed", fastRes)
        val fastSnap = fastRes!!.snapshot

        // Verify Stage 1 hit direct /delegation/{id}, skipped cold recv1, picked up frontier recv3, and advanced nextUnusedReceiveIndex to 4
        assertTrue("Stage 1 must query direct /delegation/{id}", dlgId in directDelegationDetailCalls)
        assertTrue("Stage 1 must skip cold zero-balance historical address recv1", recv1 !in reconciledAddresses)
        assertTrue("Stage 1 must check funded recv0", recv0 in reconciledAddresses)
        assertTrue("Stage 1 must check frontier recv3", recv3 in reconciledAddresses)
        assertEquals(atoms215Ml, fastSnap.stakedMlAtoms)
        assertEquals(2L, fastSnap.delegations.first().nextNonce)
        assertEquals(atoms50Ml + atoms25Ml, fastSnap.spendableMlAtoms) // 75 ML spendable
        assertEquals(4, fastSnap.nextUnusedReceiveIndex)
        assertEquals(760_050L, fastSnap.chainTipHeight)

        // Verify Stage 2 polite deep audit reuses Stage 1's verified report for recv0 without double-querying it
        reconciledAddresses.clear()
        val stage2Snap = engine.syncAccount(
            accountPubKeyBlob = ByteArray(33) { 0x44 },
            previousSnapshot = fastSnap,
            preVerifiedReportsByLower = fastRes.verifiedReportsByLower,
            politeBackgroundMode = true
        )
        assertTrue("Stage 2 must reuse Stage 1 pre-verified report for recv0", recv0 !in reconciledAddresses)
        assertTrue("Stage 2 must reuse Stage 1 pre-verified report for recv3", recv3 !in reconciledAddresses)
        assertEquals(atoms50Ml + atoms25Ml, stage2Snap.spendableMlAtoms)
        assertEquals(atoms215Ml, stage2Snap.stakedMlAtoms)
        assertTrue(stage2Snap.isCompleteGapVerified)
    }
}
