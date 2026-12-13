package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.remote.AddressUtxoReconciliationReport
import com.example.data.remote.MintlayerLockType
import com.example.data.remote.MintlayerOutpoint
import com.example.data.remote.MintlayerParsedUtxo
import com.example.data.remote.UtxoReconciliationStatus
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.HdChainType
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletHdIndexerPort
import com.example.wallet.WalletHdSyncEngine
import com.example.wallet.WalletVaultManager
import java.math.BigInteger
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EndToEndQaVerificationTest {

    // Official BIP-39 / BIP-84 / BIP-86 test vector mnemonic
    private val bip39Mnemonic12 =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 31 + index * 17 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private fun deterministicBech32m(hrp: String, seed: Int): String {
        val payload = ByteArray(32)
        payload[0] = 0x01
        payload[1] = (seed and 0xFF).toByte()
        for (i in 2 until 32) payload[i] = ((seed * 29 + i * 13) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private val deterministicMlCrypto = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val hash = MintlayerHtlcSwapEngine.sha256Hex((mnemonic + (passphrase ?: "")).toByteArray())
            val seedByte = hash.take(2).toInt(16)
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = ByteArray(32) { (seedByte + it).toByte() },
                accountPubKeyBlob = ByteArray(33) { (seedByte + it + 1).toByte() },
                primaryReceiveAddress = deterministicMtc(0, 0)
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 220L + inputs.size * 110L + outputs.size * 52L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult(
            txId = "11".repeat(32),
            signedTxHex = "aa".repeat(64),
            estimatedSizeBytes = 320L
        )
    }

    @Test
    fun `Dual-chain HD derivation parity derives deterministic mtc1, BIP-84 bc1q SegWit, and BIP-49 3-prefix from single BIP-39 seed`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = deterministicMlCrypto,
            keyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        )
        vault.wipeVault()

        val first = vault.createOrImportVault(
            rawMnemonic = bip39Mnemonic12,
            passphrase = null,
            walletName = "QA Dual-Chain Vault",
            backupVerified = true
        ).getOrThrow()

        // Mintlayer Mainnet mtc1...
        assertTrue(first.primaryReceiveAddress.startsWith("mtc1"))
        assertTrue(MintlayerBech32mCodec.validate(first.primaryReceiveAddress).isValidMainnet)

        // Official Mojito-aligned BIP-84 Native SegWit m/84'/0'/0'/0/0 & BIP-49 Nested SegWit m/49'/0'/0'/0/0 vectors
        assertEquals("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu", first.primaryBtcSegwitAddress)
        assertEquals("37VucYSaXLCAsxYyAPfbSi9eh4iEcbShgf", first.primaryBtcNestedSegwitAddress)
        assertTrue(first.btcSegwitZpub.startsWith("zpub"))
        assertTrue(first.btcNestedSegwitYpub.startsWith("ypub"))

        // Re-importing the identical BIP-39 phrase reproduces all three addresses identically
        vault.wipeVault()
        val restored = vault.createOrImportVault(
            rawMnemonic = bip39Mnemonic12,
            passphrase = null,
            walletName = "QA Dual-Chain Restored",
            backupVerified = true
        ).getOrThrow()

        assertEquals(first.primaryReceiveAddress, restored.primaryReceiveAddress)
        assertEquals(first.primaryBtcSegwitAddress, restored.primaryBtcSegwitAddress)
        assertEquals(first.primaryBtcNestedSegwitAddress, restored.primaryBtcNestedSegwitAddress)
        assertEquals(first.btcSegwitZpub, restored.btcSegwitZpub)
        assertEquals(first.btcNestedSegwitYpub, restored.btcNestedSegwitYpub)
    }

    @Test
    fun `HTLC asymmetric timelock guard rejects BTC timelock greater than or equal to ML timelock and ensures unique 32-byte secrets`() = runTest {
        // 1. Unique 32-byte secret generation across swaps
        val seenPreimages = HashSet<String>()
        val seenHashes = HashSet<String>()
        repeat(16) {
            val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
            assertEquals("Preimage must be 32 bytes (64 hex chars)", 64, pair.secretPreimageHex.length)
            assertEquals("HASH160 secret hash must be 20 bytes (40 hex chars)", 40, pair.sha256HashHex.length)
            assertTrue("Preimage must be unique per swap", seenPreimages.add(pair.secretPreimageHex))
            assertTrue("Secret hash must be unique per swap", seenHashes.add(pair.sha256HashHex))
        }

        // 2. Direct asymmetric timelock guard assertions:
        //    BTC block = 600s, ML block = 120s -> 144 BTC blocks = 24h == 720 ML blocks = 24h (UNSAFE: equal!)
        assertTrue(
            "Equal duration (144 BTC == 720 ML == 24h) must be rejected",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelocks(mlRefundBlocks = 720L, btcRefundBlocks = 144).isFailure
        )
        //    200 BTC blocks (~33.3h) > 720 ML blocks (~24h) (UNSAFE: greater!)
        assertTrue(
            "Longer BTC duration (200 BTC > 720 ML) must be rejected",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelocks(mlRefundBlocks = 720L, btcRefundBlocks = 200).isFailure
        )
        //    72 BTC blocks (~12h) < 720 ML blocks (~24h) (SAFE!)
        assertTrue(
            "Strictly shorter BTC duration (72 BTC = 12h < 720 ML = 24h) must succeed",
            MintlayerHtlcSwapEngine.validateAsymmetricTimelocks(mlRefundBlocks = 720L, btcRefundBlocks = 72).isSuccess
        )

        // 3. Verify MintlayerHtlcSwapEngine.prepareInitiateHtlc enforces the guard
        val receive0 = deterministicMtc(0, 0)
        val counterparty = deterministicMtc(0, 50)
        val change0 = deterministicMtc(1, 0)
        val mlSnap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = receive0,
            nextUnusedReceiveAddress = receive0,
            nextUnusedReceiveIndex = 0,
            nextUnusedChangeAddress = change0,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 470_000L,
            spendableMlAtoms = BigInteger("100000000000000"), // 1,000 ML
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(receive0, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("100000000000000"))),
            spendableUtxos = listOf(
                SpendableUtxoInputSpec(
                    sourceIdHex = "aa".repeat(32),
                    outputIndex = 0,
                    ownerAddress = receive0,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    coinAtoms = BigInteger("100000000000000")
                )
            ),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val htlcEngine = MintlayerHtlcSwapEngine(cryptoEngine = deterministicMlCrypto, apiClient = null)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()

        val rejectedMlLeg = htlcEngine.prepareInitiateHtlc(
            snapshot = mlSnap,
            amountAtoms = BigInteger("50000000000000"),
            secretHashHex = pair.sha256HashHex,
            spendAddress = counterparty,
            refundAddress = receive0,
            refundTimelockBlocks = 720L,
            btcCounterpartyTimelockBlocks = 144, // 24h == 24h -> must reject
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("prepareInitiateHtlc must reject equal BTC/ML timelock", rejectedMlLeg.isFailure)

        // 4. Verify BitcoinWalletSyncAndTxEngine.prepareBtcHtlcFunding also enforces the guard
        val btcDerived = BitcoinCryptoEngine.deriveMainnetAccounts(bip39Mnemonic12, null)
        val btcSnap = BitcoinWalletSnapshot(
            primarySegwitAddress = btcDerived.primarySegwitAddress,
            primaryNestedSegwitAddress = btcDerived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = btcDerived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = btcDerived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 0,
            nextUnusedNestedSegwitReceiveAddress = btcDerived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 0,
            nextUnusedSegwitChangeAddress = btcDerived.primarySegwitAddress,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = 500_000L,
            unconfirmedDeltaSats = 0L,
            chainTipHeight = 880_000L,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = BitcoinFeeRecommendations(),
            derivedAddresses = emptyList(),
            spendableUtxos = listOf(
                BitcoinUtxoInputSpec(
                    txid = "cc".repeat(32),
                    vout = 0,
                    valueSats = 500_000L,
                    address = btcDerived.primarySegwitAddress,
                    addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                    chainType = HdChainType.EXTERNAL,
                    keyIndex = 0,
                    confirmed = true
                )
            ),
            transactions = emptyList()
        )
        val btcEngine = BitcoinWalletSyncAndTxEngine()
        val rejectedBtcLeg = btcEngine.prepareBtcHtlcFunding(
            snapshot = btcSnap,
            secretHashHex = pair.sha256HashHex,
            counterpartySpendPubKeyHex = btcDerived.primarySegwitPubKeyHex,
            amountSats = 100_000L,
            refundCsvBlocks = 144, // 24h >= 24h
            mlCounterpartyTimelockBlocks = 720L
        )
        assertTrue("prepareBtcHtlcFunding must reject equal/greater BTC timelock", rejectedBtcLeg.isFailure)

        val acceptedBtcLeg = btcEngine.prepareBtcHtlcFunding(
            snapshot = btcSnap,
            secretHashHex = pair.sha256HashHex,
            counterpartySpendPubKeyHex = btcDerived.primarySegwitPubKeyHex,
            amountSats = 100_000L,
            refundCsvBlocks = 72, // 12h < 24h
            mlCounterpartyTimelockBlocks = 720L
        )
        assertTrue("prepareBtcHtlcFunding must accept 72 BTC < 720 ML: ${acceptedBtcLeg.exceptionOrNull()}", acceptedBtcLeg.isSuccess)
    }

    @Test
    fun `Native mordr1 DEX and 4-bucket balance partitioning sums cleanly in exact atoms without double-counting`() = runTest {
        val atomsPerMl = BigInteger("100000000000") // 1 ML = 10^11 atoms
        val spendableAtoms = BigInteger("12345").multiply(atomsPerMl).add(BigInteger("67890000000"))   // 12,345.6789 ML
        val unbondingAtoms = BigInteger("2500").multiply(atomsPerMl).add(BigInteger("12340000000"))    //  2,500.1234 ML
        val stakedAtoms = BigInteger("40000").multiply(atomsPerMl).add(BigInteger("50000000000"))      // 40,000.5000 ML
        val dexLockedAtoms = BigInteger("7777").multiply(atomsPerMl).add(BigInteger("25000000000"))    //  7,777.2500 ML
        val expectedTotalAtoms = spendableAtoms + unbondingAtoms + stakedAtoms + dexLockedAtoms

        val addr0 = deterministicMtc(0, 0)
        val dlgId = deterministicBech32m("mdelg", 11)
        val poolId = deterministicBech32m("mpool", 22)
        val orderId = deterministicBech32m("mordr", 33)
        val goldTokenId = deterministicBech32m("mmltk", 44)

        val fakeIndexer = object : WalletHdIndexerPort {
            override suspend fun fetchChainTipHeight(): Long = 480_000L

            override suspend fun reconcileAddress(address: String): AddressUtxoReconciliationReport {
                return if (address.equals(addr0, ignoreCase = true)) {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 200,
                        chainTipHeight = 480_000L,
                        liquidAtoms = spendableAtoms,
                        lockedAtoms = unbondingAtoms,
                        transactionHistoryIds = listOf("11".repeat(32)),
                        lockedOutpoints = listOf(
                            MintlayerParsedUtxo(
                                outpoint = MintlayerOutpoint("Transaction", "22".repeat(32), 0, true),
                                utxoType = "LockThenTransfer",
                                destination = addr0,
                                isTokenV1 = false,
                                coinAtoms = unbondingAtoms,
                                lockType = MintlayerLockType.FOR_BLOCK_COUNT,
                                lockValue = 7_200L
                            )
                        )
                    )
                } else {
                    AddressUtxoReconciliationReport(
                        address = address,
                        status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                        httpStatus = 404
                    )
                }
            }

            override suspend fun fetchSpendableUtxos(address: String): List<MintlayerParsedUtxo> {
                return if (address.equals(addr0, ignoreCase = true)) {
                    listOf(
                        MintlayerParsedUtxo(
                            outpoint = MintlayerOutpoint("Transaction", "11".repeat(32), 0, true),
                            utxoType = "Transfer",
                            destination = addr0,
                            isTokenV1 = false,
                            coinAtoms = spendableAtoms,
                            lockType = MintlayerLockType.NONE
                        )
                    )
                } else emptyList()
            }

            override suspend fun fetchDelegations(address: String): JSONArray? {
                return if (address.equals(addr0, ignoreCase = true)) {
                    JSONArray().put(
                        JSONObject()
                            .put("delegation_id", dlgId)
                            .put("pool_id", poolId)
                            .put("spend_destination", addr0)
                            .put("balance", JSONObject().put("atoms", stakedAtoms.toString()))
                            .put("next_nonce", 3)
                    )
                } else JSONArray()
            }

            override suspend fun fetchOpenOrders(offset: Int, items: Int): JSONArray {
                return JSONArray().put(
                    JSONObject()
                        .put("order_id", orderId)
                        .put("conclude_destination", addr0)
                        .put("give_currency", JSONObject().put("type", "Coin"))
                        .put("ask_currency", JSONObject().put("type", "Token").put("token_id", goldTokenId).put("symbol", "GOLD"))
                        .put("give_balance", JSONObject().put("atoms", dexLockedAtoms.toString()))
                        .put("initially_given", JSONObject().put("atoms", dexLockedAtoms.toString()))
                        .put("ask_balance", JSONObject().put("atoms", "500000000"))
                        .put("initially_asked", JSONObject().put("atoms", "500000000"))
                        .put("next_nonce", 0)
                )
            }

            override suspend fun resolveTokenDecimalsAndSymbol(tokenId: String): Triple<String, Int, String> =
                Triple("GOLD", 8, "")

            override suspend fun fetchNftMetadata(nftId: String): JSONObject? = null
        }

        val syncEngine = WalletHdSyncEngine(
            indexer = fakeIndexer,
            cryptoEngine = deterministicMlCrypto,
            gapLimit = 3
        )
        val snap = syncEngine.syncAccount(ByteArray(33) { 0x02 })

        // Verify exact atom-level partitioning with ZERO double counting
        assertEquals(spendableAtoms, snap.spendableMlAtoms)
        assertEquals(unbondingAtoms, snap.unbondingLockedMlAtoms)
        assertEquals(stakedAtoms, snap.stakedMlAtoms)
        assertEquals(dexLockedAtoms, snap.dexLockedMlAtoms)
        assertEquals(expectedTotalAtoms, snap.totalControlledMlAtoms)
        assertEquals(
            snap.spendableMlAtoms + snap.unbondingLockedMlAtoms + snap.stakedMlAtoms + snap.dexLockedMlAtoms,
            snap.totalControlledMlAtoms
        )
        assertEquals(
            MintlayerNetwork.atomsBigIntegerToDecimalMl(expectedTotalAtoms),
            snap.totalControlledMl,
            1e-9
        )
        assertNotEquals(BigInteger.ZERO, snap.dexLockedMlAtoms)
        assertEquals(1, snap.dexLockedOrders.size)
        assertEquals(orderId, snap.dexLockedOrders.first().orderId)
        assertEquals(1, snap.delegations.size)
        assertEquals(1, snap.unbondingLocks.size)
    }
}
