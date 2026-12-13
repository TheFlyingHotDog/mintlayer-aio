package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.MintlayerBech32mCodec
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinEsploraClient
import com.example.wallet.BitcoinEsploraPort
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinTxOutputSpec
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.BtcRbfMetadata
import com.example.wallet.DecodedTxInputItem
import com.example.wallet.DecodedTxOutputItem
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedBtcAddressState
import com.example.wallet.EsploraAddressStats
import com.example.wallet.EsploraUtxoItem
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSwapChainLeg
import com.example.wallet.HtlcSwapLifecycleStatus
import com.example.wallet.HtlcSwapPersistenceStore
import com.example.wallet.HtlcSwapRole
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.PendingOutpoint
import com.example.wallet.PendingSpentChain
import com.example.wallet.PersistedHtlcSwapRecord
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransactionDetailRecord
import com.example.wallet.TransferOutputSpec
import com.example.wallet.VaultKeyProvider
import com.example.wallet.WalletTxActionType
import com.example.wallet.WalletTxConfirmationStatus
import com.example.wallet.WalletVaultManager
import fr.acinq.bitcoin.DeterministicWallet
import fr.acinq.bitcoin.MnemonicCode
import fr.acinq.bitcoin.Transaction
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BitcoinWalletAuditFixTest {

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"
    private val mnemonicB =
        "legal winner thank year wave sausage worth useful legal winner thank yellow"

    private val externalRecipient = "bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"
    private val externalRecipient2 = "bc1q7cyrfmck2ffu2ud3rn5l5a8yv6f0chkp0zpemf"

    private fun deterministicMtc(branch: Int, index: Int): String {
        val payload = ByteArray(21)
        payload[0] = 0x01
        payload[1] = branch.toByte()
        payload[2] = index.toByte()
        for (i in 3 until 21) payload[i] = ((branch * 29 + index * 19 + i) and 0xFF).toByte()
        return MintlayerBech32mCodec.encode("mtc", payload)
    }

    private val fakeMlCrypto = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val priv = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            val pub = MessageDigest.getInstance("SHA-256").digest(priv)
            return DerivedAccountKeyMaterial(priv, pub, deterministicMtc(0, 0))
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(0, index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            deterministicMtc(1, index)

        override fun estimateTransferSizeBytes(
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>
        ): Long = 220L

        override fun buildAndSignTransfer(
            mnemonic: String,
            passphrase: String?,
            inputs: List<SpendableUtxoInputSpec>,
            outputs: List<TransferOutputSpec>,
            inclusionBlockHeight: Long
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("00".repeat(32), "aa".repeat(32), 220L)
    }

    private fun buildTestVault(
        prefsName: String,
        keyProvider: VaultKeyProvider = TestVaultKeyProviders.inMemoryWalletKeyProvider()
    ): Pair<WalletVaultManager, NonCustodialVaultProfile> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeMlCrypto,
            keyStoreAlias = "${prefsName}_alias",
            prefsName = prefsName,
            keyProvider = keyProvider
        )
        vault.wipeVault()
        val profile = vault.createOrImportVault(mnemonicA, null, "BTC Audit Vault", backupVerified = true).getOrThrow()
        return vault to profile
    }

    private fun buildProfileFromDerived(
        derived: com.example.wallet.DerivedBitcoinAccountMaterial,
        accountId: String = "acct_btc_audit"
    ) = NonCustodialVaultProfile(
        walletName = "BTC Audit Vault",
        primaryReceiveAddress = deterministicMtc(0, 0),
        accountPubKeyHex = "02".repeat(33),
        wordCount = 12,
        hasPassphrase = false,
        createdAtMs = 1_700_000_000_000L,
        btcSegwitZpub = derived.segwitZpub,
        btcNestedSegwitYpub = derived.nestedSegwitYpub,
        primaryBtcSegwitAddress = derived.primarySegwitAddress,
        primaryBtcNestedSegwitAddress = derived.primaryNestedSegwitAddress,
        primaryBtcSegwitPubKeyHex = derived.primarySegwitPubKeyHex,
        accountId = accountId
    )

    private fun buildSnapshot(
        derived: com.example.wallet.DerivedBitcoinAccountMaterial,
        utxos: List<BitcoinUtxoInputSpec>,
        derivedAddresses: List<DerivedBtcAddressState> = emptyList(),
        chainTipHeight: Long = 890_000L,
        confirmedSats: Long = utxos.filter { it.confirmed }.sumOf { it.valueSats },
        unconfirmedDeltaSats: Long = utxos.filterNot { it.confirmed }.sumOf { it.valueSats }
    ): BitcoinWalletSnapshot {
        val changeAddr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.segwitZpub,
            BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            HdChainType.CHANGE,
            0
        )
        return BitcoinWalletSnapshot(
            primarySegwitAddress = derived.primarySegwitAddress,
            primaryNestedSegwitAddress = derived.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = derived.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = derived.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 1,
            nextUnusedNestedSegwitReceiveAddress = derived.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 1,
            nextUnusedSegwitChangeAddress = changeAddr,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = confirmedSats,
            unconfirmedDeltaSats = unconfirmedDeltaSats,
            chainTipHeight = chainTipHeight,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = BitcoinFeeRecommendations(20, 12, 8, 4, 1, isLiveEstimate = true),
            derivedAddresses = derivedAddresses,
            spendableUtxos = utxos,
            transactions = emptyList()
        )
    }

    private fun esploraTxJson(
        txid: String,
        confirmed: Boolean,
        blockHeight: Long? = null,
        blockTimeSec: Long = 1_735_000_000L,
        feeSats: Long = 500L,
        weight: Long = 564L,
        vins: List<Triple<String, Int, Long>> = emptyList(),
        vinAddresses: List<String> = emptyList(),
        vinSequences: List<Long> = emptyList(),
        vouts: List<Pair<String, Long>> = emptyList(),
        voutSpkTypes: List<String> = emptyList()
    ): JSONObject {
        val status = JSONObject().put("confirmed", confirmed)
        if (blockHeight != null) status.put("block_height", blockHeight)
        if (confirmed) status.put("block_time", blockTimeSec)
        val vinArr = JSONArray()
        vins.forEachIndexed { idx, (inTxid, voutIdx, valSats) ->
            val addr = vinAddresses.getOrNull(idx).orEmpty()
            val seq = vinSequences.getOrNull(idx) ?: BitcoinCryptoEngine.RBF_SEQUENCE
            vinArr.put(
                JSONObject()
                    .put("txid", inTxid)
                    .put("vout", voutIdx)
                    .put("sequence", seq)
                    .put(
                        "prevout",
                        JSONObject()
                            .put("scriptpubkey_address", addr)
                            .put("value", valSats)
                    )
            )
        }
        val voutArr = JSONArray()
        vouts.forEachIndexed { idx, (addr, valSats) ->
            val spkType = voutSpkTypes.getOrNull(idx) ?: if (addr.isBlank()) "op_return" else "v0_p2wpkh"
            voutArr.put(
                JSONObject().apply {
                    if (addr.isNotBlank()) put("scriptpubkey_address", addr)
                    put("scriptpubkey_type", spkType)
                    put("value", valSats)
                }
            )
        }
        return JSONObject()
            .put("txid", txid)
            .put("status", status)
            .put("fee", feeSats)
            .put("weight", weight)
            .put("vin", vinArr)
            .put("vout", voutArr)
    }

    private fun mockHttpClient(handler: (okhttp3.Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "HTTP $code")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    // =========================================================================
    // 1. DERIVATION, XPUB VALIDATION, SCAN LIMIT = 1,000 & HTLC WITNESS PARSER
    // =========================================================================

    @Test
    fun derivation_rejectsTestnetXpubs_verifiesMainnetXpubParity_andResolvesPastIndex100() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val seed = MnemonicCode.toSeed(mnemonicA, "")
        val master = DeterministicWallet.generate(seed)
        val bip84Acct = master.derivePrivateKey(BitcoinAddressType.NATIVE_SEGWIT_BIP84.accountPath)
        val bip49Acct = master.derivePrivateKey(BitcoinAddressType.NESTED_SEGWIT_BIP49.accountPath)
        seed.fill(0)

        val bip84Xpub = bip84Acct.extendedPublicKey.encode(DeterministicWallet.xpub)
        val bip49Xpub = bip49Acct.extendedPublicKey.encode(DeterministicWallet.xpub)
        val tpub = bip84Acct.extendedPublicKey.encode(DeterministicWallet.tpub)
        val upub = bip49Acct.extendedPublicKey.encode(DeterministicWallet.upub)
        val vpub = bip84Acct.extendedPublicKey.encode(DeterministicWallet.vpub)

        // Mainnet xpub matches zpub/ypub identically
        assertEquals(
            derived.primarySegwitAddress,
            BitcoinCryptoEngine.deriveAddressFromAccountXpub(bip84Xpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
        )
        assertEquals(
            derived.primaryNestedSegwitAddress,
            BitcoinCryptoEngine.deriveAddressFromAccountXpub(bip49Xpub, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.EXTERNAL, 0)
        )
        assertEquals(
            derived.primarySegwitPubKeyHex,
            BitcoinCryptoEngine.derivePublicKeyHexFromAccountXpub(bip84Xpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
        )

        // Reject testnet prefixes (tpub, upub, vpub) and wrong-purpose prefixes (ypub on BIP84, zpub on BIP49)
        for (bad84 in listOf(tpub, upub, vpub, derived.nestedSegwitYpub)) {
            assertThrowsIllegalArg("BIP-84 deriveAddress must reject $bad84") {
                BitcoinCryptoEngine.deriveAddressFromAccountXpub(bad84, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
            }
            assertThrowsIllegalArg("BIP-84 derivePubKey must reject $bad84") {
                BitcoinCryptoEngine.derivePublicKeyHexFromAccountXpub(bad84, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0)
            }
        }
        for (bad49 in listOf(tpub, upub, vpub, derived.segwitZpub)) {
            assertThrowsIllegalArg("BIP-49 deriveAddress must reject $bad49") {
                BitcoinCryptoEngine.deriveAddressFromAccountXpub(bad49, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.EXTERNAL, 0)
            }
            assertThrowsIllegalArg("BIP-49 derivePubKey must reject $bad49") {
                BitcoinCryptoEngine.derivePublicKeyHexFromAccountXpub(bad49, BitcoinAddressType.NESTED_SEGWIT_BIP49, HdChainType.EXTERNAL, 0)
            }
        }
        val dummyPub = derived.primarySegwitPubKeyHex
        for (testnetPub in listOf(tpub, upub, vpub)) {
            assertThrowsIllegalArg("findMatchingBip84PublicKeyPath must reject testnet xpub") {
                BitcoinCryptoEngine.findMatchingBip84PublicKeyPath(testnetPub, HdChainType.EXTERNAL, 0, dummyPub)
            }
        }

        // scanLimit = 1_000 resolves key at index 150 (> old 100 limit) in both watch-only & HTLC signing
        val pubChange150 = BitcoinCryptoEngine.derivePublicKeyHexFromAccountXpub(
            derived.segwitZpub,
            BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            HdChainType.CHANGE,
            150
        )
        assertEquals(
            HdChainType.CHANGE to 150,
            BitcoinCryptoEngine.findMatchingBip84PublicKeyPath(derived.segwitZpub, HdChainType.EXTERNAL, 0, pubChange150)
        )

        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val contract150 = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = pubChange150,
            refundPubKeyHex = pubChange150,
            refundCsvBlocks = 72
        )
        val claimed150 = BitcoinCryptoEngine.buildAndSignBtcHtlcClaim(
            mnemonic = mnemonicA,
            passphrase = null,
            htlcTxid = "11".repeat(32),
            htlcVout = 0,
            htlcAmountSats = 100_000L,
            witnessScriptHex = contract150.witnessScriptHex,
            secretPreimageHex = pair.secretPreimageHex,
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0,
            destinationAddress = derived.primarySegwitAddress,
            feeSats = 1_500L
        )
        assertEquals(64, claimed150.txid.length)
        val parsedClaimTx = Transaction.read(claimed150.rawTxHex)
        assertEquals(1, parsedClaimTx.txIn.size)

        val refunded150 = BitcoinCryptoEngine.buildAndSignBtcHtlcRefund(
            mnemonic = mnemonicA,
            passphrase = null,
            htlcTxid = "11".repeat(32),
            htlcVout = 0,
            htlcAmountSats = 100_000L,
            witnessScriptHex = contract150.witnessScriptHex,
            refundCsvBlocks = 72,
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0,
            destinationAddress = derived.primarySegwitAddress,
            feeSats = 1_500L
        )
        assertEquals(64, refunded150.txid.length)
        assertEquals(72L, Transaction.read(refunded150.rawTxHex).txIn.single().sequence)
    }

    @Test
    fun parseHtlcWitnessScript_rejectsNonMinimalBip62AndOffCurvePubkeys_acceptsValidMinimalScripts() {
        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val acctB = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicB, null)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()

        // Valid OP_6..OP_16 and multi-byte minimal CSVs (72 = 01 48, 144 = 02 90 00, 65535 = 03 ff ff 00)
        for (csv in listOf(6, 16, 72, 144, 65_535)) {
            val spec = BitcoinCryptoEngine.buildBtcHtlcContract(
                secretHashHex = pair.sha256HashHex,
                spendPubKeyHex = acctA.primarySegwitPubKeyHex,
                refundPubKeyHex = acctB.primarySegwitPubKeyHex,
                refundCsvBlocks = csv
            )
            val parsed = BitcoinCryptoEngine.parseHtlcWitnessScript(spec.witnessScriptHex)
            assertNotNull("Valid CSV=$csv must parse cleanly", parsed)
            assertEquals(csv, parsed!!.refundCsvBlocks)
            assertEquals(acctA.primarySegwitPubKeyHex.lowercase(), parsed.spendPubKeyHex.lowercase())
            assertEquals(acctB.primarySegwitPubKeyHex.lowercase(), parsed.refundPubKeyHex.lowercase())
        }

        // Template parts around CSV push: [0..59] prefix (60 bytes for 20-byte OP_HASH160), <csv>, [tail] (38 bytes starting with b2 75 21 ...)
        val base144Hex = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundPubKeyHex = acctB.primarySegwitPubKeyHex,
            refundCsvBlocks = 144
        ).witnessScriptHex
        // For csv=144 with 20-byte HASH160, bytes[60..62] = "029000" (3 bytes = 6 hex chars)
        val prefixHex = base144Hex.substring(0, 60 * 2)
        val suffixHex = base144Hex.substring(60 * 2 + 6)
        assertEquals("029000", base144Hex.substring(60 * 2, 60 * 2 + 6))

        // Valid OP_1 (0x51)
        assertEquals(1, BitcoinCryptoEngine.parseHtlcWitnessScript(prefixHex + "51" + suffixHex)?.refundCsvBlocks)

        // Non-minimal BIP-62 encodings MUST be rejected
        val invalidCsvEncodings = listOf(
            "0105",   // 5 must be OP_5 (0x55)
            "0101",   // 1 must be OP_1 (0x51)
            "0110",   // 16 must be OP_16 (0x60)
            "0100",   // 0 must be OP_0 and CSV > 0
            "020100", // redundant trailing 0x00 when 0x01 has no sign bit
            "024800", // redundant trailing 0x00 when 0x48 has no sign bit
            "0180",   // negative zero sign bit
            "0181",   // negative -1
            "020180"  // negative multi-byte
        )
        for (badCsvHex in invalidCsvEncodings) {
            assertNull(
                "Non-minimal/negative CSV encoding $badCsvHex MUST be rejected",
                BitcoinCryptoEngine.parseHtlcWitnessScript(prefixHex + badCsvHex + suffixHex)
            )
        }

        // Off-curve 33-byte pubkeys (0x02 + all 0xff >= field prime p) MUST be rejected
        val offCurvePubHex = "02" + "ff".repeat(32)
        val validSpendHex = acctA.primarySegwitPubKeyHex.lowercase()
        val validRefundHex = acctB.primarySegwitPubKeyHex.lowercase()
        val badSpendScript = base144Hex.replace(validSpendHex, offCurvePubHex)
        assertNotEquals(base144Hex, badSpendScript)
        assertNull(
            "Off-curve spendPubKey MUST be rejected by parseHtlcWitnessScript",
            BitcoinCryptoEngine.parseHtlcWitnessScript(badSpendScript)
        )
        val badRefundScript = base144Hex.replace(validRefundHex, offCurvePubHex)
        assertNotEquals(base144Hex, badRefundScript)
        assertNull(
            "Off-curve refundPubKey MUST be rejected by parseHtlcWitnessScript",
            BitcoinCryptoEngine.parseHtlcWitnessScript(badRefundScript)
        )
    }

    // =========================================================================
    // 2. ESPLORA CLIENT: PAGINATION, STATS, BLOCKSTREAM FALLBACKS & TX/OUTSPEND
    // =========================================================================

    @Test
    fun esploraClient_paginatesAddressTxsAcrossPages_deduplicates_andFailsClosedOnPage2Error() = runTest {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val addr = derived.primarySegwitAddress
        val pageRequests = mutableListOf<String>()

        // Page 1: 2 unconfirmed + 25 confirmed (txid c00..c24), placing an unconfirmed tx at the very end too
        val page1 = JSONArray().apply {
            put(esploraTxJson("aa".repeat(32), confirmed = false))
            for (i in 0 until 25) {
                put(esploraTxJson("%064x".format(0x1000 + i), confirmed = true, blockHeight = 890_000L - i))
            }
            put(esploraTxJson("bb".repeat(32), confirmed = false))
        }
        val page1LastConfirmed = "%064x".format(0x1000 + 24)

        // Page 2: 1 duplicate (0x1000 + 24) + 5 more confirmed (< 25 confirmed -> stops!)
        val page2 = JSONArray().apply {
            put(esploraTxJson(page1LastConfirmed, confirmed = true, blockHeight = 890_000L - 24))
            for (i in 25 until 30) {
                put(esploraTxJson("%064x".format(0x1000 + i), confirmed = true, blockHeight = 890_000L - i))
            }
        }

        var page2Status = 200
        val http = mockHttpClient { req ->
            val path = req.url.encodedPath
            pageRequests.add(path)
            when {
                path == "/api/address/$addr/txs" -> 200 to page1.toString()
                path == "/api/address/$addr/txs/chain/$page1LastConfirmed" ->
                    if (page2Status == 200) 200 to page2.toString() else page2Status to "rate limited"
                else -> 404 to "not found"
            }
        }

        val client = BitcoinEsploraClient(
            baseUrl = "https://mempool.space/api",
            fallbackBaseUrl = "",
            httpClient = http
        )
        val mergedRes = client.fetchAddressTxsResult(addr)
        assertTrue("Paginated txs should succeed: ${mergedRes.exceptionOrNull()}", mergedRes.isSuccess)
        val merged = mergedRes.getOrThrow()
        assertEquals("2 unconfirmed + 25 page1 + 5 new page2 = 32 deduplicated txs", 32, merged.length())
        assertEquals(2, pageRequests.size)
        assertEquals("/api/address/$addr/txs/chain/$page1LastConfirmed", pageRequests[1])

        // Fail closed when page 2 returns HTTP 429 / 500
        page2Status = 429
        val failedPage2 = client.fetchAddressTxsResult(addr)
        assertTrue("Page 2 HTTP 429 MUST fail closed with Result.failure", failedPage2.isFailure)
        page2Status = 500
        assertTrue("Page 2 HTTP 500 MUST fail closed with Result.failure", client.fetchAddressTxsResult(addr).isFailure)

        // Stop cleanly when page 2 returns []
        val emptyPage2Client = BitcoinEsploraClient(
            baseUrl = "https://mempool.space/api",
            fallbackBaseUrl = "",
            httpClient = mockHttpClient { req ->
                when (req.url.encodedPath) {
                    "/api/address/$addr/txs" -> 200 to page1.toString()
                    "/api/address/$addr/txs/chain/$page1LastConfirmed" -> 200 to "[]"
                    else -> 404 to ""
                }
            }
        )
        val stoppedRes = emptyPage2Client.fetchAddressTxsResult(addr).getOrThrow()
        assertEquals(27, stoppedRes.length())
    }

    @Test
    fun esploraClient_statsRequireChainAndMempool_blockstreamFallbacksPreservePin_andTxOutspendWorks() = runTest {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val addr = derived.primarySegwitAddress
        val txid = "aa".repeat(32)
        val mempoolHits = AtomicInteger(0)
        val blockstreamHits = AtomicInteger(0)

        // 1. fetchAddressStats returns null when chain_stats or mempool_stats is missing
        val statsHttp = mockHttpClient { req ->
            when {
                req.url.encodedPath.endsWith("/address/$addr") -> 200 to "{}"
                req.url.encodedPath.endsWith("/address/bc1qonlychain") ->
                    200 to """{"chain_stats":{"funded_txo_sum":100,"spent_txo_sum":0,"tx_count":1}}"""
                req.url.encodedPath.endsWith("/address/bc1qonlymempool") ->
                    200 to """{"mempool_stats":{"funded_txo_sum":100,"spent_txo_sum":0,"tx_count":1}}"""
                else -> 404 to ""
            }
        }
        val statsClient = BitcoinEsploraClient("https://mempool.space/api", "", statsHttp)
        assertNull(statsClient.fetchAddressStats(addr))
        assertNull(statsClient.fetchAddressStats("bc1qonlychain"))
        assertNull(statsClient.fetchAddressStats("bc1qonlymempool"))

        // 2. Blockstream /fee-estimates ("24" -> "20" -> "12") + spot-price fallback without unpinning Esplora session
        var feeBody = """{"1":25.0,"3":15.0,"6":10.0,"20":5.4,"144":1.0}"""
        val failoverHttp = mockHttpClient { req ->
            val host = req.url.host
            val path = req.url.encodedPath
            if (host == "mempool.space") {
                mempoolHits.incrementAndGet()
                if (path == "/api/v1/prices") {
                    return@mockHttpClient 200 to """{"USD":98765.43}"""
                }
                return@mockHttpClient 503 to "mempool down"
            }
            blockstreamHits.incrementAndGet()
            when (path) {
                "/api/blocks/tip/height" -> 200 to "890500"
                "/api/v1/fees/recommended" -> 404 to "not found"
                "/api/fee-estimates" -> 200 to feeBody
                "/api/v1/prices" -> 404 to "not found"
                "/api/tx/$txid" -> 200 to """{"txid":"$txid","status":{"confirmed":true,"block_height":890000}}"""
                "/api/tx/$txid/outspend/0" -> 200 to """{"spent":false}"""
                "/api/tx/$txid/outspend/1" -> 200 to """{"spent":true}"""
                "/api/tx/$txid/outspend/2" -> 200 to """{}"""
                else -> 200 to "[]"
            }
        }
        val failoverClient = BitcoinEsploraClient(
            baseUrl = "https://mempool.space/api",
            fallbackBaseUrl = "https://blockstream.info/api",
            httpClient = failoverHttp
        )
        val pinned = failoverClient.beginPinnedSyncSession() as BitcoinEsploraClient
        assertEquals("https://blockstream.info/api", pinned.pinnedBackendBaseUrl)
        val mempoolHitsAfterPin = mempoolHits.get()

        // Blockstream "20" fallback
        val fees20 = pinned.fetchRecommendedFees()
        assertTrue(fees20.isLiveEstimate)
        assertEquals(25, fees20.fastestFeeSatPerVb)
        assertEquals(6, fees20.economyFeeSatPerVb) // ceil(5.4) = 6

        // Blockstream "12" fallback when "24" and "20" absent
        feeBody = """{"1":22.0,"3":14.0,"6":9.0,"12":6.1,"144":1.0}"""
        val fees12 = pinned.fetchRecommendedFees()
        assertEquals(7, fees12.economyFeeSatPerVb) // ceil(6.1) = 7

        // Spot price falls back to mempool.space/api/v1/prices ONLY, while UTXO/tx calls stay pinned on blockstream
        assertEquals(98_765.43, pinned.fetchBtcSpotPriceUsd() ?: 0.0, 0.001)
        val hitsBeforeUtxo = mempoolHits.get()
        assertTrue(pinned.fetchAddressUtxosResult(addr).isSuccess)
        assertEquals("UTXO fetch on pinned session must NOT hit mempool.space", hitsBeforeUtxo, mempoolHits.get())
        assertTrue(mempoolHits.get() > mempoolHitsAfterPin) // only /v1/prices hit mempool.space

        // 3. Direct fetchTxJsonResult & fetchTxOutspendResult
        assertEquals(txid, pinned.fetchTxJsonResult(txid).getOrThrow().getString("txid"))
        assertTrue(pinned.fetchTxJsonResult("not-hex").isFailure)
        assertFalse(pinned.fetchTxOutspendResult(txid, 0).getOrThrow())
        assertTrue(pinned.fetchTxOutspendResult(txid, 1).getOrThrow())
        assertTrue("Missing 'spent' field must fail closed", pinned.fetchTxOutspendResult(txid, 2).isFailure)
        assertTrue(pinned.fetchTxOutspendResult(txid, -1).isFailure)
    }

    @Test
    fun verifyBtcHtlcOutpointViaEsplora_fallsBackOnUnsupportedOperationException_andRespectsDirectOutspend() = runTest {
        val acctA = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundPubKeyHex = acctA.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )
        val expectedSpk = BitcoinCryptoEngine.p2wshScriptPubKeyHex(contract.witnessScriptHex)
        val fundingTxid = "cc".repeat(32)
        val fundingTxJson = JSONObject().apply {
            put("txid", fundingTxid)
            put("vin", JSONArray())
            put(
                "vout",
                JSONArray().put(
                    JSONObject()
                        .put("scriptpubkey", expectedSpk)
                        .put("value", 250_000L)
                )
            )
        }

        // 1. Legacy fake inheriting default UnsupportedOperationException for fetchTxJsonResult & fetchTxOutspendResult
        var includeSpendTx = false
        val legacyPort = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats? = null
            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> = emptyList()
            override suspend fun fetchAddressTxsJson(address: String): JSONArray = JSONArray().apply {
                put(fundingTxJson)
                if (includeSpendTx) {
                    put(
                        JSONObject()
                            .put("txid", "dd".repeat(32))
                            .put("vin", JSONArray().put(JSONObject().put("txid", fundingTxid).put("vout", 0)))
                            .put("vout", JSONArray())
                    )
                }
            }
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
            override suspend fun fetchChainTipHeight(): Long = 890_000L
            override suspend fun fetchBtcSpotPriceUsd(): Double = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> = Result.success("ee".repeat(32))
        }
        val legacyEngine = BitcoinWalletSyncAndTxEngine(esplora = legacyPort)
        assertTrue(
            legacyEngine.verifyBtcHtlcOutpointViaEsplora(fundingTxid, 0, 250_000L, contract.witnessScriptHex).isSuccess
        )
        includeSpendTx = true
        assertTrue(
            "Legacy fallback must reject already-spent HTLC outpoint",
            legacyEngine.verifyBtcHtlcOutpointViaEsplora(fundingTxid, 0, 250_000L, contract.witnessScriptHex).isFailure
        )

        // 2. Direct fetchTxJsonResult + fetchTxOutspendResult = true rejects cleanly
        val directSpentPort = object : BitcoinEsploraPort by legacyPort {
            override suspend fun fetchTxJsonResult(txid: String): Result<JSONObject> = Result.success(fundingTxJson)
            override suspend fun fetchTxOutspendResult(txid: String, vout: Int): Result<Boolean> = Result.success(true)
        }
        val directEngine = BitcoinWalletSyncAndTxEngine(esplora = directSpentPort)
        val spentRes = directEngine.verifyBtcHtlcOutpointViaEsplora(fundingTxid, 0, 250_000L, contract.witnessScriptHex)
        assertTrue(spentRes.isFailure)
        assertTrue(spentRes.exceptionOrNull()?.message.orEmpty().contains("already spent", ignoreCase = true))
    }

    // =========================================================================
    // 3. SYNC DELTA EVICTION, TIP FALLBACK, SELECTION, SEND-MAX & PRECISION
    // =========================================================================

    @Test
    fun syncBitcoinWallet_deductsEvictedPendingSpentFromUnconfirmedDelta_andFallsBackToPreviousTipHeight() = runTest {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val profile = buildProfileFromDerived(derived, accountId = "acct_sync_evict")
        val u1 = EsploraUtxoItem("11".repeat(32), 0, 100_000L, confirmed = true, blockHeight = 890_000L)
        val u2 = EsploraUtxoItem("22".repeat(32), 1, 50_000L, confirmed = true, blockHeight = 890_050L)
        val confirmedTx = esploraTxJson(
            txid = "33".repeat(32),
            confirmed = true,
            blockHeight = 890_090L,
            vins = listOf(Triple("44".repeat(32), 0, 60_000L)),
            vinAddresses = listOf(externalRecipient2),
            vouts = listOf(derived.primarySegwitAddress to 50_000L)
        )

        var tipHeightResponse: Long? = 890_100L
        var failScan = false

        val port = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats? {
                if (failScan) return null
                return if (address == derived.primarySegwitAddress) {
                    EsploraAddressStats(address, confirmedFundedSats = 150_000L, confirmedTxCount = 2)
                } else {
                    EsploraAddressStats(address)
                }
            }
            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> =
                if (address == derived.primarySegwitAddress) listOf(u1, u2) else emptyList()
            override suspend fun fetchAddressTxsJson(address: String): JSONArray =
                if (address == derived.primarySegwitAddress) JSONArray().put(confirmedTx) else JSONArray()
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
            override suspend fun fetchChainTipHeight(): Long? = tipHeightResponse
            override suspend fun fetchBtcSpotPriceUsd(): Double = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> = Result.success("ff".repeat(32))
        }

        val engine = BitcoinWalletSyncAndTxEngine(esplora = port, gapLimit = 2, maxIndicesPerBranch = 4)
        engine.pendingSpentTracker.markSpent(
            chain = PendingSpentChain.BITCOIN,
            accountId = profile.accountId,
            outpoints = listOf(PendingOutpoint(u1.txid, u1.vout)),
            spendingTxId = "99".repeat(32)
        )

        // Normal sync: u1 evicted -> unconfirmedDeltaSats == -100,000, totalSats == 50,000
        val snap1 = engine.syncBitcoinWallet(profile)
        assertEquals(150_000L, snap1.confirmedSats)
        assertEquals(-100_000L, snap1.unconfirmedDeltaSats)
        assertEquals(50_000L, snap1.totalSats)
        assertEquals(listOf(u2.txid), snap1.spendableUtxos.map { it.txid })
        assertEquals(11L, snap1.transactions.single().confirmations)
        assertFalse(snap1.isPartialFallback)

        // Next sync: fetchChainTipHeight() returns null -> effectiveTipHeight falls back to 890_100L so confirmations stay 11L
        tipHeightResponse = null
        val snapWithNullTip = engine.syncBitcoinWallet(profile, previousSnapshot = snap1)
        assertEquals(890_100L, snapWithNullTip.chainTipHeight)
        assertEquals(11L, snapWithNullTip.transactions.single().confirmations)
        assertFalse(snapWithNullTip.isPartialFallback)

        // Fallback partial-error sync after u2 is also marked pending-spent -> deducts newly evicted u2 (50,000 sats)
        engine.pendingSpentTracker.markSpent(
            chain = PendingSpentChain.BITCOIN,
            accountId = profile.accountId,
            outpoints = listOf(PendingOutpoint(u2.txid, u2.vout)),
            spendingTxId = "88".repeat(32)
        )
        failScan = true
        val fallbackSnap = engine.syncBitcoinWallet(profile, previousSnapshot = snapWithNullTip)
        assertTrue(fallbackSnap.isPartialFallback)
        assertTrue(fallbackSnap.spendableUtxos.isEmpty())
        assertEquals(-150_000L, fallbackSnap.unconfirmedDeltaSats)
        assertEquals(0L, fallbackSnap.totalSats)
    }

    @Test
    fun prepareBtcSend_validatesChange_skipsUneconomicalDust_andFitsSingleOutputWhenRemainderBelowDust() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val utxoMain = BitcoinUtxoInputSpec(
            txid = "11".repeat(32),
            vout = 0,
            valueSats = 101_400L,
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val utxoExtra = BitcoinUtxoInputSpec(
            txid = "22".repeat(32),
            vout = 0,
            valueSats = 50_000L,
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val utxoDust = BitcoinUtxoInputSpec(
            txid = "33".repeat(32),
            vout = 0,
            valueSats = 680L, // <= 68 vB * 10 sat/vB = 680 sats -> uneconomical at 10 sat/vB
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val engine = BitcoinWalletSyncAndTxEngine()

        // Invalid change address rejected upfront
        val badChangeSnap = buildSnapshot(derived, listOf(utxoMain)).copy(
            primarySegwitAddress = "mtc1invalid",
            nextUnusedSegwitChangeAddress = ""
        )
        assertTrue(engine.prepareBtcSend(badChangeSnap, externalRecipient2, 50_000L, 10).isFailure)

        // Uneconomical dust UTXO alone fails cleanly
        val dustOnlySnap = buildSnapshot(derived, listOf(utxoDust))
        val dustRes = engine.prepareBtcSend(dustOnlySnap, externalRecipient2, 546L, 10)
        assertTrue(dustRes.isFailure)
        assertTrue(dustRes.exceptionOrNull()?.message.orEmpty().contains("uneconomical", ignoreCase = true))

        // Clean 1-output fit when remainder < 546 sats: 101,400 - 100,000 - (110*10) = 300 < 546
        // Must NOT pull utxoExtra; skips utxoDust
        val fitSnap = buildSnapshot(derived, listOf(utxoMain, utxoExtra, utxoDust))
        val fitPlan = engine.prepareBtcSend(fitSnap, externalRecipient2, 100_000L, 10).getOrThrow()
        assertEquals(listOf(utxoMain.txid), fitPlan.selectedInputs.map { it.txid })
        assertEquals(1, fitPlan.outputs.size)
        assertEquals(0L, fitPlan.changeSats)
        assertEquals(1_400L, fitPlan.feeSats)
    }

    @Test
    fun prepareBtcSendMax_sweepsEconomicalUtxos_andEnforcesFeeCapsAndOverride() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val u1 = BitcoinUtxoInputSpec(
            txid = "11".repeat(32),
            vout = 0,
            valueSats = 100_000L,
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val u2 = BitcoinUtxoInputSpec(
            txid = "22".repeat(32),
            vout = 1,
            valueSats = 50_000L,
            address = derived.primaryNestedSegwitAddress,
            addressType = BitcoinAddressType.NESTED_SEGWIT_BIP49,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val uDust = BitcoinUtxoInputSpec(
            txid = "33".repeat(32),
            vout = 0,
            valueSats = 600L, // <= 68*10 = 680 sats
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val engine = BitcoinWalletSyncAndTxEngine()
        val snap = buildSnapshot(derived, listOf(u1, u2, uDust))

        val maxPlan = engine.prepareBtcSendMax(snap, externalRecipient, feeRateSatPerVb = 10).getOrThrow()
        assertEquals(setOf(u1.txid, u2.txid), maxPlan.selectedInputs.map { it.txid }.toSet())
        assertEquals(0L, maxPlan.changeSats)
        assertEquals(1, maxPlan.outputs.size)
        assertEquals(150_000L - maxPlan.feeSats, maxPlan.amountSats)
        assertEquals(maxPlan.amountSats, maxPlan.outputs.single().amountSats)

        // Small UTXO where high fee > 25% cap requires allowHighFeeOverride = true
        val smallSnap = buildSnapshot(
            derived,
            listOf(u1.copy(valueSats = 10_000L))
        )
        assertTrue(engine.prepareBtcSendMax(smallSnap, externalRecipient2, feeRateSatPerVb = 30).isFailure)
        val overridden = engine.prepareBtcSendMax(
            smallSnap,
            externalRecipient2,
            feeRateSatPerVb = 30,
            allowHighFeeOverride = true
        ).getOrThrow()
        assertNotNull(overridden.highFeeWarning)
        assertEquals(10_000L - overridden.feeSats, overridden.amountSats)
    }

    @Test
    fun exactBigDecimalBtcFormatting_andSelfTransferWithOpReturnClassification() = runTest {
        // Exact BigDecimal formatting without Double precision loss
        assertEquals("21000000.00", BitcoinWalletSyncAndTxEngine.formatBtc(2_100_000_000_000_000L))
        assertEquals("20999999.99999999", BitcoinWalletSyncAndTxEngine.formatBtc(2_099_999_999_999_999L))
        assertEquals("0.00000001", BitcoinWalletSyncAndTxEngine.formatBtc(1L))
        assertEquals("1.23456789", BitcoinWalletSyncAndTxEngine.formatBtc(123_456_789L))

        val recMax = TransactionDetailRecord(
            txId = "aa".repeat(32),
            status = WalletTxConfirmationStatus.CONFIRMED,
            timestampMs = 1_735_000_000_000L,
            actionType = WalletTxActionType.BTC_RECEIVED,
            netMlDeltaAtoms = BigInteger.ZERO,
            feeAtoms = BigInteger.ZERO,
            assetSymbol = "BTC",
            btcNetSats = 2_099_999_999_999_999L,
            btcFeeSats = 12_345L
        )
        assertEquals("+20999999.99999999 BTC", recMax.formattedNetBtcExact())
        assertEquals("0.00012345 BTC", recMax.formattedFeeBtcExact())

        val recMinusOneSat = recMax.copy(btcNetSats = -1L, btcFeeSats = 0L)
        assertEquals("-0.00000001 BTC", recMinusOneSat.formattedNetBtcExact())
        assertEquals("0.00000000 BTC", recMinusOneSat.formattedFeeBtcExact())

        // Self-transfer with 0-sat OP_RETURN in parseEsploraTx
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val ownMap = mapOf(
            derived.primarySegwitAddress.lowercase() to DerivedBtcAddressState(
                address = derived.primarySegwitAddress,
                addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
                chainType = HdChainType.EXTERNAL,
                index = 0
            )
        )
        val selfTxJson = esploraTxJson(
            txid = "ab".repeat(32),
            confirmed = false,
            feeSats = 750L,
            weight = 564L,
            vins = listOf(Triple("11".repeat(32), 0, 100_000L)),
            vinAddresses = listOf(derived.primarySegwitAddress),
            vouts = listOf(derived.primarySegwitAddress to 99_250L, "" to 0L),
            voutSpkTypes = listOf("v0_p2wpkh", "op_return")
        )
        val engine = BitcoinWalletSyncAndTxEngine()
        val parsedSelf = engine.parseEsploraTx(selfTxJson, ownMap, 890_000L)!!
        assertEquals(WalletTxActionType.SELF_TRANSFER, parsedSelf.actionType)
        assertEquals(-750L, parsedSelf.btcNetSats)
        assertEquals(750L, parsedSelf.btcFeeSats)
        assertEquals(false, parsedSelf.btcRbfMeta?.canRbfBump) // OP_RETURN (0 sat, blank addr) blocks RBF

        // Explicit JSON null for scriptpubkey_address on OP_RETURN must NOT produce literal "null"
        val nullOpReturnJson = JSONObject(selfTxJson.toString()).apply {
            put("txid", "ac".repeat(32))
            getJSONArray("vout").getJSONObject(1).put("scriptpubkey_address", JSONObject.NULL)
        }
        val parsedNullOpReturn = engine.parseEsploraTx(nullOpReturnJson, ownMap, 890_000L)!!
        assertEquals("", parsedNullOpReturn.outputs[1].address)
        assertEquals(WalletTxActionType.SELF_TRANSFER, parsedNullOpReturn.actionType)
        assertEquals(false, parsedNullOpReturn.btcRbfMeta?.canRbfBump)

        // Self-transfer via signAndBroadcastBtcSend populates optimistic inputs, outputs, and btcRbfMeta
        val (vault, profile) = buildTestVault("test_audit_self_tx_prefs")
        val utxo = BitcoinUtxoInputSpec(
            txid = "22".repeat(32),
            vout = 0,
            valueSats = 200_000L,
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val snap = buildSnapshot(derived, listOf(utxo))
        val broadcastEngine = BitcoinWalletSyncAndTxEngine(
            esplora = object : BitcoinEsploraPort {
                override suspend fun fetchAddressStats(address: String): EsploraAddressStats? = null
                override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> = emptyList()
                override suspend fun fetchAddressTxsJson(address: String): JSONArray? = null
                override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
                override suspend fun fetchChainTipHeight(): Long? = 890_000L
                override suspend fun fetchBtcSpotPriceUsd(): Double? = 95_000.0
                override suspend fun broadcastRawTx(rawTxHex: String): Result<String> =
                    Result.success(Transaction.read(rawTxHex).txid.toString())
            }
        )
        val selfPlan = broadcastEngine.prepareBtcSend(
            snapshot = snap,
            recipientAddress = derived.primarySegwitAddress,
            amountSats = 100_000L,
            feeRateSatPerVb = 10,
            accountId = profile.accountId
        ).getOrThrow()
        assertTrue(selfPlan.isSelfTransfer)
        val outcome = broadcastEngine.signAndBroadcastBtcSend(vault, selfPlan).getOrThrow()
        assertEquals(WalletTxActionType.SELF_TRANSFER, outcome.optimisticRecord.actionType)
        assertEquals(-selfPlan.feeSats, outcome.optimisticRecord.btcNetSats)
        assertEquals(selfPlan.feeSats, outcome.optimisticRecord.btcFeeSats)
        assertEquals(utxo.txid, outcome.optimisticRecord.inputs.single().sourceTxId)
        assertEquals(utxo.vout, outcome.optimisticRecord.inputs.single().sourceVout)
        assertEquals(BitcoinCryptoEngine.RBF_SEQUENCE, outcome.optimisticRecord.inputs.single().sequence)
        assertEquals(selfPlan.outputs.size, outcome.optimisticRecord.outputs.size)
        assertTrue(outcome.optimisticRecord.btcRbfMeta?.canRbfBump == true)
        vault.wipeVault()
    }

    // =========================================================================
    // 4. BIP-125 RBF REPLACEMENT (PREPARE, SIGN & BROADCAST, HTLC FUNDING SYNC)
    // =========================================================================

    @Test
    fun prepareBtcRbfBump_reconstructsInputs_enforcesBip125Rules3And4_handlesExtrasAndSelfTransfer() {
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val changeAddr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.segwitZpub,
            BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            HdChainType.CHANGE,
            0
        )
        val derivedStates = listOf(
            DerivedBtcAddressState(derived.primarySegwitAddress, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0, txCount = 1),
            DerivedBtcAddressState(changeAddr, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 0, txCount = 1)
        )
        val ownMap = derivedStates.associateBy { it.address.lowercase() }
        val engine = BitcoinWalletSyncAndTxEngine()

        // 1. Original tx with external recipient (60,000) + change (39,000), input 100,000 (fee 1,000, vsize 141, rate ~7.09 sat/vB)
        // Note: snapshot.spendableUtxos is EMPTY -> reconstructs inputs strictly from originalTx.inputs + snapshot.derivedAddresses!
        val origJson = esploraTxJson(
            txid = "aa".repeat(32),
            confirmed = false,
            feeSats = 1_000L,
            weight = 564L, // 141 vB
            vins = listOf(Triple("11".repeat(32), 0, 100_000L)),
            vinAddresses = listOf(derived.primarySegwitAddress),
            vinSequences = listOf(BitcoinCryptoEngine.RBF_SEQUENCE),
            vouts = listOf(externalRecipient2 to 60_000L, changeAddr to 39_000L)
        )
        val origTx = engine.parseEsploraTx(origJson, ownMap, 890_000L)!!
        assertTrue(origTx.btcRbfMeta?.canRbfBump == true)

        val emptyUtxoSnap = buildSnapshot(derived, utxos = emptyList(), derivedAddresses = derivedStates)

        // BIP-125 Rule 3: newRate <= origFeeRate (~7.09) rejected
        assertTrue(engine.prepareBtcRbfBump(emptyUtxoSnap, origTx, newFeeRateSatPerVb = 7).isFailure)

        // BIP-125 Rule 4: at newRate = 8 sat/vB, 8 * 141 = 1,128 < origFee(1,000) + vsize(141) = 1,141 -> fee MUST be >= 1,141!
        val bumpPlan = engine.prepareBtcRbfBump(emptyUtxoSnap, origTx, newFeeRateSatPerVb = 8).getOrThrow()
        assertTrue(bumpPlan.isRbfReplacement)
        assertEquals(origTx.txId, bumpPlan.replacedTxId)
        assertEquals(1_141L, bumpPlan.feeSats)
        assertEquals(60_000L, bumpPlan.outputs.first { it.address == externalRecipient2 }.amountSats)
        assertEquals(100_000L - 60_000L - 1_141L, bumpPlan.changeSats)

        // Rejects unaddressable/sub-dust output even if caller tampers btcRbfMeta
        val opReturnTx = origTx.copy(
            outputs = origTx.outputs + DecodedTxOutputItem(2, "OP_RETURN", address = "", coinAtoms = BigInteger.ZERO),
            btcRbfMeta = BtcRbfMetadata(true, 141L, 7.0, true, canRbfBump = true)
        )
        assertTrue(engine.prepareBtcRbfBump(emptyUtxoSnap, opReturnTx, 20).isFailure)

        val subDustOutTx = origTx.copy(
            outputs = origTx.outputs.mapIndexed { idx, out ->
                if (idx == 1) out.copy(coinAtoms = BigInteger.valueOf(500L)) else out
            },
            btcRbfMeta = BtcRbfMetadata(true, 141L, 7.0, true, canRbfBump = true)
        )
        assertTrue(engine.prepareBtcRbfBump(emptyUtxoSnap, subDustOutTx, 20).isFailure)

        // Rejects non-RBF sequence (0xFFFFFFFF)
        val nonRbfTx = origTx.copy(
            inputs = origTx.inputs.map { it.copy(sequence = 0xFFFFFFFFL) },
            btcRbfMeta = BtcRbfMetadata(isRbfSignaled = false, 141L, 7.0, true, canRbfBump = false)
        )
        assertTrue(engine.prepareBtcRbfBump(emptyUtxoSnap, nonRbfTx, 20).isFailure)

        // 2. No change output in original tx (100,000 in -> 99,000 external, 1,000 fee) -> pulls extra UTXO from spendableUtxos!
        val noChangeJson = esploraTxJson(
            txid = "bb".repeat(32),
            confirmed = false,
            feeSats = 1_000L,
            weight = 440L, // 110 vB
            vins = listOf(Triple("11".repeat(32), 0, 100_000L)),
            vinAddresses = listOf(derived.primarySegwitAddress),
            vinSequences = listOf(BitcoinCryptoEngine.RBF_SEQUENCE),
            vouts = listOf(externalRecipient2 to 99_000L)
        )
        val noChangeTx = engine.parseEsploraTx(noChangeJson, ownMap, 890_000L)!!
        val extraUtxo = BitcoinUtxoInputSpec(
            txid = "55".repeat(32),
            vout = 0,
            valueSats = 30_000L,
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val snapWithExtra = buildSnapshot(derived, utxos = listOf(extraUtxo), derivedAddresses = derivedStates)
        val bumpedWithExtra = engine.prepareBtcRbfBump(snapWithExtra, noChangeTx, newFeeRateSatPerVb = 15).getOrThrow()
        assertEquals(2, bumpedWithExtra.selectedInputs.size)
        assertEquals(99_000L, bumpedWithExtra.outputs.first { it.address == externalRecipient2 }.amountSats)
        assertTrue(bumpedWithExtra.changeSats >= 546L)

        // 3. Self-transfer RBF reduces own output while keeping >= 546 sats
        val selfJson = esploraTxJson(
            txid = "cc".repeat(32),
            confirmed = false,
            feeSats = 1_000L,
            weight = 440L,
            vins = listOf(Triple("11".repeat(32), 0, 50_000L)),
            vinAddresses = listOf(derived.primarySegwitAddress),
            vinSequences = listOf(BitcoinCryptoEngine.RBF_SEQUENCE),
            vouts = listOf(derived.primarySegwitAddress to 49_000L)
        )
        val selfTx = engine.parseEsploraTx(selfJson, ownMap, 890_000L)!!
        val selfBump = engine.prepareBtcRbfBump(emptyUtxoSnap, selfTx, newFeeRateSatPerVb = 20).getOrThrow()
        assertTrue(selfBump.isSelfTransfer)
        assertEquals(1, selfBump.outputs.size)
        assertEquals(50_000L - selfBump.feeSats, selfBump.outputs.single().amountSats)
        assertTrue(selfBump.outputs.single().amountSats >= 546L)
    }

    @Test
    fun signAndBroadcastBtcRbfBump_broadcastsHigherFeeTx_updatesTracker_andUpdatesHtlcFundingStore() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val changeAddr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            derived.segwitZpub,
            BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            HdChainType.CHANGE,
            0
        )
        val (vault, profile) = buildTestVault("test_audit_rbf_htlc_vault")
        val htlcStore = HtlcSwapPersistenceStore(
            app,
            prefsName = "test_audit_rbf_htlc_store",
            testSecretKey = SecretKeySpec(ByteArray(32) { (it + 31).toByte() }, "AES")
        )
        htlcStore.clearAll()

        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = derived.primarySegwitPubKeyHex,
            refundPubKeyHex = derived.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )

        val broadcastRawTxs = mutableListOf<String>()
        val engine = BitcoinWalletSyncAndTxEngine(
            esplora = object : BitcoinEsploraPort {
                override suspend fun fetchAddressStats(address: String): EsploraAddressStats? = null
                override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> = emptyList()
                override suspend fun fetchAddressTxsJson(address: String): JSONArray? = null
                override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
                override suspend fun fetchChainTipHeight(): Long? = 890_000L
                override suspend fun fetchBtcSpotPriceUsd(): Double? = 95_000.0
                override suspend fun broadcastRawTx(rawTxHex: String): Result<String> {
                    broadcastRawTxs.add(rawTxHex)
                    return Result.success(Transaction.read(rawTxHex).txid.toString())
                }
            }
        )

        val fundingUtxo = BitcoinUtxoInputSpec(
            txid = "11".repeat(32),
            vout = 0,
            valueSats = 200_000L,
            address = derived.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0
        )
        val derivedStates = listOf(
            DerivedBtcAddressState(derived.primarySegwitAddress, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 0, txCount = 1),
            DerivedBtcAddressState(changeAddr, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 0, txCount = 1)
        )
        val snap = buildSnapshot(derived, listOf(fundingUtxo), derivedAddresses = derivedStates)

        // 1. Fund HTLC at 5 sat/vB
        val htlcPlan = engine.prepareBtcHtlcFunding(
            snapshot = snap,
            secretHashHex = pair.sha256HashHex,
            counterpartySpendPubKeyHex = derived.primarySegwitPubKeyHex,
            amountSats = 100_000L,
            refundCsvBlocks = 72,
            feeRateSatPerVb = 5,
            mlCounterpartyTimelockBlocks = 1440L,
            generatedSecretPreimageHex = pair.secretPreimageHex,
            accountId = profile.accountId
        ).getOrThrow()
        val origOutcome = engine.signAndBroadcastBtcSend(vault, htlcPlan, persistenceStore = htlcStore).getOrThrow()
        val origTxId = origOutcome.txid
        assertTrue(engine.pendingSpentTracker.isSpent(PendingSpentChain.BITCOIN, fundingUtxo.txid, fundingUtxo.vout))

        // 2. RBF bump the HTLC funding tx to 20 sat/vB
        val rbfPlan = engine.prepareBtcRbfBump(
            snapshot = snap,
            originalTx = origOutcome.optimisticRecord,
            newFeeRateSatPerVb = 20,
            accountId = profile.accountId
        ).getOrThrow()
        val rbfOutcome = engine.signAndBroadcastBtcRbfBump(vault, rbfPlan, persistenceStore = htlcStore).getOrThrow()

        assertEquals(origTxId, rbfOutcome.replacedTxId)
        assertNotEquals(origTxId, rbfOutcome.txid)
        assertEquals(WalletTxActionType.BTC_HTLC_SWAP, rbfOutcome.optimisticRecord.actionType)
        assertTrue(rbfOutcome.optimisticRecord.btcFeeSats > origOutcome.optimisticRecord.btcFeeSats)

        val decodedReplacement = Transaction.read(rbfOutcome.rawTxHex)
        assertEquals(rbfOutcome.txid, decodedReplacement.txid.toString())
        assertEquals(fundingUtxo.txid, decodedReplacement.txIn.single().outPoint.txid.toString())

        // HtlcSwapPersistenceStore must now point to replacement txid + recomputed vout
        val updatedHtlc = htlcStore.findBySecretHash(pair.sha256HashHex).single()
        assertEquals(rbfOutcome.txid, updatedHtlc.fundingTxId)
        val expectedVout = rbfPlan.outputs.indexOfFirst { it.address.equals(contract.p2wshAddress, ignoreCase = true) }
        assertEquals(expectedVout, updatedHtlc.fundingVout)
        assertEquals(HtlcSwapLifecycleStatus.BROADCAST_MEMPOOL, updatedHtlc.status)
        assertTrue(engine.pendingSpentTracker.isSpent(PendingSpentChain.BITCOIN, fundingUtxo.txid, fundingUtxo.vout))
        vault.wipeVault()
    }

    // =========================================================================
    // 5. HTLC CSV MATURITY PRE-CHECK BEFORE VAULT DECRYPTION
    // =========================================================================

    @Test
    fun signAndBroadcastBtcHtlcRefund_enforcesCsvMaturityBeforeVaultDecryption_andPreservesLegacyMockCompat() = runTest {
        val delegateKeys = TestVaultKeyProviders.inMemoryWalletKeyProvider()
        val existingKeyLookups = AtomicInteger(0)
        val countingKeyProvider = object : VaultKeyProvider {
            override fun getOrCreateKey(alias: String, requireUserAuth: Boolean): SecretKey =
                delegateKeys.getOrCreateKey(alias, requireUserAuth)

            override fun getExistingKeyOrNull(alias: String): SecretKey? {
                existingKeyLookups.incrementAndGet()
                return delegateKeys.getExistingKeyOrNull(alias)
            }

            override fun deleteKey(alias: String) = delegateKeys.deleteKey(alias)
        }
        val (vault, profile) = buildTestVault("test_audit_htlc_maturity_vault", keyProvider = countingKeyProvider)

        val derived = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()
        val contract = BitcoinCryptoEngine.buildBtcHtlcContract(
            secretHashHex = pair.sha256HashHex,
            spendPubKeyHex = derived.primarySegwitPubKeyHex,
            refundPubKeyHex = derived.primarySegwitPubKeyHex,
            refundCsvBlocks = 72
        )
        val expectedSpk = BitcoinCryptoEngine.p2wshScriptPubKeyHex(contract.witnessScriptHex)
        val fundingTxid = "ab".repeat(32)

        var txStatusObj: JSONObject? = JSONObject().put("confirmed", false)
        var chainTipHeight: Long? = 890_050L
        val broadcastCalls = AtomicInteger(0)

        val port = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats? = null
            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> = emptyList()
            override suspend fun fetchAddressTxsJson(address: String): JSONArray = JSONArray()
            override suspend fun fetchTxJsonResult(txid: String): Result<JSONObject> = Result.success(
                JSONObject().apply {
                    put("txid", fundingTxid)
                    put("vin", JSONArray())
                    put("vout", JSONArray().put(JSONObject().put("scriptpubkey", expectedSpk).put("value", 250_000L)))
                    txStatusObj?.let { put("status", it) }
                }
            )
            override suspend fun fetchTxOutspendResult(txid: String, vout: Int): Result<Boolean> = Result.success(false)
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
            override suspend fun fetchChainTipHeight(): Long? = chainTipHeight
            override suspend fun fetchBtcSpotPriceUsd(): Double? = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> {
                broadcastCalls.incrementAndGet()
                return Result.success(Transaction.read(rawTxHex).txid.toString())
            }
        }
        val engine = BitcoinWalletSyncAndTxEngine(esplora = port)
        existingKeyLookups.set(0)

        // 1. Unconfirmed in mempool -> fails closed BEFORE vault decryption
        val unconfirmedRes = engine.signAndBroadcastBtcHtlcRefund(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            refundCsvBlocks = 72,
            destinationAddress = derived.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue(unconfirmedRes.isFailure)
        assertTrue(unconfirmedRes.exceptionOrNull()?.message.orEmpty().contains("unconfirmed", ignoreCase = true))
        assertEquals("Unconfirmed HTLC must fail BEFORE vault decryption", 0, existingKeyLookups.get())
        assertEquals(0, broadcastCalls.get())

        // 2. Confirmed with only 51/72 confirmations -> fails closed BEFORE vault decryption
        txStatusObj = JSONObject().put("confirmed", true).put("block_height", 890_000L)
        chainTipHeight = 890_050L // 890050 - 890000 + 1 = 51 < 72
        val immatureRes = engine.signAndBroadcastBtcHtlcRefund(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            refundCsvBlocks = 72,
            destinationAddress = derived.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue(immatureRes.isFailure)
        assertTrue(immatureRes.exceptionOrNull()?.message.orEmpty().contains("51/72", ignoreCase = true))
        assertEquals("Immature CSV HTLC must fail BEFORE vault decryption", 0, existingKeyLookups.get())
        assertEquals(0, broadcastCalls.get())

        // 3. Confirmed with block_height > 0, but fetchChainTipHeight() returns null -> fails closed BEFORE vault decryption
        chainTipHeight = null
        val nullTipRes = engine.signAndBroadcastBtcHtlcRefund(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            refundCsvBlocks = 72,
            destinationAddress = derived.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue(nullTipRes.isFailure)
        assertTrue(nullTipRes.exceptionOrNull()?.message.orEmpty().contains("chain tip", ignoreCase = true))
        assertEquals("Unavailable tip height must fail BEFORE vault decryption", 0, existingKeyLookups.get())
        assertEquals(0, broadcastCalls.get())

        // 4. Mature (confirmations = 72 >= 72) -> decrypts, signs, and broadcasts
        chainTipHeight = 890_071L // 890071 - 890000 + 1 = 72
        val matureRes = engine.signAndBroadcastBtcHtlcRefund(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            refundCsvBlocks = 72,
            destinationAddress = derived.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue("Mature HTLC refund should succeed: ${matureRes.exceptionOrNull()}", matureRes.isSuccess)
        assertEquals(1, existingKeyLookups.get())
        assertEquals(1, broadcastCalls.get())

        // 5. Legacy mock without `status` object preserves backward compatibility
        engine.pendingSpentTracker.clearAll()
        txStatusObj = null
        val legacyCompatRes = engine.signAndBroadcastBtcHtlcRefund(
            vaultManager = vault,
            htlcTxid = fundingTxid,
            htlcVout = 0,
            htlcAmountSats = 250_000L,
            witnessScriptHex = contract.witnessScriptHex,
            refundCsvBlocks = 72,
            destinationAddress = derived.primarySegwitAddress,
            feeRateSatPerVb = 10,
            expectedAccountId = profile.accountId
        )
        assertTrue("Legacy mock without status object should still succeed: ${legacyCompatRes.exceptionOrNull()}", legacyCompatRes.isSuccess)
        assertEquals(2, broadcastCalls.get())
        vault.wipeVault()
    }

    private inline fun assertThrowsIllegalArg(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
