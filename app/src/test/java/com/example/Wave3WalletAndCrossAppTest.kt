package com.example

import android.app.Application
import android.content.Context
import androidx.biometric.BiometricManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Bech32mValidationStatus
import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerStakingMath
import com.example.data.remote.MintlayerApiV2Client
import com.example.data.remote.MintlayerApiV2Config
import com.example.poolops.PoolOpsColdDecommissionUriParser
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsTransportGuard
import com.example.poolops.PoolOpsVaultStore
import com.example.wallet.ActivityCsvAndPortfolioEngine
import com.example.wallet.BiometricAuthHelper
import com.example.wallet.Bip39MnemonicEngine
import com.example.wallet.BitcoinAddressType
import com.example.wallet.BitcoinCryptoEngine
import com.example.wallet.BitcoinEsploraClient
import com.example.wallet.BitcoinEsploraPort
import com.example.wallet.BitcoinFeeRecommendations
import com.example.wallet.BitcoinTxOutputSpec
import com.example.wallet.BitcoinUtxoInputSpec
import com.example.wallet.BitcoinWalletSnapshot
import com.example.wallet.BitcoinWalletSyncAndTxEngine
import com.example.wallet.DerivedAccountKeyMaterial
import com.example.wallet.DerivedHdAddressState
import com.example.wallet.EsploraAddressStats
import com.example.wallet.EsploraUtxoItem
import com.example.wallet.ExplorerEntityResult
import com.example.wallet.HdChainType
import com.example.wallet.HtlcSpendInputSpec
import com.example.wallet.MintlayerCryptoEngine
import com.example.wallet.MintlayerHtlcSwapEngine
import com.example.wallet.MintlayerTransactionBuilder
import com.example.wallet.MobileBlockExplorerEngine
import com.example.wallet.NativeMintlayerCryptoEngine
import com.example.wallet.NonCustodialSnapshotCacheStore
import com.example.wallet.NonCustodialVaultProfile
import com.example.wallet.NonCustodialWalletSnapshot
import com.example.wallet.SendAssetRequest
import com.example.wallet.SignedTransferTransactionResult
import com.example.wallet.SpendableLockEncodingKind
import com.example.wallet.SpendableUtxoInputSpec
import com.example.wallet.TransferOutputSpec
import com.example.wallet.WalletHtlcPosition
import com.example.wallet.WalletVaultManager
import java.math.BigInteger
import java.security.MessageDigest
import java.security.Principal
import java.security.PublicKey
import java.security.cert.CertificateExpiredException
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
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
class Wave3WalletAndCrossAppTest {

    private val mnemonicA =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about"

    private fun testBech32m(hrp: String, byteLen: Int, seed: Int): String {
        val payload = ByteArray(byteLen) { idx ->
            if (idx == 0 && (hrp == "mtc" || hrp == "mmtc")) 0x00.toByte()
            else ((seed * 31 + idx * 17 + 5) and 0xFF).toByte()
        }
        return MintlayerBech32mCodec.encode(hrp, payload)
    }

    private fun fakeCryptoEngine(): MintlayerCryptoEngine = object : MintlayerCryptoEngine {
        override fun deriveMainnetAccount(mnemonic: String, passphrase: String?): DerivedAccountKeyMaterial {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$mnemonic|${passphrase.orEmpty()}".toByteArray(Charsets.UTF_8))
            return DerivedAccountKeyMaterial(
                accountPrivKeyBlob = digest.copyOf(),
                accountPubKeyBlob = digest.copyOf(),
                primaryReceiveAddress = testBech32m("mtc", 21, 1)
            )
        }

        override fun deriveReceivingAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            testBech32m("mtc", 21, 10 + index)

        override fun deriveChangeAddress(accountPubKeyBlob: ByteArray, index: Int): String =
            testBech32m("mtc", 21, 100 + index)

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
        ): SignedTransferTransactionResult = SignedTransferTransactionResult("11".repeat(32), "aa".repeat(32), 250L)
    }

    // Minimal BIP-350 raw-word encoder used solely to craft checksum-valid test vectors with non-zero padding bits.
    private fun encodeRawBech32mWords(hrp: String, dataWords: IntArray): String {
        val charset = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
        fun polymod(values: IntArray): Int {
            val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
            var chk = 1
            for (v in values) {
                val b = chk ushr 25
                chk = ((chk and 0x1ffffff) shl 5) xor v
                for (i in 0 until 5) {
                    if (((b ushr i) and 1) != 0) chk = chk xor gen[i]
                }
            }
            return chk
        }
        val hrpExp = IntArray(hrp.length * 2 + 1)
        for (i in hrp.indices) {
            val c = hrp[i].code
            hrpExp[i] = c ushr 5
            hrpExp[i + hrp.length + 1] = c and 31
        }
        val combined = IntArray(hrpExp.size + dataWords.size + 6)
        hrpExp.copyInto(combined, 0)
        dataWords.copyInto(combined, hrpExp.size)
        val pm = polymod(combined) xor 0x2bc830a3
        val sb = StringBuilder(hrp.length + 1 + dataWords.size + 6)
        sb.append(hrp).append('1')
        for (w in dataWords) sb.append(charset[w])
        for (i in 0 until 6) sb.append(charset[(pm ushr (5 * (5 - i))) and 31])
        return sb.toString()
    }

    // =========================================================================
    // Cross-App #4: Mintlayer Core effective_pool_balance & PoS Saturation Math
    // =========================================================================

    @Test
    fun crossApp4_effectivePoolBalance_matchesMintlayerCoreTestVectorsAndSaturationMath() {
        val atomsPerMl = BigInteger.valueOf(MintlayerStakingMath.ATOMS_PER_ML)
        val supply600M = BigInteger.valueOf(600_000_000L).multiply(atomsPerMl)
        val pool200k = BigInteger.valueOf(200_000L).multiply(atomsPerMl)

        // Exact Mintlayer Core `consensus/src/pos/effective_pool_balance.rs` vectors:
        assertEquals(
            BigInteger("18679146570104142"),
            MintlayerStakingMath.computeEffectivePoolBalanceAtoms(
                pledgeAtoms = BigInteger.valueOf(40_000L).multiply(atomsPerMl),
                poolBalanceAtoms = pool200k,
                finalSupplyAtoms = supply600M
            )
        )
        assertEquals(
            BigInteger("18735220536467646"),
            MintlayerStakingMath.computeEffectivePoolBalanceAtoms(
                pledgeAtoms = BigInteger.valueOf(80_000L).multiply(atomsPerMl),
                poolBalanceAtoms = pool200k,
                finalSupplyAtoms = supply600M
            )
        )
        assertEquals(
            BigInteger("18773381985798363"),
            MintlayerStakingMath.computeEffectivePoolBalanceAtoms(
                pledgeAtoms = BigInteger.valueOf(150_000L).multiply(atomsPerMl),
                poolBalanceAtoms = pool200k,
                finalSupplyAtoms = supply600M
            )
        )
        assertEquals(
            BigInteger("18753911858588813"),
            MintlayerStakingMath.computeEffectivePoolBalanceAtoms(
                pledgeAtoms = BigInteger.valueOf(200_000L).multiply(atomsPerMl),
                poolBalanceAtoms = pool200k,
                finalSupplyAtoms = supply600M
            )
        )

        // Mainnet protocol saturation cap z = 599,990,800 / 1000 = 599,990.8 ML (replaces old 20M ML cap)
        assertEquals(599_990.8, MintlayerStakingMath.OPTIMAL_POOL_SATURATION_CAP_ML, 1e-6)
        assertEquals(0.0, MintlayerStakingMath.computePoolSaturationPercent(0.0, 40_000.0), 1e-9)
        assertEquals(100.0, MintlayerStakingMath.computePoolSaturationPercent(599_990.8, 40_000.0), 1e-6)
        assertEquals(200.0, MintlayerStakingMath.computePoolSaturationPercent(599_990.8 * 2.0, 40_000.0), 1e-6)

        val satHalf = MintlayerStakingMath.computePoolSaturationPercent(300_000.0, 40_000.0)
        assertTrue("300k ML pool should be near ~50% saturation under 599,990.8 ML cap (was $satHalf)", satHalf in 48.0..52.5)

        // Higher pledge at saturation gives higher effective pool balance & yield efficiency
        val effLowPledge = MintlayerStakingMath.computeEffectivePoolBalanceMl(40_000.0, 599_990.8)
        val effHighPledge = MintlayerStakingMath.computeEffectivePoolBalanceMl(500_000.0, 599_990.8)
        assertTrue(effHighPledge > effLowPledge)
        assertTrue(
            MintlayerStakingMath.computeEffectiveYieldEfficiencyRatio(500_000.0, 599_990.8) >
                MintlayerStakingMath.computeEffectiveYieldEfficiencyRatio(40_000.0, 599_990.8)
        )

        // Year-3 default era (113 ML/block, 200M ML fallback stake) -> 14.8482% base APY, while oversaturated pool dilutes proportionally
        assertEquals(
            MintlayerStakingMath.GROSS_PROTOCOL_BASE_APY_PCT,
            MintlayerStakingMath.computePoolEffectiveApyPercent(0.0, 0.0),
            1e-6
        )
        assertEquals(14.8482, MintlayerStakingMath.computePoolEffectiveApyPercent(0.0, 0.0), 1e-4)
        val atCapApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
            marginPercent = 0.0,
            costPerBlockMl = 0.0,
            poolTotalStakedMl = 599_990.8,
            operatorPledgeMl = 40_000.0
        )
        val doubleCapApy = MintlayerStakingMath.computePoolEffectiveApyPercent(
            marginPercent = 0.0,
            costPerBlockMl = 0.0,
            poolTotalStakedMl = 599_990.8 * 2.0,
            operatorPledgeMl = 40_000.0
        )
        assertEquals(atCapApy / 2.0, doubleCapApy, 0.05)
    }

    @Test
    fun p3_7_mobileBlockExplorerPoolLookup_mapsStakerBalanceSeparatelyFromDelegationsBalance() = runTest {
        val poolId = testBech32m("mpool", 32, 77)
        val decomm = testBech32m("mtc", 21, 78)
        val vrf = testBech32m("mvrfpk", 33, 79)

        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val body = """
                    {
                      "pool_id": "$poolId",
                      "pledge": {"atoms": "4000000000000000", "decimal": "40000"},
                      "staker_balance": {"atoms": "5500000000000000", "decimal": "55000"},
                      "delegations_balance": {"atoms": "45000000000000000", "decimal": "450000"},
                      "balance": {"atoms": "50500000000000000", "decimal": "505000"},
                      "margin_ratio_per_thousand": "25",
                      "cost_per_block": {"atoms": "1000000000000", "decimal": "10"},
                      "decommission_destination": "$decomm",
                      "vrf_public_key": "$vrf",
                      "decommissioned": false,
                      "creation_block_height": 123456
                    }
                """.trimIndent()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val engine = MobileBlockExplorerEngine(MintlayerApiV2Client(httpClient = mockHttp))
        val pool = engine.lookupUniversalEntity(poolId).getOrThrow() as ExplorerEntityResult.Pool

        assertEquals(40_000.0, pool.pledgeMl, 1e-6)
        assertEquals("stakerBalanceMl MUST NOT be overwritten by delegations_balance", 55_000.0, pool.stakerBalanceMl, 1e-6)
        assertEquals(450_000.0, pool.delegationsBalanceMl, 1e-6)
        assertEquals(505_000.0, pool.totalPoolBalanceMl, 1e-6)
    }

    // =========================================================================
    // Cross-App #5 / P2-6: Strict Per-HRP Bech32m Validation & Default Strict Check
    // =========================================================================

    @Test
    fun crossApp5_and_p2_6_strictPerHrpBech32mLengthsAndNoPaddingFallbacks() {
        // Default MintlayerApiV2Config enforces strict Bech32m checksums
        assertTrue(MintlayerApiV2Config().enforceStrictBech32mChecksum)

        // All 11 official Mainnet HRPs accept exact SCALE byte lengths
        val validCases = listOf(
            "mtc" to 21,
            "mmtc" to 21,
            "mpool" to 32,
            "mdelg" to 32,
            "mmltk" to 32,
            "mordr" to 32,
            "mvrfpk" to 33,
            "mshc" to 33,
            "mstc" to 33,
            "mptc" to 34,
            "mptc" to 35,
            "mpkc" to 34,
            "mpkc" to 35
        )
        for ((hrp, len) in validCases) {
            val encoded = testBech32m(hrp, len, seed = len + hrp.hashCode())
            val res = MintlayerBech32mCodec.validate(encoded)
            assertTrue("Expected $hrp ($len B) valid, got ${res.status}: ${res.diagnosticMessage}", res.isValidMainnet)
            assertEquals(len, res.payloadByteCount)
        }

        // Wrong payload lengths MUST fail closed with INVALID_LENGTH
        val invalidCases = listOf(
            "mtc" to 20,
            "mtc" to 22,
            "mmtc" to 20,
            "mpool" to 31,
            "mdelg" to 33,
            "mmltk" to 21,
            "mordr" to 31,
            "mvrfpk" to 32,
            "mshc" to 32,
            "mstc" to 32,
            "mptc" to 33,
            "mptc" to 36,
            "mpkc" to 33,
            "mpkc" to 36
        )
        for ((hrp, len) in invalidCases) {
            val encoded = testBech32m(hrp, len, seed = len + 19)
            val res = MintlayerBech32mCodec.validate(encoded)
            assertFalse("Wrong length $hrp ($len B) MUST be rejected", res.isValidMainnet)
            assertEquals(Bech32mValidationStatus.INVALID_LENGTH, res.status)
        }

        // Non-zero BIP-350 trailing padding bits MUST fail closed (no .drop(1) or (size*5)/8 fallback!)
        // 34 5-bit words = 170 bits = 21*8 + 2 trailing bits. Setting the last 5-bit word to 0x01 sets non-zero padding!
        val badPadWords = IntArray(34) { idx -> if (idx == 33) 1 else 0 }
        val nonZeroPadBech32m = encodeRawBech32mWords("mtc", badPadWords)
        val padCheck = MintlayerBech32mCodec.validate(nonZeroPadBech32m)
        assertFalse("Non-zero BIP-350 padding bits MUST fail closed", padCheck.isValidMainnet)
        assertEquals(Bech32mValidationStatus.INVALID_LENGTH, padCheck.status)
    }

    // =========================================================================
    // Cross-App #6 / P2-17: CSV Formula Injection Hardening
    // =========================================================================

    @Test
    fun crossApp6_and_p2_17_csvEscapingNeutralizesTrimmedAndControlPrefixedFormulas() {
        val maliciousCells = listOf(
            " =HYPERLINK(\"http://evil.example\")",
            "   =1+1",
            "+1+HYPERLINK(\"http://evil.example\")",
            "+1+1",
            "-cmd|'/C calc'!A0",
            "-1-1",
            "\t=1+1",
            "\r=1+1",
            "\n=1+1",
            "  @SUM(A1:A10)",
            "|calc"
        )
        for (cell in maliciousCells) {
            val escaped = ActivityCsvAndPortfolioEngine.escapeCsvField(cell)
            assertTrue(
                "Malicious formula cell [$cell] MUST be neutralized with leading single quote, got: $escaped",
                escaped.startsWith("\"'")
            )
        }

        // Plain finite signed numbers remain clean numeric literals
        assertEquals("-12.34", ActivityCsvAndPortfolioEngine.escapeCsvField("-12.34"))
        assertEquals("+0.5", ActivityCsvAndPortfolioEngine.escapeCsvField("+0.5"))
        assertEquals("-0.00150000", ActivityCsvAndPortfolioEngine.escapeCsvField("-0.00150000"))
        assertEquals("+25", ActivityCsvAndPortfolioEngine.escapeCsvField("+25"))
    }

    // =========================================================================
    // P2-3: Zero Plaintext Fallback in Production WalletVaultManager & PoolOpsVaultStore
    // =========================================================================

    @Test
    fun p2_3_productionVaultAndPoolOpsStore_failClosedWithoutAndroidKeyStoreAndNeverWriteFallbackKey() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val walletPrefsName = "test_wave3_prod_vault_prefs"
        app.getSharedPreferences(walletPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(PoolOpsVaultStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        // Production public constructors (keyProvider = null) MUST fail closed when AndroidKeyStore is absent
        val prodWalletVault = WalletVaultManager(
            context = app,
            cryptoEngine = fakeCryptoEngine(),
            keyStoreAlias = "test_wave3_prod_alias",
            prefsName = walletPrefsName
        )
        val walletCreateRes = prodWalletVault.createOrImportVault(mnemonicA, null, "Prod Vault")
        assertTrue("Production WalletVaultManager MUST fail closed without AndroidKeyStore", walletCreateRes.isFailure)
        assertFalse(
            "Production WalletVaultManager MUST NEVER persist plaintext fallback AES key",
            app.getSharedPreferences(walletPrefsName, Context.MODE_PRIVATE).contains("test_fallback_aes_key")
        )

        val prodPoolOpsVault = PoolOpsVaultStore(app)
        val poolOpsSaveRes = prodPoolOpsVault.savePairing(
            PoolOpsPairingConfig(
                nodeId = "node-1",
                label = "Node 1",
                baseUrl = "https://staker.ts.net:3001",
                certFingerprintSha256 = "ab".repeat(32)
            ),
            rawBearerToken = "secret_token"
        )
        assertTrue("Production PoolOpsVaultStore MUST fail closed without AndroidKeyStore", poolOpsSaveRes.isFailure)
        assertFalse(
            "Production PoolOpsVaultStore MUST NEVER persist plaintext fallback AES key",
            app.getSharedPreferences(PoolOpsVaultStore.PREFS_NAME, Context.MODE_PRIVATE).contains("test_fallback_aes_key")
        )
    }

    // =========================================================================
    // P2-2 & P2-5: Bitcoin Watch-Only Key Scan & Signer Safety Assertions
    // =========================================================================

    @Test
    fun p2_2_and_p2_5_bitcoinWatchOnlyKeyScanAndSignerSafetyGuards() {
        val acct = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)

        // Watch-only scan from zpub locates external index 7 and change index 13 without private keys
        val ext7Pub = BitcoinCryptoEngine.derivePublicKeyHexFromAccountXpub(
            acct.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 7
        )
        val chg13Pub = BitcoinCryptoEngine.derivePublicKeyHexFromAccountXpub(
            acct.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.CHANGE, 13
        )
        assertEquals(
            HdChainType.EXTERNAL to 7,
            BitcoinCryptoEngine.findMatchingBip84PublicKeyPath(acct.segwitZpub, HdChainType.EXTERNAL, 0, ext7Pub)
        )
        assertEquals(
            HdChainType.CHANGE to 13,
            BitcoinCryptoEngine.findMatchingBip84PublicKeyPath(acct.segwitZpub, HdChainType.EXTERNAL, 0, chg13Pub)
        )

        val validUtxo = BitcoinUtxoInputSpec(
            txid = "11".repeat(32),
            vout = 0,
            valueSats = 100_000L,
            address = acct.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            confirmed = true
        )
        val validOut = BitcoinTxOutputSpec(acct.primarySegwitAddress, 90_000L)

        // 1. Duplicate input outpoint rejected
        assertThrowsIllegalArg("Duplicate input outpoint MUST be rejected") {
            BitcoinCryptoEngine.buildAndSignTransaction(mnemonicA, null, listOf(validUtxo, validUtxo), listOf(validOut))
        }
        // 2. totalOut >= totalIn rejected
        assertThrowsIllegalArg("Zero-fee / negative-fee outputs MUST be rejected") {
            BitcoinCryptoEngine.buildAndSignTransaction(
                mnemonicA, null, listOf(validUtxo), listOf(BitcoinTxOutputSpec(acct.primarySegwitAddress, 100_000L))
            )
        }
        // 3. Value > MAX_BTC_SATS rejected
        assertThrowsIllegalArg("Input valueSats > MAX_BTC_SATS MUST be rejected") {
            BitcoinCryptoEngine.buildAndSignTransaction(
                mnemonicA, null,
                listOf(validUtxo.copy(valueSats = BitcoinCryptoEngine.MAX_BTC_SATS + 1L)),
                listOf(validOut)
            )
        }
        // 4. Negative keyIndex rejected
        assertThrowsIllegalArg("Negative keyIndex MUST be rejected") {
            BitcoinCryptoEngine.buildAndSignTransaction(
                mnemonicA, null, listOf(validUtxo.copy(keyIndex = -1)), listOf(validOut)
            )
        }
        // 5. Malformed non-64-hex txid rejected
        assertThrowsIllegalArg("Malformed txid MUST be rejected") {
            BitcoinCryptoEngine.buildAndSignTransaction(
                mnemonicA, null, listOf(validUtxo.copy(txid = "zz".repeat(32))), listOf(validOut)
            )
        }
        // 6. Derived pubkey / address mismatch rejected (index 1 key cannot sign index 0 UTXO)
        assertThrowsIllegalArg("Key index mismatched against UTXO address MUST be rejected") {
            BitcoinCryptoEngine.buildAndSignTransaction(
                mnemonicA, null, listOf(validUtxo.copy(keyIndex = 1)), listOf(validOut)
            )
        }
    }

    // =========================================================================
    // P2-2, P2-15 & P3-7: MintlayerCryptoEngine Hygiene & Strict HTLC Lock
    // =========================================================================

    @Test
    fun p2_2_p2_15_and_p3_7_mintlayerCryptoEngineHexOwnerKeyIndexAndHtlcLockGuards() {
        // Uppercase 0X stripped once; double prefix 0x0X rejected by normalizeHex64
        assertEquals("ab".repeat(32), NativeMintlayerCryptoEngine.normalizeHex64("0X" + "AB".repeat(32), "txid"))
        assertEquals("0Xabcd", NativeMintlayerCryptoEngine.stripSingleHexPrefix("0x0Xabcd"))
        assertThrowsIllegalArg("Double hex prefix 0x0X MUST be rejected") {
            NativeMintlayerCryptoEngine.normalizeHex64("0x0X" + "ab".repeat(31), "txid")
        }

        // Pubkey-to-owner verification fails closed on address mismatch
        val addrA = testBech32m("mtc", 21, 1)
        val addrB = testBech32m("mtc", 21, 2)
        NativeMintlayerCryptoEngine.verifyDerivedAddressMatchesOwner(addrA, addrA, HdChainType.EXTERNAL, 0)
        assertThrowsIllegalArg("Mismatched derived owner address MUST be rejected") {
            NativeMintlayerCryptoEngine.verifyDerivedAddressMatchesOwner(addrA, addrB, HdChainType.EXTERNAL, 0)
        }

        // HTLC input with null/<=0 lockValue or NONE lock kind MUST fail closed (no 720L fabrication)
        val baseHtlcInput = HtlcSpendInputSpec(
            sourceIdHex = "aa".repeat(32),
            outputIndex = 0,
            amountAtoms = BigInteger("100000000000"),
            secretHashHex = "bb".repeat(32),
            spendAddress = addrA,
            refundAddress = addrB,
            refundTimelockBlocks = null,
            refundLockKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT,
            signerAddress = addrB,
            signerChainType = HdChainType.EXTERNAL,
            signerKeyIndex = 0
        )
        assertThrowsIllegalArg("Null HTLC lockValue MUST fail closed") {
            NativeMintlayerCryptoEngine.estimateHtlcSpendSizeBytes(
                htlcInput = baseHtlcInput,
                extraCoinInputs = emptyList(),
                outputs = listOf(TransferOutputSpec.CoinTransfer(addrB, BigInteger("90000000000")))
            )
        }
        assertThrowsIllegalArg("NONE HTLC lock kind MUST fail closed") {
            NativeMintlayerCryptoEngine.estimateHtlcSpendSizeBytes(
                htlcInput = baseHtlcInput.copy(refundTimelockBlocks = 720L, refundLockKind = SpendableLockEncodingKind.NONE),
                extraCoinInputs = emptyList(),
                outputs = listOf(TransferOutputSpec.CoinTransfer(addrB, BigInteger("90000000000")))
            )
        }

        // Negative keyIndex in transfer signer MUST fail closed before invoking JNI
        assertThrowsIllegalArg("Negative keyIndex MUST be rejected") {
            NativeMintlayerCryptoEngine.buildAndSignTransfer(
                mnemonic = mnemonicA,
                passphrase = null,
                inputs = listOf(
                    SpendableUtxoInputSpec(
                        sourceIdHex = "cc".repeat(32),
                        outputIndex = 0,
                        ownerAddress = addrA,
                        chainType = HdChainType.EXTERNAL,
                        keyIndex = -1,
                        coinAtoms = BigInteger("1000000000000")
                    )
                ),
                outputs = listOf(TransferOutputSpec.CoinTransfer(addrB, BigInteger("500000000000"))),
                inclusionBlockHeight = 750_000L
            )
        }
    }

    // =========================================================================
    // P2-5: BitcoinEsploraClient Validation & Per-Sync Backend Pinning
    // =========================================================================

    @Test
    fun p2_5_bitcoinEsploraClient_validatesUtxoBoundsAndPinsSingleBackendPerSync() = runTest {
        val primaryHits = AtomicInteger(0)
        val fallbackHits = AtomicInteger(0)
        var primaryAvailable = false
        var fallbackUtxoFail = false

        val validTxid = "aa".repeat(32)
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val path = req.url.encodedPath
                if (host == "primary.esplora.test") {
                    primaryHits.incrementAndGet()
                    val code = if (primaryAvailable) 200 else 503
                    val body = if (primaryAvailable) "890000" else "down"
                    return@Interceptor Response.Builder()
                        .request(req).protocol(Protocol.HTTP_1_1).code(code).message("Primary")
                        .body(body.toResponseBody("text/plain".toMediaType())).build()
                }
                fallbackHits.incrementAndGet()
                val (code, body, mime) = when {
                    path.endsWith("/blocks/tip/height") -> Triple(200, "890123", "text/plain")
                    path.endsWith("/utxo") && fallbackUtxoFail -> Triple(500, "err", "text/plain")
                    path.endsWith("/utxo") -> Triple(
                        200,
                        """
                        [
                          {"txid": "$validTxid", "vout": 0, "value": 50000, "status": {"confirmed": true, "block_height": 890000}},
                          {"txid": "not-64-hex", "vout": 1, "value": 10000, "status": {"confirmed": true}},
                          {"txid": "${"bb".repeat(32)}", "vout": -1, "value": 10000, "status": {"confirmed": true}},
                          {"txid": "${"cc".repeat(32)}", "vout": 0, "value": 2100000000000001, "status": {"confirmed": true}},
                          {"txid": "${"dd".repeat(32)}", "vout": 0, "value": 0, "status": {"confirmed": true}}
                        ]
                        """.trimIndent(),
                        "application/json"
                    )
                    else -> Triple(200, "{}", "application/json")
                }
                Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(code).message("Fallback")
                    .body(body.toResponseBody(mime.toMediaType())).build()
            })
            .build()

        val client = BitcoinEsploraClient(
            baseUrl = "https://primary.esplora.test/api",
            fallbackBaseUrl = "https://fallback.esplora.test/api",
            httpClient = mockHttp
        )

        // Primary is down during session start -> pins fallback exclusively
        val pinned = client.beginPinnedSyncSession() as BitcoinEsploraClient
        assertEquals("https://fallback.esplora.test/api", pinned.pinnedBackendBaseUrl)
        val primaryHitsBeforeSync = primaryHits.get()

        // Valid UTXO accepted; malformed txid, negative vout, 0 sats, and >21M BTC UTXOs are all rejected
        val utxos = pinned.fetchAddressUtxos("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu")
        assertEquals(1, utxos.size)
        assertEquals(validTxid, utxos.single().txid)
        assertEquals(50_000L, utxos.single().valueSats)

        // Even if primary recovers AND fallback fails mid-sync, pinned session NEVER split-brains back to primary!
        primaryAvailable = true
        fallbackUtxoFail = true
        val failedMidSync = pinned.fetchAddressUtxosResult("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu")
        assertTrue(failedMidSync.isFailure)
        assertEquals("Pinned sync session must never switch backends mid-sync", primaryHitsBeforeSync, primaryHits.get())
    }

    // =========================================================================
    // P2-5, P2-12, P3-3, P3-6: BTC Fee Caps, HTLC Constants, >100 HD Discovery, Cache Flag
    // =========================================================================

    @Test
    fun p2_5_p2_12_p3_3_p3_6_btcFeeCapsHtlcConstantsHdDiscoveryPast100AndCachedFeeFlag() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val acct = BitcoinCryptoEngine.deriveMainnetAccounts(mnemonicA, null)

        // 1. P2-12 canonical shared HTLC constants & estimator
        assertEquals(180, BitcoinWalletSyncAndTxEngine.HTLC_CLAIM_ESTIMATED_VBYTES)
        assertEquals(170, BitcoinWalletSyncAndTxEngine.HTLC_REFUND_ESTIMATED_VBYTES)
        assertEquals(250L, BitcoinWalletSyncAndTxEngine.HTLC_MIN_FEE_SATS)
        assertEquals(250L, BitcoinWalletSyncAndTxEngine.estimateHtlcSpendFeeSats(isRefund = false, feeRateSatPerVb = 1.0))
        assertEquals(1_800L, BitcoinWalletSyncAndTxEngine.estimateHtlcSpendFeeSats(isRefund = false, feeRateSatPerVb = 10.0))
        assertEquals(1_700L, BitcoinWalletSyncAndTxEngine.estimateHtlcSpendFeeSats(isRefund = true, feeRateSatPerVb = 10))

        // 2. P2-5 BTC fee caps (25% ratio cap, 10% warning, and 1,000,000 sat absolute ceiling)
        val recipient = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            acct.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 5
        )
        val hugeUtxo = BitcoinUtxoInputSpec(
            txid = "55".repeat(32),
            vout = 0,
            valueSats = 50_000_000L,
            address = acct.primarySegwitAddress,
            addressType = BitcoinAddressType.NATIVE_SEGWIT_BIP84,
            chainType = HdChainType.EXTERNAL,
            keyIndex = 0,
            confirmed = true
        )
        val btcSnap = BitcoinWalletSnapshot(
            primarySegwitAddress = acct.primarySegwitAddress,
            primaryNestedSegwitAddress = acct.primaryNestedSegwitAddress,
            primarySegwitPubKeyHex = acct.primarySegwitPubKeyHex,
            nextUnusedSegwitReceiveAddress = acct.primarySegwitAddress,
            nextUnusedSegwitReceiveIndex = 0,
            nextUnusedNestedSegwitReceiveAddress = acct.primaryNestedSegwitAddress,
            nextUnusedNestedSegwitReceiveIndex = 0,
            nextUnusedSegwitChangeAddress = acct.primarySegwitAddress,
            nextUnusedSegwitChangeIndex = 0,
            confirmedSats = hugeUtxo.valueSats,
            unconfirmedDeltaSats = 0L,
            chainTipHeight = 890_000L,
            btcSpotPriceUsd = 95_000.0,
            recommendedFees = BitcoinFeeRecommendations(20, 12, 8, 4, 1, isLiveEstimate = true),
            derivedAddresses = emptyList(),
            spendableUtxos = listOf(hugeUtxo),
            transactions = emptyList()
        )
        val txEngine = BitcoinWalletSyncAndTxEngine()

        // 9,000 sat/vB * ~141 vB = ~1,269,000 sats > MAX_ABSOLUTE_BTC_FEE_SATS (1,000,000) -> blocked without override
        val blockedAbsolute = txEngine.prepareBtcSend(btcSnap, recipient, 10_000_000L, feeRateSatPerVb = 9_000)
        assertTrue("Fee > 1,000,000 sats must fail closed without override", blockedAbsolute.isFailure)

        // 50 sat/vB * ~141 vB = ~7,050 sats on a 10,000 sat send (> 25% ratio) -> blocked without override, allowed with override + warning
        val blockedRatio = txEngine.prepareBtcSend(btcSnap, recipient, 10_000L, feeRateSatPerVb = 50)
        assertTrue("Fee > 25% of send amount must fail closed without override", blockedRatio.isFailure)
        val overridePlan = txEngine.prepareBtcSend(btcSnap, recipient, 10_000L, feeRateSatPerVb = 50, allowHighFeeOverride = true).getOrThrow()
        assertNotNull("Overridden high-fee plan must surface highFeeWarning", overridePlan.highFeeWarning)

        // 3. P3-3 HD discovery cap lifted past 100 (default 1,000): discover used BIP-84 index 105!
        assertEquals(1_000, BitcoinWalletSyncAndTxEngine.DEFAULT_MAX_INDICES_PER_BRANCH)
        val usedIndices = setOf(0, 15, 30, 45, 60, 75, 90, 105)
        val usedAddresses = usedIndices.map { idx ->
            BitcoinCryptoEngine.deriveAddressFromAccountXpub(
                acct.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, idx
            )
        }.toSet()
        val index105Addr = BitcoinCryptoEngine.deriveAddressFromAccountXpub(
            acct.segwitZpub, BitcoinAddressType.NATIVE_SEGWIT_BIP84, HdChainType.EXTERNAL, 105
        )
        val discoveryPort = object : BitcoinEsploraPort {
            override suspend fun fetchAddressStats(address: String): EsploraAddressStats {
                return if (address in usedAddresses) {
                    EsploraAddressStats(
                        address = address,
                        confirmedFundedSats = if (address == index105Addr) 77_777L else 10_000L,
                        confirmedSpentSats = if (address == index105Addr) 0L else 10_000L,
                        confirmedTxCount = 1
                    )
                } else {
                    EsploraAddressStats(address = address)
                }
            }
            override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> =
                if (address == index105Addr) listOf(EsploraUtxoItem("66".repeat(32), 0, 77_777L, true, 890_000L)) else emptyList()
            override suspend fun fetchAddressTxsJson(address: String): JSONArray = JSONArray()
            override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = BitcoinFeeRecommendations()
            override suspend fun fetchChainTipHeight(): Long = 890_000L
            override suspend fun fetchBtcSpotPriceUsd(): Double = 95_000.0
            override suspend fun broadcastRawTx(rawTxHex: String): Result<String> = Result.success("77".repeat(32))
        }
        val profile = NonCustodialVaultProfile(
            walletName = "Deep Discovery",
            primaryReceiveAddress = testBech32m("mtc", 21, 1),
            accountPubKeyHex = "02".repeat(33),
            wordCount = 12,
            hasPassphrase = false,
            createdAtMs = 1_700_000_000_000L,
            btcSegwitZpub = acct.segwitZpub,
            btcNestedSegwitYpub = acct.nestedSegwitYpub,
            primaryBtcSegwitAddress = acct.primarySegwitAddress,
            primaryBtcNestedSegwitAddress = acct.primaryNestedSegwitAddress,
            primaryBtcSegwitPubKeyHex = acct.primarySegwitPubKeyHex
        )
        val synced = BitcoinWalletSyncAndTxEngine(esplora = discoveryPort).syncBitcoinWallet(profile)
        assertEquals("Must discover index 105 past old 100 hard cap", 106, synced.nextUnusedSegwitReceiveIndex)
        assertEquals(77_777L, synced.confirmedSats)

        // 4. P3-6 NonCustodialSnapshotCacheStore marks cached BTC fee estimates as isLiveEstimate = false
        NonCustodialSnapshotCacheStore.clearAllWalletCaches(ctx)
        NonCustodialSnapshotCacheStore.saveBtcSnapshot(ctx, "acct_p3_6", btcSnap)
        val loadedBtc = NonCustodialSnapshotCacheStore.loadBtcSnapshot(ctx, "acct_p3_6")
        assertNotNull(loadedBtc)
        assertFalse("Cached BTC snapshot MUST mark recommendedFees.isLiveEstimate = false", loadedBtc!!.recommendedFees.isLiveEstimate)
    }

    // =========================================================================
    // P2-15: MintlayerHtlcSwapEngine Fail-Closed Null Timelock, Token ID, HASH160 & Labels
    // =========================================================================

    @Test
    fun p2_15_htlcEngine_failsClosedOnNullTimelockValidatesTokenIdPreimageHash160AndLabels() = runTest {
        val ownAddr = testBech32m("mtc", 21, 10)
        val peerAddr = testBech32m("mtc", 21, 20)
        val changeAddr = testBech32m("mtc", 21, 100)
        val validTokenId = testBech32m("mmltk", 32, 42)
        val pair = MintlayerHtlcSwapEngine.generateSwapSecretPair()

        val snap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = ownAddr,
            nextUnusedReceiveAddress = ownAddr,
            nextUnusedReceiveIndex = 0,
            nextUnusedChangeAddress = changeAddr,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 760_000L,
            spendableMlAtoms = BigInteger("50000000000000"),
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(ownAddr, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("50000000000000"))),
            spendableUtxos = listOf(
                SpendableUtxoInputSpec(sourceIdHex = "11".repeat(32), outputIndex = 0, ownerAddress = ownAddr, chainType = HdChainType.EXTERNAL, keyIndex = 0, coinAtoms = BigInteger("50000000000000")),
                SpendableUtxoInputSpec(sourceIdHex = "22".repeat(32), outputIndex = 0, ownerAddress = ownAddr, chainType = HdChainType.EXTERNAL, keyIndex = 0, tokenId = validTokenId, tokenAtoms = BigInteger("100000000"))
            ),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val engine = MintlayerHtlcSwapEngine(cryptoEngine = fakeCryptoEngine(), apiClient = null)

        // 1. Null refundTimelockBlocks MUST fail closed (never fabricate 720L)
        val nullTimelockPos = WalletHtlcPosition(
            sourceTxId = "33".repeat(32),
            outputIndex = 0,
            amountAtoms = BigInteger("10000000000000"),
            assetSymbol = "ML",
            secretHashHex = pair.sha256HashHex,
            spendAddress = ownAddr,
            refundAddress = ownAddr,
            refundTimelockBlocks = null,
            refundLockKind = SpendableLockEncodingKind.FOR_BLOCK_COUNT
        )
        assertTrue(engine.prepareRefundHtlc(snap, nullTimelockPos, ownAddr, BigInteger("100000000000")).isFailure)
        assertTrue(engine.prepareClaimHtlc(snap, nullTimelockPos, pair.secretPreimageHex, ownAddr, BigInteger("100000000000")).isFailure)

        // 2. Lock kind formatting distinguishes ForBlockCount, UntilHeight, ForSeconds, UntilTime, and missing
        assertTrue(MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(SpendableLockEncodingKind.FOR_BLOCK_COUNT, 720L).contains("720 blocks"))
        assertTrue(MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(SpendableLockEncodingKind.UNTIL_HEIGHT, 800_000L).contains("Until block #800,000"))
        assertTrue(MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(SpendableLockEncodingKind.FOR_SECONDS, 7_200L).contains("7,200 seconds"))
        assertTrue(MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(SpendableLockEncodingKind.UNTIL_TIME, 1_800_000_000L).contains("UTC"))
        assertTrue(MintlayerHtlcSwapEngine.formatHtlcTimelockLabel(SpendableLockEncodingKind.FOR_BLOCK_COUNT, null).contains("Missing"))

        // 3. prepareInitiateHtlc validates mmltk1 Bech32m tokenId & verifies preimage matches secretHash
        val badTokenInit = engine.prepareInitiateHtlc(
            snapshot = snap,
            amountAtoms = BigInteger("1000000"),
            tokenId = "mtc1invalidtoken",
            assetSymbol = "BAD",
            decimals = 6,
            secretHashHex = pair.sha256HashHex,
            spendAddress = peerAddr,
            refundAddress = ownAddr,
            refundTimelockBlocks = 1440L,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Invalid mmltk1 tokenId MUST be rejected", badTokenInit.isFailure)

        val mismatchedPreimageInit = engine.prepareInitiateHtlc(
            snapshot = snap,
            amountAtoms = BigInteger("1000000000000"),
            secretHashHex = pair.sha256HashHex,
            spendAddress = peerAddr,
            refundAddress = ownAddr,
            refundTimelockBlocks = 1440L,
            generatedSecretPreimageHex = "00".repeat(32),
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Mismatched preimage vs secretHash MUST be rejected", mismatchedPreimageInit.isFailure)

        val validTokenInit = engine.prepareInitiateHtlc(
            snapshot = snap,
            amountAtoms = BigInteger("50000000"),
            tokenId = validTokenId,
            assetSymbol = "GOLD",
            decimals = 8,
            secretHashHex = pair.sha256HashHex,
            spendAddress = peerAddr,
            refundAddress = ownAddr,
            refundTimelockBlocks = 1440L,
            generatedSecretPreimageHex = pair.secretPreimageHex,
            feeRateOverrideAtomsPerKb = BigInteger("100000000000")
        )
        assertTrue("Valid mmltk1 HTLC initiate should succeed: ${validTokenInit.exceptionOrNull()}", validTokenInit.isSuccess)

        // 4. preimageMatchesSecretHash supports both 64-hex SHA-256 and 40-hex HASH160
        val preimageBytes = NativeMintlayerCryptoEngine.hexToBytes(pair.secretPreimageHex)
        val hash160 = MintlayerHtlcSwapEngine.hash160Hex(preimageBytes)
        assertEquals(40, hash160.length)
        assertTrue(MintlayerHtlcSwapEngine.preimageMatchesSecretHash(preimageBytes, pair.sha256HashHex))
        assertTrue(MintlayerHtlcSwapEngine.preimageMatchesSecretHash(preimageBytes, hash160))
        assertFalse(MintlayerHtlcSwapEngine.preimageMatchesSecretHash(ByteArray(32), hash160))
    }

    // =========================================================================
    // P3-7: BIP-39 NFKD + \u3000, Biometric No-Weak, Token No-ML-Change Retry, PoolOps Guards & Cert Validity
    // =========================================================================

    @Test
    fun p3_7_bip39NfkdBiometricNoWeakTokenNoChangeRetryAndPoolOpsHardening() = runTest {
        // 1. BIP-39 NFKD + full-width ideographic space \u3000
        val fullWidthPhrase = "ａｂａｎｄｏｎ\u3000abandon\u3000abandon\u3000abandon\u3000abandon\u3000abandon\u3000abandon\u3000abandon\u3000abandon\u3000abandon\u3000abandon\u3000ａｂｏｕｔ"
        assertEquals(mnemonicA, Bip39MnemonicEngine.normalizePhrase(fullWidthPhrase))
        assertTrue(Bip39MnemonicEngine.validateMnemonic(fullWidthPhrase).isValid)

        // 2. BiometricAuthHelper never selects BIOMETRIC_WEAK on API 24-29
        val api28Strong = BiometricAuthHelper.allowedAuthenticators(sdkInt = 28, strongBiometricAvailable = true)
        assertEquals(BiometricManager.Authenticators.BIOMETRIC_STRONG, api28Strong)
        assertTrue((api28Strong and BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.Authenticators.BIOMETRIC_WEAK)

        val api28CredOnly = BiometricAuthHelper.allowedAuthenticators(sdkInt = 28, strongBiometricAvailable = false)
        assertEquals(BiometricManager.Authenticators.DEVICE_CREDENTIAL, api28CredOnly)
        assertEquals(0, api28CredOnly and BiometricManager.Authenticators.BIOMETRIC_WEAK)

        val api34Both = BiometricAuthHelper.allowedAuthenticators(sdkInt = 34, strongBiometricAvailable = true)
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            api34Both
        )

        // 3. MintlayerTransactionBuilder.prepareTokenOrNftPlan retries cleanly without ML change output
        val ownAddr = testBech32m("mtc", 21, 5)
        val recipient = testBech32m("mtc", 21, 6)
        val changeAddr = testBech32m("mtc", 21, 7)
        val tokenId = testBech32m("mmltk", 32, 8)
        val sizeSensitiveCrypto = object : MintlayerCryptoEngine by fakeCryptoEngine() {
            override fun estimateTransferSizeBytes(
                inputs: List<SpendableUtxoInputSpec>,
                outputs: List<TransferOutputSpec>
            ): Long {
                val hasMlChange = outputs.any { it is TransferOutputSpec.CoinTransfer }
                return if (hasMlChange) 1_100L else 900L
            }
        }
        val tokenSnap = NonCustodialWalletSnapshot(
            primaryReceiveAddress = ownAddr,
            nextUnusedReceiveAddress = ownAddr,
            nextUnusedReceiveIndex = 0,
            nextUnusedChangeAddress = changeAddr,
            nextUnusedChangeIndex = 0,
            chainTipHeight = 760_000L,
            spendableMlAtoms = BigInteger("105000000000"), // 1.05 ML: covers 900B (1.00 ML min-1KB fee) but NOT 1,100B (1.10 ML)!
            stakedMlAtoms = BigInteger.ZERO,
            unbondingLockedMlAtoms = BigInteger.ZERO,
            dexLockedMlAtoms = BigInteger.ZERO,
            derivedAddresses = listOf(DerivedHdAddressState(ownAddr, HdChainType.EXTERNAL, 0, liquidAtoms = BigInteger("105000000000"))),
            spendableUtxos = listOf(
                SpendableUtxoInputSpec(sourceIdHex = "a1".repeat(32), outputIndex = 0, ownerAddress = ownAddr, chainType = HdChainType.EXTERNAL, keyIndex = 0, coinAtoms = BigInteger("105000000000")),
                SpendableUtxoInputSpec(sourceIdHex = "b2".repeat(32), outputIndex = 0, ownerAddress = ownAddr, chainType = HdChainType.EXTERNAL, keyIndex = 0, tokenId = tokenId, tokenAtoms = BigInteger("500"))
            ),
            delegations = emptyList(),
            dexLockedOrders = emptyList(),
            tokenHoldings = emptyList(),
            mergedTransactionIds = emptyList()
        )
        val txBuilder = MintlayerTransactionBuilder(cryptoEngine = sizeSensitiveCrypto, apiClient = null)
        val tokenPlan = txBuilder.prepareSendPlan(
            snapshot = tokenSnap,
            recipientAddress = recipient,
            assetRequest = SendAssetRequest.Mls01TokenOrNft(tokenId, "GOLD", 8, BigInteger("500")),
            feeRateOverrideAtomsPerKb = BigInteger("100000000000") // 1.0 ML / KB
        ).getOrThrow()
        assertEquals(BigInteger.ZERO, tokenPlan.mlChangeAtoms)
        assertEquals(BigInteger("105000000000"), tokenPlan.feeAtoms)
        assertEquals(900L, tokenPlan.estimatedSizeBytes)
        assertTrue("No ML change output should be emitted on exact-fee token retry", tokenPlan.outputs.none { it is TransferOutputSpec.CoinTransfer })

        // 4. PoolOpsTransportGuard userInfo rejection & exact IPv6 ULA prefix checks
        assertFalse(PoolOpsTransportGuard.validateBaseUrl("https://user:pass@192.168.1.50:3001").isValid)
        assertFalse(PoolOpsTransportGuard.validateBaseUrl("https://@192.168.1.50:3001").isValid)
        assertTrue(
            PoolOpsTransportGuard.validateColdDecommissionCallbackUrl(
                "https://user:pass@192.168.1.50:3001/api/cb",
                PoolOpsPairingConfig(
                    nodeId = "staker-1",
                    label = "Staker",
                    baseUrl = "https://192.168.1.50:3001",
                    certFingerprintSha256 = "ab".repeat(32)
                )
            ).isFailure
        )
        assertTrue(
            PoolOpsColdDecommissionUriParser.parse(
                "mintlayeraio://sign-cold-decommission?v=1&pool_id=${testBech32m("mpool", 32, 3)}" +
                    "&unsigned_hex=0102030405060708090a0b0c&callback_url=https%3A%2F%2Fuser%3Apass%40192.168.1.50%3A3001%2Fcb"
            ).isFailure
        )
        assertTrue("fc00::1 is RFC4193 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fc00::1"))
        assertTrue("fd12:3456::1 is RFC4193 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fd12:3456::1"))
        assertTrue("0::0001 is IPv6 loopback", PoolOpsTransportGuard.isPrivateOrTailscaleHost("0::0001"))
        assertFalse("fc1::1 (= 0fc1::1) is NOT RFC4193 fc00::/7 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fc1::1"))
        assertFalse("fd1::1 (= 0fd1::1) is NOT RFC4193 fc00::/7 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fd1::1"))
        assertFalse("1:: (= 0001::) is NOT IPv6 loopback", PoolOpsTransportGuard.isPrivateOrTailscaleHost("1::"))
        assertFalse("2001:db8::1 is not private/ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("2001:db8::1"))

        // 5. PoolOpsCompanionClient pinned TrustManager invokes leaf.checkValidity() even when SHA-256 pin matches
        val expiredDer = "expired-pinned-leaf-cert".toByteArray(Charsets.UTF_8)
        val matchingPin = PoolOpsCompanionClient.sha256Hex(expiredDer)
        val expiredCert = object : X509Certificate() {
            override fun getEncoded(): ByteArray = expiredDer.copyOf()
            override fun checkValidity() = throw CertificateExpiredException("Leaf certificate expired")
            override fun checkValidity(date: Date?) = throw CertificateExpiredException("Leaf certificate expired")
            override fun verify(key: PublicKey?) = Unit
            override fun verify(key: PublicKey?, sigProvider: String?) = Unit
            override fun toString(): String = "ExpiredLeafCert"
            override fun getPublicKey(): PublicKey = throw UnsupportedOperationException()
            override fun hasUnsupportedCriticalExtension(): Boolean = false
            override fun getCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
            override fun getNonCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
            override fun getExtensionValue(oid: String?): ByteArray? = null
            override fun getVersion(): Int = 3
            override fun getSerialNumber(): BigInteger = BigInteger.ONE
            @Suppress("OVERRIDE_DEPRECATION")
            override fun getIssuerDN(): Principal = Principal { "CN=PoolOps" }
            @Suppress("OVERRIDE_DEPRECATION")
            override fun getSubjectDN(): Principal = Principal { "CN=PoolOps" }
            override fun getNotBefore(): Date = Date(0)
            override fun getNotAfter(): Date = Date(1)
            override fun getTBSCertificate(): ByteArray = expiredDer.copyOf()
            override fun getSignature(): ByteArray = ByteArray(0)
            override fun getSigAlgName(): String = "SHA256withECDSA"
            override fun getSigAlgOID(): String = "1.2.840.10045.4.3.2"
            override fun getSigAlgParams(): ByteArray? = null
            override fun getIssuerUniqueID(): BooleanArray? = null
            override fun getSubjectUniqueID(): BooleanArray? = null
            override fun getKeyUsage(): BooleanArray? = null
            override fun getBasicConstraints(): Int = -1
        }
        val tm = PoolOpsCompanionClient.createPinnedTrustManager(matchingPin)
        try {
            tm.checkServerTrusted(arrayOf(expiredCert), "ECDHE_ECDSA")
            fail("Expired leaf certificate MUST be rejected by checkValidity() even when SHA-256 pin matches")
        } catch (_: CertificateExpiredException) {
            // Expected
        }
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
