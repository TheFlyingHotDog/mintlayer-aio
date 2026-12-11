package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.poolops.PoolOpsColdDecommissionUriParser
import com.example.poolops.PoolOpsCompanionClient
import com.example.poolops.PoolOpsLanDiscovery
import com.example.poolops.PoolOpsPairingConfig
import com.example.poolops.PoolOpsPairingUriParser
import com.example.poolops.PoolOpsServerRejectedException
import com.example.poolops.PoolOpsTransportGuard
import com.example.poolops.PoolOpsVaultStore
import com.example.ui.components.buildHardenedTokenIconOkHttpClient
import com.example.ui.components.isSafePublicHttpsImageUrl
import com.example.util.SharedNetworkPool
import com.example.wallet.NativeMintlayerCryptoEngine
import java.io.File
import java.math.BigInteger
import java.net.UnknownHostException
import java.security.Principal
import java.security.PublicKey
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.test.runTest
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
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

/**
 * Wave 1 Mainnet-Readiness Security Regression Suite covering:
 *  - AIO P0-1: Cold Decommission destination hijack defense (vault-anchored owned addresses)
 *  - AIO P1-2: Strict single-pool PTX invariants, fee-drain cap, ForBlockCount ceiling,
 *              piggybacked account input rejection, multi-pool pool_info & HTLC secret rejection,
 *              single-use broadcastNonce URI/header/JSON contract
 *  - AIO P1-11: PoolOps HTTPS-only + SHA-256 leaf pin + leaf.checkValidity() + bootstrap token
 *               exchange + UDP discovery hardening + PoolOpsVaultStore v3 AAD binding + IPv6 ULA fix
 *  - AIO P1-6: Global cleartext ban (SharedNetworkPool TLS-only defaults, Coil SSRF-hardened client,
 *              network_security_config.xml cleartextTrafficPermitted="false", BROWSABLE removal)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Wave1ColdDecommAndCompanionTest {

    private val validPoolId = "mpool1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq5z7q6l"
    private val secondPoolId = "mpool1zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz4a8b9c"
    private val coldVaultPrimary = "mtc1qyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpq000001"
    private val coldVaultHdChange = "mtc1qyqszqgpqyqszqgpqyqszqgpqyqszqgpqyqszqgpq000002"
    private val attackerDest = "mtc1qx9x9x9x9x9x9x9x9x9x9x9x9x9x9x9x9x9x9x9x9x9x999"

    private fun buildPtxJson(
        stakerBalanceAtoms: String = "4000000000000000", // 40,000 ML
        outputAtoms: String = "3999999900000000", // 39,999.999 ML (0.001 ML fee)
        outputDest: String = coldVaultPrimary,
        lockObj: JSONObject = JSONObject().put("ForBlockCount", 7200),
        destinations: JSONArray = JSONArray().put(coldVaultPrimary),
        htlcSecrets: JSONArray = JSONArray().put(JSONObject.NULL),
        inputUtxos: JSONArray = JSONArray().put(JSONObject().put("CreateStakePool", JSONArray())),
        poolInfo: JSONObject = JSONObject().put(
            validPoolId,
            JSONObject().put("staker_balance", JSONObject().put("atoms", stakerBalanceAtoms))
        ),
        txInputs: JSONArray? = JSONArray().put(JSONObject().put("Utxo", JSONObject().put("index", 0))),
        outputs: JSONArray? = null
    ): JSONObject {
        val resolvedOutputs = outputs ?: JSONArray().put(
            JSONObject().put(
                "LockThenTransfer",
                JSONArray()
                    .put(JSONObject().put("Coin", JSONObject().put("atoms", outputAtoms)))
                    .put(outputDest)
                    .put(lockObj)
            )
        )
        val txV1 = JSONObject().put("outputs", resolvedOutputs)
        if (txInputs != null) {
            txV1.put("inputs", txInputs)
        }
        return JSONObject().put(
            "V1",
            JSONObject()
                .put("destinations", destinations)
                .put("htlc_secrets", htlcSecrets)
                .put("input_utxos", inputUtxos)
                .put("additional_info", JSONObject().put("pool_info", poolInfo))
                .put("tx", JSONObject().put("V1", txV1))
        )
    }

    private fun assertThrowsIllegalArg(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    // -------------------------------------------------------------------------
    // P0-1 & P1-2: Cold Decommission Vault Anchoring & Strict PTX Invariants
    // -------------------------------------------------------------------------

    @Test
    fun p0_1_coldDecommission_anchorsOutputsStrictlyToOwnedColdVaultAddresses() {
        val ownedVaultSet = setOf(coldVaultPrimary, coldVaultHdChange)

        // Valid payout to Cold Vault primary or derived HD change address succeeds
        val okPrimary = NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
            topJson = buildPtxJson(outputDest = coldVaultPrimary),
            expectedPoolId = validPoolId,
            expectedDestinationAddresses = ownedVaultSet
        )
        assertEquals(coldVaultPrimary, okPrimary.outputs.single().destinationAddress)
        assertEquals(BigInteger("100000000"), okPrimary.impliedFeeAtoms)

        val okHdDerived = NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
            topJson = buildPtxJson(outputDest = coldVaultHdChange),
            expectedPoolId = validPoolId,
            expectedDestinationAddresses = ownedVaultSet
        )
        assertEquals(coldVaultHdChange, okHdDerived.outputs.single().destinationAddress)

        // Attacker destination MUST be rejected even when not passed as expectedDestinationAddress
        assertThrowsIllegalArg("Attacker output destination must be rejected against owned Cold Vault set") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(outputDest = attackerDest),
                expectedPoolId = validPoolId,
                expectedDestinationAddresses = ownedVaultSet
            )
        }
    }

    @Test
    fun p1_2_coldDecommission_blocksFeeDrainZeroFeeAndNegativeFee() {
        // 1-atom output burning 39,999.99999999999 ML as fee MUST be rejected
        assertThrowsIllegalArg("1-atom fee-drain transaction must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(
                    stakerBalanceAtoms = "4000000000000000",
                    outputAtoms = "1"
                ),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }

        // Fee exceeding 10 ML cap (10.00000000001 ML) MUST be rejected
        val overCapOut = BigInteger("4000000000000000")
            .subtract(NativeMintlayerCryptoEngine.MAX_COLD_DECOMMISSION_FEE_ATOMS)
            .subtract(BigInteger.ONE)
        assertThrowsIllegalArg("Fee above 10 ML cap must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(outputAtoms = overCapOut.toString()),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }

        // Exact 10 ML boundary succeeds
        val exactCapOut = BigInteger("4000000000000000")
            .subtract(NativeMintlayerCryptoEngine.MAX_COLD_DECOMMISSION_FEE_ATOMS)
        val okCap = NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
            topJson = buildPtxJson(outputAtoms = exactCapOut.toString()),
            expectedPoolId = validPoolId,
            expectedDestinationAddress = coldVaultPrimary
        )
        assertEquals(NativeMintlayerCryptoEngine.MAX_COLD_DECOMMISSION_FEE_ATOMS, okCap.impliedFeeAtoms)

        // Zero fee (output == staker_balance) and negative fee (output > staker_balance) MUST be rejected
        assertThrowsIllegalArg("Zero implied fee must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(outputAtoms = "4000000000000000"),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }
        assertThrowsIllegalArg("Negative implied fee must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(outputAtoms = "4000000000000001"),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }
    }

    @Test
    fun p1_2_coldDecommission_blocksExcessiveOrNonBlockCountTimelocks() {
        // Exact upper bound (14,400 blocks = 2 * 7,200) succeeds
        val okBound = NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
            topJson = buildPtxJson(lockObj = JSONObject().put("ForBlockCount", 14_400)),
            expectedPoolId = validPoolId,
            expectedDestinationAddress = coldVaultPrimary
        )
        assertEquals(14_400L, okBound.outputs.single().lockBlockCount)

        // Over upper bound (14,401 / century-long lock) MUST fail
        for (badLock in listOf(
            JSONObject().put("ForBlockCount", 14_401),
            JSONObject().put("ForBlockCount", 10_000_000),
            JSONObject().put("ForBlockCount", 0),
            JSONObject().put("UntilHeight", 999_999_999),
            JSONObject().put("UntilTime", 4_102_444_800L),
            JSONObject().put("ForSeconds", 31_536_000L)
        )) {
            assertThrowsIllegalArg("Dangerous timelock $badLock must be rejected") {
                NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                    topJson = buildPtxJson(lockObj = badLock),
                    expectedPoolId = validPoolId,
                    expectedDestinationAddress = coldVaultPrimary
                )
            }
        }
    }

    @Test
    fun p1_2_coldDecommission_blocksPiggybackedAccountInputsMultiPoolHtlcSecretsAndTokens() {
        // 1) Multi-input / piggybacked null input_utxos (Account input) MUST be rejected
        assertThrowsIllegalArg("2-input tx with null Account input_utxos must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(
                    destinations = JSONArray().put(coldVaultPrimary).put(coldVaultPrimary),
                    htlcSecrets = JSONArray().put(JSONObject.NULL).put(JSONObject.NULL),
                    inputUtxos = JSONArray().put(JSONObject().put("CreateStakePool", JSONArray())).put(JSONObject.NULL),
                    txInputs = JSONArray()
                        .put(JSONObject().put("Utxo", JSONObject().put("index", 0)))
                        .put(JSONObject().put("Account", JSONObject().put("WithdrawFromDelegation", JSONObject())))
                ),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }

        // 2) Single AccountCommand in tx.inputs MUST be rejected
        assertThrowsIllegalArg("AccountCommand tx input must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(
                    txInputs = JSONArray().put(JSONObject().put("AccountCommand", JSONObject().put("MintTokens", JSONObject())))
                ),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }

        // 3) Multi-pool pool_info spoofing MUST be rejected
        val multiPoolInfo = JSONObject()
            .put(validPoolId, JSONObject().put("staker_balance", JSONObject().put("atoms", "4000000000000000")))
            .put(secondPoolId, JSONObject().put("staker_balance", JSONObject().put("atoms", "4000000000000000")))
        assertThrowsIllegalArg("Multi-pool pool_info must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(poolInfo = multiPoolInfo),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }

        // 4) Non-null htlc_secrets MUST be rejected
        assertThrowsIllegalArg("Non-null htlc_secrets must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(htlcSecrets = JSONArray().put("11".repeat(32))),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }

        // 5) TokenV1 LockThenTransfer output MUST be rejected (Coin-only)
        val tokenOutput = JSONArray().put(
            JSONObject().put(
                "LockThenTransfer",
                JSONArray()
                    .put(JSONObject().put("TokenV1", JSONArray().put("mmltk1token").put(JSONObject().put("atoms", "100"))))
                    .put(coldVaultPrimary)
                    .put(JSONObject().put("ForBlockCount", 7200))
            )
        )
        assertThrowsIllegalArg("TokenV1 LockThenTransfer output must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(outputs = tokenOutput),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }

        // 6) Multiple outputs MUST be rejected even if both target Cold Vault
        val twoSafeOutputs = JSONArray()
            .put(
                JSONObject().put(
                    "LockThenTransfer",
                    JSONArray()
                        .put(JSONObject().put("Coin", JSONObject().put("atoms", "2000000000000000")))
                        .put(coldVaultPrimary)
                        .put(JSONObject().put("ForBlockCount", 7200))
                )
            )
            .put(
                JSONObject().put(
                    "LockThenTransfer",
                    JSONArray()
                        .put(JSONObject().put("Coin", JSONObject().put("atoms", "1999999900000000")))
                        .put(coldVaultPrimary)
                        .put(JSONObject().put("ForBlockCount", 7200))
                )
            )
        assertThrowsIllegalArg("Multi-output decommission must be rejected") {
            NativeMintlayerCryptoEngine.validateDecodedColdDecommissionJson(
                topJson = buildPtxJson(outputs = twoSafeOutputs),
                expectedPoolId = validPoolId,
                expectedDestinationAddress = coldVaultPrimary
            )
        }
    }

    @Test
    fun crossAppContract_coldDecommissionBroadcastForwardsNonceHeaderAndJsonAndFailsClosedOn403() = runTest {
        val nonce = "9f".repeat(32)
        val uri = "mintlayeraio://sign-cold-decommission?v=1&pool_id=$validPoolId&output_address=$coldVaultPrimary" +
            "&unsigned_hex=0102030405060708090a0b0c0d0e0f10&nonce=$nonce" +
            "&callback_url=https%3A%2F%2Fstaker.tail1234.ts.net%3A3001%2Fapi%2Fpoolops%2Fv1%2Fcold-decommission%2Fbroadcast"
        val parsed = PoolOpsColdDecommissionUriParser.parse(uri).getOrThrow()
        assertEquals(nonce, parsed.broadcastNonce)
        assertFalse("toString must redact broadcastNonce", parsed.toString().contains(nonce))

        // Invalid non-hex nonce must be rejected
        assertTrue(
            PoolOpsColdDecommissionUriParser.parse(
                "mintlayeraio://sign-cold-decommission?v=1&pool_id=$validPoolId&unsigned_hex=0102030405060708090a0b0c&nonce=not-hex!!"
            ).isFailure
        )

        val capturedBody = AtomicReference("")
        val capturedNonceHeader = AtomicReference("")
        val capturedAuthHeader = AtomicReference("")
        val statusCode = AtomicReference(200)
        val respJson = AtomicReference("""{"ok":true,"tx_id":"${"aa".repeat(32)}"}""")

        val mockOkHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedNonceHeader.set(req.header(PoolOpsCompanionClient.DECOMMISSION_NONCE_HEADER).orEmpty())
                capturedAuthHeader.set(req.header("Authorization").orEmpty())
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBody.set(buf.readUtf8())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(statusCode.get())
                    .message("Mock")
                    .body(respJson.get().toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = PoolOpsCompanionClient(restClient = mockOkHttp, sseClient = mockOkHttp)
        val cfg = PoolOpsPairingConfig(
            nodeId = "desktop-1",
            label = "Home Staker",
            baseUrl = "https://staker.tail1234.ts.net:3001",
            certFingerprintSha256 = "b".repeat(64)
        )
        val res = client.broadcastSignedColdDecommission(
            config = cfg,
            bearerToken = "mlpo_live_tok123",
            signedTxHex = "0102030405060708090a0b0c0d0e0f10",
            callbackUrlOverride = parsed.callbackUrl,
            expectedPoolId = validPoolId,
            broadcastNonce = parsed.broadcastNonce
        )
        assertTrue("Expected success when nonce & bearer provided", res.isSuccess)
        assertEquals(nonce, capturedNonceHeader.get())
        assertEquals("Bearer mlpo_live_tok123", capturedAuthHeader.get())
        val sent = JSONObject(capturedBody.get())
        assertEquals(nonce, sent.getString("broadcast_nonce"))
        assertEquals(validPoolId, sent.getString("pool_id"))

        // Server 403 (missing/consumed nonce) MUST throw PoolOpsServerRejectedException(403)
        statusCode.set(403)
        respJson.set("""{"ok":false,"error":"Invalid or expired broadcast_nonce"}""")
        val res403 = client.broadcastSignedColdDecommission(
            config = cfg,
            bearerToken = "mlpo_live_tok123",
            signedTxHex = "0102030405060708090a0b0c0d0e0f10",
            expectedPoolId = validPoolId,
            broadcastNonce = ""
        )
        assertTrue(res403.isFailure)
        val ex = res403.exceptionOrNull()
        assertTrue(ex is PoolOpsServerRejectedException && ex.httpCode == 403)
    }

    // -------------------------------------------------------------------------
    // P1-11: PoolOps HTTPS, Pin Validity, Bootstrap Exchange, UDP & VaultStore v3 AAD
    // -------------------------------------------------------------------------

    private fun syntheticCert(
        derBytes: ByteArray,
        validityBehavior: () -> Unit = {}
    ): X509Certificate = object : X509Certificate() {
        override fun getEncoded(): ByteArray = derBytes.copyOf()
        override fun verify(key: PublicKey?) = Unit
        override fun verify(key: PublicKey?, sigProvider: String?) = Unit
        override fun toString(): String = "SyntheticCert"
        override fun getPublicKey(): PublicKey = throw UnsupportedOperationException()
        override fun hasUnsupportedCriticalExtension(): Boolean = false
        override fun getCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getNonCriticalExtensionOIDs(): MutableSet<String> = mutableSetOf()
        override fun getExtensionValue(oid: String?): ByteArray? = null
        override fun checkValidity() = validityBehavior()
        override fun checkValidity(date: Date?) = validityBehavior()
        override fun getVersion(): Int = 3
        override fun getSerialNumber(): BigInteger = BigInteger.ONE
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getIssuerDN(): Principal = Principal { "CN=ML-PoolOps" }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getSubjectDN(): Principal = Principal { "CN=ML-PoolOps" }
        override fun getNotBefore(): Date = Date(0)
        override fun getNotAfter(): Date = Date(Long.MAX_VALUE)
        override fun getTBSCertificate(): ByteArray = derBytes.copyOf()
        override fun getSignature(): ByteArray = ByteArray(0)
        override fun getSigAlgName(): String = "SHA256withECDSA"
        override fun getSigAlgOID(): String = "1.2.840.10045.4.3.2"
        override fun getSigAlgParams(): ByteArray? = null
        override fun getIssuerUniqueID(): BooleanArray? = null
        override fun getSubjectUniqueID(): BooleanArray? = null
        override fun getKeyUsage(): BooleanArray? = null
        override fun getBasicConstraints(): Int = -1
    }

    @Test
    fun p1_11_pinnedTrustManager_enforcesCertificateValidityDates() {
        val certBytes = "poolops-leaf-der-2026".toByteArray(Charsets.UTF_8)
        val pin = PoolOpsCompanionClient.sha256Hex(certBytes)
        val tm = PoolOpsCompanionClient.createPinnedTrustManager(pin)

        // Valid cert passes
        tm.checkServerTrusted(arrayOf(syntheticCert(certBytes)), "ECDHE_ECDSA")

        // Expired cert MUST be rejected even with matching SHA-256 fingerprint
        try {
            tm.checkServerTrusted(
                arrayOf(syntheticCert(certBytes) { throw CertificateExpiredException("Expired") }),
                "ECDHE_ECDSA"
            )
            fail("Expired certificate MUST throw CertificateException")
        } catch (_: CertificateException) {
            // Expected
        }

        // Not-yet-valid cert MUST be rejected even with matching SHA-256 fingerprint
        try {
            tm.checkServerTrusted(
                arrayOf(syntheticCert(certBytes) { throw CertificateNotYetValidException("Future cert") }),
                "ECDHE_ECDSA"
            )
            fail("Not-yet-valid certificate MUST throw CertificateException")
        } catch (_: CertificateException) {
            // Expected
        }
    }

    @Test
    fun p1_11_transportGuard_urlSanitizationAndIpv6UlaPrecision() {
        // Reject userInfo, query, fragment, path traversal
        assertFalse(PoolOpsTransportGuard.validateBaseUrl("https://user:pass@staker.ts.net:3001").isValid)
        assertFalse(PoolOpsTransportGuard.validateBaseUrl("https://staker.ts.net:3001?foo=bar").isValid)
        assertFalse(PoolOpsTransportGuard.validateBaseUrl("https://staker.ts.net:3001#frag").isValid)
        assertFalse(PoolOpsTransportGuard.validateBaseUrl("https://staker.ts.net:3001/../etc").isValid)

        // IPv6 ULA precision: fc1::1 (= 0fc1::1) is PUBLIC, NOT fc00::/7!
        assertFalse("fc1::1 must NOT be misclassified as RFC4193 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fc1::1"))
        assertFalse("fd1::1 must NOT be misclassified as RFC4193 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fd1::1"))
        assertTrue("fc00::1 is RFC4193 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fc00::1"))
        assertTrue("fd12:3456::1 is RFC4193 ULA", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fd12:3456::1"))
        assertTrue("fe80::1 is IPv6 link-local", PoolOpsTransportGuard.isPrivateOrTailscaleHost("fe80::1"))
        assertTrue("::ffff:192.168.1.50 is mapped RFC1918", PoolOpsTransportGuard.isPrivateOrTailscaleHost("::ffff:192.168.1.50"))
        assertTrue("::ffff:c0a8:0132 is hex-mapped RFC1918", PoolOpsTransportGuard.isPrivateOrTailscaleHost("::ffff:c0a8:0132"))
        assertFalse("::ffff:8.8.8.8 is mapped public IP", PoolOpsTransportGuard.isPrivateOrTailscaleHost("::ffff:8.8.8.8"))
    }

    @Test
    fun p1_11_bootstrapTokenExchange_verifiesPinAndExchangesForLiveToken() = runTest {
        val validPin = "42".repeat(32)
        val wrongPin = "99".repeat(32)
        val capturedBody = AtomicReference("")
        val returnedFp = AtomicReference(validPin)

        val mockOkHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                capturedBody.set(buf.readUtf8())
                val body = """
                    {
                      "ok": true,
                      "token": "mlpo_live_per_device_token_999",
                      "scope": "read:telemetry",
                      "node_id": "staker-home",
                      "label": "Home PC",
                      "cert_fingerprint_sha256": "${returnedFp.get()}"
                    }
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val client = PoolOpsCompanionClient(restClient = mockOkHttp, sseClient = mockOkHttp)

        // 1) Unpinned LAN IP exchange MUST fail closed before hitting network
        assertTrue(
            client.exchangeBootstrapToken("https://192.168.1.50:3001", "mlpo_pair_abc123", "").isFailure
        )

        // 2) Valid Tailscale HTTPS bootstrap exchange returns live token & normalized fp
        val okRes = client.exchangeBootstrapToken(
            baseUrl = "https://staker.tail1234.ts.net:3001",
            bootstrapToken = "mlpo_pair_abc123",
            certFingerprintSha256 = "sha256:$validPin"
        )
        assertTrue("Expected bootstrap exchange success, got $okRes", okRes.isSuccess)
        val parsed = okRes.getOrThrow()
        assertEquals("mlpo_live_per_device_token_999", parsed.token)
        assertEquals(validPin, parsed.certFingerprintSha256)
        assertEquals("mlpo_pair_abc123", JSONObject(capturedBody.get()).getString("bootstrap_token"))

        // 3) Server returning mismatched cert_fingerprint_sha256 MUST fail closed
        returnedFp.set(wrongPin)
        val mismatchRes = client.exchangeBootstrapToken(
            baseUrl = "https://staker.tail1234.ts.net:3001",
            bootstrapToken = "mlpo_pair_abc123",
            certFingerprintSha256 = validPin
        )
        assertTrue("Mismatched server-returned cert fingerprint must fail closed", mismatchRes.isFailure)
    }

    @Test
    fun p1_11_lanDiscovery_ignoresSpoofedBaseUrlTailscaleUrlAndPublicSenders() {
        val spoofed = """
            {
              "proto": "ML_POOLOPS_V1",
              "node_id": "node-1",
              "label": "Legit Looking PC",
              "port": 3001,
              "base_url": "http://192.168.1.99:8080",
              "tailscale_url": "https://attacker.tld:3001",
              "pair_code_active": true
            }
        """.trimIndent()
        val parsed = PoolOpsLanDiscovery.parseDiscoveryReply(spoofed, "192.168.1.50")
        assertNotNull(parsed)
        // Must ignore spoofed base_url/scheme/host and strictly use https://<senderIp>:<port>
        assertEquals("https://192.168.1.50:3001", parsed!!.baseUrl)
        assertEquals("", parsed.tailscaleUrl)
        assertFalse(parsed.pairCodeActive)

        // Public sender IP MUST be rejected even if advertised base_url claims a private IP
        assertNull(PoolOpsLanDiscovery.parseDiscoveryReply(spoofed, "203.0.113.55"))
        assertNull(PoolOpsLanDiscovery.parseDiscoveryReply(spoofed, ""))
    }

    @Test
    fun p1_11_vaultStoreV3Aad_detectsTamperingOfBaseUrlAndCertFpAndPreservesLegacyV3Compatibility() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val vault = PoolOpsVaultStore(ctx, keyProvider = TestVaultKeyProviders.inMemoryPoolOpsKeyProvider())
        vault.clearPairing()

        val validPin = "1a".repeat(32)
        val cfg = PoolOpsPairingConfig(
            nodeId = "staker-01",
            label = "Home Staker",
            baseUrl = "https://192.168.1.50:3001",
            certFingerprintSha256 = validPin
        )
        vault.savePairing(cfg, "mlpo_live_secret_token").getOrThrow()
        assertEquals("mlpo_live_secret_token", vault.loadDecryptedToken())

        val prefs = ctx.getSharedPreferences("ml_poolops_companion_store_v1", Context.MODE_PRIVATE)

        // 1) Tamper base_url -> decrypt MUST fail closed
        prefs.edit().putString("base_url", "http://192.168.1.99:3001").commit()
        assertNull("Tampered base_url must fail v3 AAD", vault.loadDecryptedToken())
        prefs.edit().putString("base_url", "https://192.168.1.50:3001").commit()
        assertEquals("mlpo_live_secret_token", vault.loadDecryptedToken())

        // 2) Tamper cert_fp -> decrypt MUST fail closed
        prefs.edit().putString("cert_fp", "").commit()
        assertNull("Cleared cert_fp must fail v3 AAD", vault.loadDecryptedToken())
        prefs.edit().putString("cert_fp", validPin).commit()
        assertEquals("mlpo_live_secret_token", vault.loadDecryptedToken())

        // 3) Legacy allow_private_http pref is ignored/purged while v3 AAD literal "|false" keeps decrypting
        assertFalse("savePairing must not persist removed allow_private_http key", prefs.contains("allow_private_http"))
        prefs.edit().putBoolean("allow_private_http", true).commit()
        assertEquals("Literal |false v3 AAD remains unaffected by stale pref key", "mlpo_live_secret_token", vault.loadDecryptedToken())

        // 4) Refuses saving cleartext HTTP or unpinned LAN HTTPS
        assertTrue(
            vault.savePairing(cfg.copy(baseUrl = "http://192.168.1.50:3001"), "tok").isFailure
        )
        assertTrue(
            vault.savePairing(cfg.copy(certFingerprintSha256 = ""), "tok").isFailure
        )
        vault.clearPairing()
    }

    // -------------------------------------------------------------------------
    // P1-6 & Manifest Hardening: TLS-Only Defaults, Hardened Coil Client, No BROWSABLE
    // -------------------------------------------------------------------------

    @Test
    fun p1_6_sharedNetworkPoolAndTokenIconClient_enforceTlsOnlyNoRedirectsAndPublicOnlyDns() {
        // SharedNetworkPool.baseHttpClient defaults to TLS-only specs and no SSL downgrade redirects
        assertFalse(
            "baseHttpClient must NOT include ConnectionSpec.CLEARTEXT",
            SharedNetworkPool.baseHttpClient.connectionSpecs.contains(ConnectionSpec.CLEARTEXT)
        )
        assertFalse(SharedNetworkPool.baseHttpClient.followSslRedirects)

        // Hardened Coil token icon OkHttpClient enforces TLS-only, zero redirects, publicOnlyDns
        val iconClient = buildHardenedTokenIconOkHttpClient()
        assertFalse(iconClient.followRedirects)
        assertFalse(iconClient.followSslRedirects)
        assertFalse(iconClient.connectionSpecs.contains(ConnectionSpec.CLEARTEXT))
        assertEquals(SharedNetworkPool.publicOnlyDns, iconClient.dns)

        // publicOnlyDns blocks localhost, RFC1918, Tailscale CGNAT/.ts.net, and IPv6 ULA
        for (blockedHost in listOf(
            "localhost",
            "127.0.0.1",
            "192.168.1.50",
            "10.0.0.1",
            "172.16.0.5",
            "100.88.12.5",
            "box.tail1234.ts.net",
            "fc00::1",
            "::ffff:192.168.1.50"
        )) {
            try {
                SharedNetworkPool.publicOnlyDns.lookup(blockedHost)
                fail("publicOnlyDns MUST reject non-public host: $blockedHost")
            } catch (_: UnknownHostException) {
                // Expected
            }
        }

        // URL pre-filter for MLS-01 token icons
        assertTrue(isSafePublicHttpsImageUrl("https://cdn.example.com/tokens/gold.png"))
        assertFalse(isSafePublicHttpsImageUrl("http://cdn.example.com/tokens/gold.png"))
        assertFalse(isSafePublicHttpsImageUrl("https://192.168.1.50:3001/logo.png"))
        assertFalse(isSafePublicHttpsImageUrl("https://127.0.0.1/logo.png"))
        assertFalse(isSafePublicHttpsImageUrl("https://staker.tail1234.ts.net/logo.png"))
        assertFalse(isSafePublicHttpsImageUrl("https://user:pass@cdn.example.com/logo.png"))
    }

    @Test
    fun p1_6_and_p0_1_xmlConfig_disablesCleartextGloballyAndRemovesBrowsableDeepLinks() {
        val netSecFile = listOf(
            File("src/main/res/xml/network_security_config.xml"),
            File("app/src/main/res/xml/network_security_config.xml")
        ).firstOrNull { it.exists() }
        assertNotNull("network_security_config.xml should exist in module tree", netSecFile)
        val netSecXml = netSecFile!!.readText()
        assertTrue(
            "network_security_config.xml MUST set cleartextTrafficPermitted=\"false\"",
            netSecXml.contains("""cleartextTrafficPermitted="false"""")
        )
        assertFalse(
            "network_security_config.xml MUST NOT permit cleartext traffic",
            netSecXml.contains("""cleartextTrafficPermitted="true"""")
        )

        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() }
        assertNotNull("AndroidManifest.xml should exist in module tree", manifestFile)
        val manifestXml = manifestFile!!.readText()
        assertFalse(
            "Privileged pair-poolops / sign-cold-decommission schemes MUST NOT expose CATEGORY_BROWSABLE",
            manifestXml.contains("android.intent.category.BROWSABLE")
        )
    }
}
