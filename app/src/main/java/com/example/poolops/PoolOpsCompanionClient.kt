package com.example.poolops

import com.example.BuildConfig
import com.example.util.BoundedLruMap
import com.example.util.SharedNetworkPool
import com.example.util.optCleanString
import com.example.util.readBoundedUtf8
import com.example.wallet.MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Versioned (`v1`) HTTP + Server-Sent Events (SSE) companion client for `ml-poolops` per
 * `POOLOPS_INTEROP.md`. Strictly read-only telemetry + portable watchlist sync; never transmits
 * private keys or wallet secrets.
 */
class PoolOpsCompanionClient(
    private val restClient: OkHttpClient = SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val sseClient: OkHttpClient = SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS) // Long-lived SSE stream
        .callTimeout(0, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) {
    private val broadcastClient: OkHttpClient = restClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val pinnedRestClients = BoundedLruMap<String, OkHttpClient>(maxEntries = 16, registerWithMemoryGuard = false)
    private val pinnedBroadcastClients = BoundedLruMap<String, OkHttpClient>(maxEntries = 16, registerWithMemoryGuard = false)
    private val pinnedSseClients = BoundedLruMap<String, OkHttpClient>(maxEntries = 16, registerWithMemoryGuard = false)

    private fun resolveClientForEndpoint(
        base: OkHttpClient,
        cache: BoundedLruMap<String, OkHttpClient>,
        baseUrl: String,
        rawCertPinSha256: String
    ): Pair<String, OkHttpClient> {
        val (normalizedUrl, normalizedPin) = PoolOpsTransportGuard.validatePairingConfig(
            baseUrl = baseUrl,
            certFingerprintSha256 = rawCertPinSha256
        ).getOrThrow()
        if (normalizedPin.isEmpty()) return normalizedUrl to base
        val pinned = cache.getOrPut(normalizedPin) {
            buildPinnedClient(base, normalizedPin)
        }
        return normalizedUrl to pinned
    }

    suspend fun exchangePairingCode(
        baseUrl: String,
        sixDigitCode: String,
        certFingerprintSha256: String = ""
    ): Result<ParsedPoolOpsPairingUri> = withContext(Dispatchers.IO) {
        val cleanCode = sixDigitCode.filter { it.isDigit() }
        if (cleanCode.length != 6) {
            return@withContext Result.failure(IllegalArgumentException("Enter the 6-digit code shown on ML-PoolOps."))
        }
        val bodyJson = JSONObject().apply { put("code", cleanCode) }.toString()
        executePairExchange(
            baseUrl = baseUrl,
            certFingerprintSha256 = certFingerprintSha256,
            bodyJson = bodyJson
        )
    }

    /**
     * Exchanges a 3-minute single-use `mlpo_pair_...` QR/URI bootstrap token over pinned HTTPS
     * for a dedicated per-device `mlpo_live_...` (`read:telemetry`) bearer token.
     */
    suspend fun exchangeBootstrapToken(
        baseUrl: String,
        bootstrapToken: String,
        certFingerprintSha256: String = ""
    ): Result<ParsedPoolOpsPairingUri> = withContext(Dispatchers.IO) {
        val cleanBootstrap = bootstrapToken.trim()
        if (cleanBootstrap.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Bootstrap pairing token is empty."))
        }
        val bodyJson = JSONObject().apply {
            put("bootstrap_token", cleanBootstrap)
            put("token", cleanBootstrap)
        }.toString()
        executePairExchange(
            baseUrl = baseUrl,
            certFingerprintSha256 = certFingerprintSha256,
            bodyJson = bodyJson
        )
    }

    private fun executePairExchange(
        baseUrl: String,
        certFingerprintSha256: String,
        bodyJson: String
    ): Result<ParsedPoolOpsPairingUri> {
        val validated = PoolOpsTransportGuard.validatePairingConfig(
            baseUrl = baseUrl,
            certFingerprintSha256 = certFingerprintSha256
        )
        if (validated.isFailure) {
            return Result.failure(validated.exceptionOrNull()!!)
        }
        val (normalizedBaseUrl, requestedPin) = validated.getOrThrow()
        val url = "$normalizedBaseUrl$API_PREFIX/pair/exchange"
        return runCatching {
            val (_, client) = resolveClientForEndpoint(
                base = broadcastClient,
                cache = pinnedBroadcastClients,
                baseUrl = normalizedBaseUrl,
                rawCertPinSha256 = requestedPin
            )
            val req = Request.Builder()
                .url(url)
                .header("X-PoolOps-Client", CLIENT_HEADER_VALUE)
                .header("Accept", "application/json")
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body.readBoundedUtf8(MAX_REST_BODY_BYTES).orEmpty()
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful || obj == null || !obj.optBoolean("ok", false)) {
                    val errMsg = obj?.optCleanString("error")?.takeIf { it.isNotBlank() }
                        ?: when (resp.code) {
                            401 -> "Incorrect or expired pairing code / bootstrap token."
                            429 -> "Too many attempts. Wait 2 minutes and generate a new code on PC."
                            else -> "Pairing exchange failed (HTTP ${resp.code})."
                        }
                    throw PoolOpsServerRejectedException(resp.code, errMsg)
                }
                val token = obj.optCleanString("token")
                val nodeId = obj.optCleanString("node_id")
                val label = obj.optCleanString("label", nodeId).ifBlank { nodeId }
                val returnedFpRaw = obj.optCleanString("cert_fingerprint_sha256")
                    .ifBlank { obj.optCleanString("fp") }
                if (token.isEmpty() || nodeId.isEmpty()) {
                    throw IllegalStateException("Incomplete pairing response from ML-PoolOps.")
                }
                val returnedFp = PoolOpsTransportGuard.normalizeAndValidateCertFingerprintSha256(returnedFpRaw).getOrThrow()
                if (requestedPin.isNotEmpty() && returnedFp.isNotEmpty() && !returnedFp.equals(requestedPin, ignoreCase = true)) {
                    throw CertificateException("Server returned a certificate fingerprint that does not match the pinned TLS fingerprint.")
                }
                val peerLeaf = resp.handshake?.peerCertificates?.firstOrNull() as? X509Certificate
                if (peerLeaf != null) {
                    peerLeaf.checkValidity()
                    if (returnedFp.isNotEmpty() && !verifyCertificateSha256Pin(peerLeaf.encoded, returnedFp)) {
                        throw CertificateException("Server advertised a TLS fingerprint that does not match the live TLS peer certificate.")
                    }
                }
                val effectivePin = requestedPin.ifBlank { returnedFp }
                ParsedPoolOpsPairingUri(
                    version = 1,
                    baseUrl = normalizedBaseUrl,
                    token = token,
                    nodeId = nodeId,
                    label = label,
                    certFingerprintSha256 = effectivePin
                )
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    suspend fun fetchHealth(
        config: PoolOpsPairingConfig,
        bearerToken: String
    ): Result<PoolOpsHealthSnapshot> = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        runCatching {
            val (normalizedUrl, client) = resolveClientForEndpoint(
                base = restClient,
                cache = pinnedRestClients,
                baseUrl = config.baseUrl,
                rawCertPinSha256 = config.certFingerprintSha256
            )
            val url = "$normalizedUrl$API_PREFIX/health"
            val req = buildAuthedRequest(url, bearerToken).build()
            client.newCall(req).execute().use { resp ->
                val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                when (resp.code) {
                    in 200..299 -> {
                        val body = resp.body.readBoundedUtf8(MAX_REST_BODY_BYTES).orEmpty()
                        parseHealthJson(body, fallbackNodeId = config.nodeId, latencyMs = latencyMs)
                    }
                    401 -> throw PoolOpsServerRejectedException(401, "Token unauthorized or revoked (HTTP 401). Re-pair in PoolOps.")
                    403 -> throw PoolOpsServerRejectedException(403, "Access forbidden by PoolOps (HTTP 403).")
                    429 -> {
                        val retry = resp.header("Retry-After")?.let { " Retry after ${it}s." }.orEmpty()
                        throw PoolOpsServerRejectedException(429, "PoolOps rate limited (HTTP 429).$retry")
                    }
                    else -> throw PoolOpsHttpStatusException(resp.code, "PoolOps health check failed (HTTP ${resp.code}).")
                }
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    suspend fun fetchPools(
        config: PoolOpsPairingConfig,
        bearerToken: String
    ): Result<List<PoolOpsPoolSnapshot>> = fetchPoolsPayload(config, bearerToken).map { it.pools }

    suspend fun fetchPoolsPayload(
        config: PoolOpsPairingConfig,
        bearerToken: String
    ): Result<PoolOpsPoolsPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val (normalizedUrl, client) = resolveClientForEndpoint(
                base = restClient,
                cache = pinnedRestClients,
                baseUrl = config.baseUrl,
                rawCertPinSha256 = config.certFingerprintSha256
            )
            val url = "$normalizedUrl$API_PREFIX/pools"
            val req = buildAuthedRequest(url, bearerToken).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (resp.code == 401 || resp.code == 403 || resp.code == 429) {
                        throw PoolOpsServerRejectedException(resp.code, "PoolOps pools fetch rejected (HTTP ${resp.code}).")
                    }
                    throw PoolOpsHttpStatusException(resp.code, "PoolOps pools fetch failed (HTTP ${resp.code}).")
                }
                val body = resp.body.readBoundedUtf8(MAX_REST_BODY_BYTES).orEmpty()
                parsePoolsPayloadJson(body)
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    suspend fun fetchWatchlist(
        config: PoolOpsPairingConfig,
        bearerToken: String
    ): Result<PoolOpsWatchlistBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val (normalizedUrl, client) = resolveClientForEndpoint(
                base = restClient,
                cache = pinnedRestClients,
                baseUrl = config.baseUrl,
                rawCertPinSha256 = config.certFingerprintSha256
            )
            val url = "$normalizedUrl$API_PREFIX/watchlist"
            val req = buildAuthedRequest(url, bearerToken).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (resp.code == 401 || resp.code == 403 || resp.code == 429) {
                        throw PoolOpsServerRejectedException(resp.code, "PoolOps watchlist fetch rejected (HTTP ${resp.code}).")
                    }
                    throw PoolOpsHttpStatusException(resp.code, "PoolOps watchlist fetch failed (HTTP ${resp.code}).")
                }
                parseWatchlistJson(resp.body.readBoundedUtf8(MAX_REST_BODY_BYTES).orEmpty())
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    /**
     * Submits a signed cold-decommission transaction hex back to the paired ML-PoolOps server
     * (`POST /api/poolops/v1/cold-decommission/broadcast`), forwarding `pool_id` / `expectedPoolId`
     * and the single-use `broadcast_nonce` (both in JSON body and `X-PoolOps-Decommission-Nonce`
     * header) per Wave 1 cross-app security contract.
     *
     * Untrusted `callbackUrlOverride` values are strictly rejected unless they use HTTPS and match
     * the exact path `/api/poolops/v1/cold-decommission/broadcast` on either the paired origin or
     * another private LAN/Tailscale interface (which falls back safely to the paired `config.baseUrl`).
     * Explicit server rejections (HTTP 400/401/403/409 or `{ ok: false }`) throw
     * [PoolOpsServerRejectedException] so callers never silently bypass server safety gates.
     */
    suspend fun broadcastSignedColdDecommission(
        config: PoolOpsPairingConfig?,
        bearerToken: String?,
        signedTxHex: String,
        callbackUrlOverride: String = "",
        expectedPoolId: String = "",
        broadcastNonce: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanHex = signedTxHex.trim().removePrefix("0x").removePrefix("0X")
        if (cleanHex.length < 20 || cleanHex.length % 2 != 0 || !cleanHex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return@withContext Result.failure(IllegalArgumentException("Signed transaction must be valid even-length hex."))
        }
        val cleanPoolId = expectedPoolId.trim()
        val cleanNonce = broadcastNonce.trim()
        val rawOverride = callbackUrlOverride.trim()
        if (config == null || config.baseUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Pair with ML-PoolOps over HTTPS to broadcast via Companion.")
            )
        }
        val resolvedCallback = PoolOpsTransportGuard.resolveColdDecommissionCallbackUrl(rawOverride, config)
        if (resolvedCallback.isFailure) {
            return@withContext Result.failure(resolvedCallback.exceptionOrNull()!!)
        }
        val targetUrl = resolvedCallback.getOrThrow().targetBroadcastUrl
        val shouldAttachBearer = !bearerToken.isNullOrBlank() &&
            PoolOpsTransportGuard.isSameOrigin(targetUrl, config.baseUrl)
        runCatching {
            val (_, client) = resolveClientForEndpoint(
                base = broadcastClient,
                cache = pinnedBroadcastClients,
                baseUrl = targetUrl,
                rawCertPinSha256 = config.certFingerprintSha256
            )
            val payloadJson = JSONObject().apply {
                put("signed_tx_hex", cleanHex)
                put("signedTxHex", cleanHex)
                if (cleanPoolId.isNotEmpty()) {
                    put("pool_id", cleanPoolId)
                    put("expectedPoolId", cleanPoolId)
                }
                if (cleanNonce.isNotEmpty()) {
                    put("broadcast_nonce", cleanNonce)
                }
            }.toString()
            val body = payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType())
            val reqBuilder = if (shouldAttachBearer) {
                buildAuthedRequest(targetUrl, bearerToken!!)
            } else {
                Request.Builder()
                    .url(targetUrl)
                    .header("X-PoolOps-Client", CLIENT_HEADER_VALUE)
                    .header("Accept", "application/json")
            }
            if (cleanNonce.isNotEmpty()) {
                reqBuilder.header(DECOMMISSION_NONCE_HEADER, cleanNonce)
            }
            client.newCall(reqBuilder.post(body).build()).execute().use { resp ->
                val rawResp = resp.body.readBoundedUtf8(MAX_REST_BODY_BYTES).orEmpty()
                val parsed = runCatching { JSONObject(rawResp) }.getOrNull()
                if (!resp.isSuccessful) {
                    val errText = parsed?.optCleanString("error")?.takeIf { it.isNotBlank() }
                        ?: "Broadcast failed (HTTP ${resp.code})."
                    if (resp.code == 400 || resp.code == 401 || resp.code == 403 || resp.code == 409) {
                        throw PoolOpsServerRejectedException(resp.code, errText)
                    }
                    throw PoolOpsHttpStatusException(resp.code, errText)
                }
                if (parsed != null && !parsed.optBoolean("ok", true)) {
                    throw PoolOpsServerRejectedException(
                        resp.code,
                        parsed.optCleanString("error", "Broadcast rejected by ML-PoolOps.")
                    )
                }
                parsed?.optCleanString("txId").orEmpty()
                    .ifBlank { parsed?.optCleanString("tx_id").orEmpty() }
                    .ifBlank { parsed?.optCleanString("result").orEmpty() }
                    .ifBlank { "Signed transaction submitted to ML-PoolOps." }
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    /**
     * Opens a single read-only SSE session to `/api/poolops/v1/events/stream` with `Last-Event-ID`
     * resume support, delivering parsed [PoolOpsSseEvent] frames to [onEvent].
     */
    suspend fun streamEventsOnce(
        config: PoolOpsPairingConfig,
        bearerToken: String,
        lastEventId: String?,
        onEvent: suspend (PoolOpsSseEvent) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val (normalizedUrl, client) = resolveClientForEndpoint(
                base = sseClient,
                cache = pinnedSseClients,
                baseUrl = config.baseUrl,
                rawCertPinSha256 = config.certFingerprintSha256
            )
            val base = "$normalizedUrl$API_PREFIX/events/stream?types=$DEFAULT_EVENT_TYPES"
            val cleanLastId = sanitizeSseLastEventId(lastEventId)
            val url = if (cleanLastId.isNotEmpty()) {
                "$base&since_id=${java.net.URLEncoder.encode(cleanLastId, "UTF-8")}"
            } else {
                base
            }
            val builder = buildAuthedRequest(url, bearerToken)
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
            if (cleanLastId.isNotEmpty()) {
                builder.header("Last-Event-ID", cleanLastId)
            }
            val call = client.newCall(builder.build())
            val cancelHandle = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion {
                call.cancel()
            }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val msg = "SSE stream returned HTTP ${resp.code}"
                        if (resp.code == 401 || resp.code == 403 || resp.code == 429) {
                            throw PoolOpsServerRejectedException(resp.code, msg)
                        }
                        throw PoolOpsHttpStatusException(resp.code, msg)
                    }
                    val stream = resp.body?.byteStream() ?: return@use
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                        var currentId = ""
                        var currentEventType = ""
                        val dataBuf = StringBuilder()
                        var oversizedFrame = false

                        while (currentCoroutineContext().isActive) {
                            val boundedLine = readBoundedSseLine(reader, MAX_SSE_EVENT_BYTES) ?: break
                            val line = boundedLine.line
                            if (boundedLine.truncated) {
                                if (!line.startsWith(":")) {
                                    oversizedFrame = true
                                    dataBuf.setLength(0)
                                }
                                continue
                            }
                            when {
                                line.isEmpty() -> {
                                    if (!oversizedFrame && dataBuf.isNotEmpty()) {
                                        val parsed = parseSseEventJson(
                                            rawData = dataBuf.toString(),
                                            frameId = currentId,
                                            frameEvent = currentEventType
                                        )
                                        if (parsed != null) {
                                            onEvent(parsed)
                                        }
                                    }
                                    dataBuf.setLength(0)
                                    oversizedFrame = false
                                    currentId = ""
                                    currentEventType = ""
                                }
                                line.startsWith(":") -> Unit // Keep-alive comment
                                line.startsWith("id:") -> currentId = sanitizeSseLastEventId(line.removePrefix("id:"))
                                line.startsWith("event:") -> currentEventType = line.removePrefix("event:").trim().take(128)
                                line.startsWith("data:") -> {
                                    if (!oversizedFrame) {
                                        val payload = line.removePrefix("data:").trim()
                                        if (dataBuf.length + payload.length + 1 > MAX_SSE_EVENT_BYTES) {
                                            oversizedFrame = true
                                            dataBuf.setLength(0)
                                        } else {
                                            if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                                            dataBuf.append(payload)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                cancelHandle?.dispose()
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun buildAuthedRequest(url: String, bearerToken: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${bearerToken.trim()}")
            .header("X-PoolOps-Client", CLIENT_HEADER_VALUE)
            .header("Accept", "application/json")
    }

    companion object {
        const val API_PREFIX = "/api/poolops/v1"
        val CLIENT_HEADER_VALUE: String = "mintlayer-aio-android/${BuildConfig.VERSION_NAME}"
        const val DECOMMISSION_NONCE_HEADER = "X-PoolOps-Decommission-Nonce"
        const val MAX_REST_BODY_BYTES = 2 * 1024 * 1024
        const val MAX_SSE_EVENT_BYTES = 256 * 1024
        const val DEFAULT_EVENT_TYPES =
            "pool_decommissioned,pool_margin_changed,pool_cost_changed,delegation_surge,block_produced,node_lag,staking_stopped,mempool_tx_seen," +
                "vpn_dropped,clock_drift,low_disk_brake,wallet_locked_after_reboot,power_on_battery,windows_reboot_pending," +
                "exposed_rpc_socket,thermal_throttling,unexpected_wallet_spend,ransomware_canary_tripped,ssd_smart_warning," +
                "binary_integrity_alert,backup_exposure_warning"

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hexChars = "0123456789abcdef"
            return buildString(digest.size * 2) {
                for (b in digest) {
                    val v = b.toInt() and 0xFF
                    append(hexChars[v ushr 4])
                    append(hexChars[v and 0x0F])
                }
            }
        }

        fun verifyCertificateSha256Pin(certEncoded: ByteArray, expectedHexPin: String): Boolean {
            val normalized = PoolOpsTransportGuard.normalizeAndValidateCertFingerprintSha256(expectedHexPin)
                .getOrNull()
                ?.takeIf { it.length == 64 }
                ?: return false
            val expectedBytes = ByteArray(32) { i ->
                normalized.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            val actualBytes = MessageDigest.getInstance("SHA-256").digest(certEncoded)
            return MessageDigest.isEqual(actualBytes, expectedBytes)
        }

        internal fun createPinnedTrustManager(normalizedHexPin: String): X509TrustManager {
            val validatedPin = PoolOpsTransportGuard.normalizeAndValidateCertFingerprintSha256(normalizedHexPin).getOrThrow()
            require(validatedPin.length == 64) { "Pinned TLS trust manager requires a 64-hex SHA-256 fingerprint." }
            return object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    throw CertificateException("Client certificate authentication is not supported.")
                }

                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    if (chain.isNullOrEmpty()) {
                        throw CertificateException("Empty server certificate chain from ML-PoolOps.")
                    }
                    val leaf = chain[0]
                    leaf.checkValidity()
                    if (!verifyCertificateSha256Pin(leaf.encoded, validatedPin)) {
                        throw CertificateException(
                            "ML-PoolOps TLS certificate SHA-256 pin mismatch (expected $validatedPin)."
                        )
                    }
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
        }

        private fun buildPinnedClient(base: OkHttpClient, normalizedHexPin: String): OkHttpClient {
            val trustManager = createPinnedTrustManager(normalizedHexPin)
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(trustManager), SecureRandom())
            }
            return base.newBuilder()
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .hostnameVerifier { _, session ->
                    val peerCerts = runCatching { session.peerCertificates }.getOrNull()
                    val leaf = peerCerts?.firstOrNull() as? X509Certificate ?: return@hostnameVerifier false
                    runCatching { leaf.checkValidity() }.isSuccess &&
                        verifyCertificateSha256Pin(leaf.encoded, normalizedHexPin)
                }
                .build()
        }

        fun parseHealthJson(
            rawJson: String,
            fallbackNodeId: String = "",
            latencyMs: Long = 0L
        ): PoolOpsHealthSnapshot {
            val obj = JSONObject(rawJson)
            val syncObj = obj.optJSONObject("sync")
            val stakingObj = obj.optJSONObject("staking")
            val telObj = obj.optJSONObject("telemetry")
            val isSyncedVal = syncObj?.optBoolean("is_synced", false) ?: false
            val syncProgressVal = syncObj?.let { s ->
                if (s.has("sync_progress_pct") && !s.isNull("sync_progress_pct")) {
                    s.optDouble("sync_progress_pct", if (isSyncedVal) 100.0 else 0.0)
                        .takeIf { !it.isNaN() } ?: if (isSyncedVal) 100.0 else 0.0
                } else {
                    if (isSyncedVal) 100.0 else 0.0
                }
            } ?: 0.0

            val parsedTelemetry = telObj?.let { t ->
                val pulseObj = t.optJSONObject("network_pulse")
                val yieldObj = t.optJSONObject("fleet_yield")
                val harvObj = t.optJSONObject("harvest_queue")
                val stratObj = t.optJSONObject("reward_strategy")
                val rpcObj = t.optJSONObject("rpc_indexer")
                val safetyObj = t.optJSONObject("pc_safety")
                val anomaliesArr = t.optJSONArray("anomalies")
                val anomalies = buildList {
                    if (anomaliesArr != null) {
                        for (i in 0 until anomaliesArr.length()) {
                            val a = anomaliesArr.optJSONObject(i) ?: continue
                            val title = a.optCleanString("title")
                            if (title.isEmpty()) continue
                            add(
                                PoolOpsAnomalyItem(
                                    id = a.optCleanString("id", "anom_$i"),
                                    severity = a.optCleanString("severity", "warning"),
                                    title = title,
                                    detail = a.optCleanString("detail"),
                                    poolId = a.optCleanString("pool_id")
                                )
                            )
                        }
                    }
                }
                fun JSONObject?.optFiniteDouble(key: String, fallback: Double = 0.0): Double {
                    if (this == null || !has(key) || isNull(key)) return fallback
                    val v = optDouble(key, fallback)
                    return if (v.isNaN() || v.isInfinite()) fallback else v
                }
                fun JSONObject?.optNullableDouble(key: String): Double? {
                    if (this == null || !has(key) || isNull(key)) return null
                    val v = optDouble(key, Double.NaN)
                    return if (v.isNaN() || v.isInfinite()) null else v
                }
                fun JSONObject?.optNullableLong(key: String): Long? {
                    if (this == null || !has(key) || isNull(key)) return null
                    return runCatching { getLong(key) }.getOrNull()
                }
                fun JSONObject?.optNullableInt(key: String): Int? {
                    if (this == null || !has(key) || isNull(key)) return null
                    return runCatching { getInt(key) }.getOrNull()
                }

                PoolOpsCompanionTelemetry(
                    nodeDaemonReachable = t.optBoolean("node_daemon_reachable", false),
                    walletDaemonReachable = t.optBoolean("wallet_daemon_reachable", false),
                    walletLiquidMl = t.optFiniteDouble("wallet_liquid_ml", 0.0),
                    walletPendingRewardsMl = t.optFiniteDouble("wallet_pending_rewards_ml", 0.0),
                    networkPulse = PoolOpsNetworkPulseTelemetry(
                        currentHeight = pulseObj?.optLong("current_height", 0L) ?: 0L,
                        targetBlockTimeSec = pulseObj?.optInt("target_block_time_sec", 120) ?: 120,
                        observedAvgBlockTimeSec = pulseObj.optNullableDouble("observed_avg_block_time_sec"),
                        lastBlockTimestamp = pulseObj?.optCleanString("last_block_timestamp").orEmpty(),
                        sampleCount = pulseObj?.optInt("sample_count", 0) ?: 0
                    ),
                    fleetYield = PoolOpsFleetYieldTelemetry(
                        activePoolCount = yieldObj?.optInt("active_pool_count", 0) ?: 0,
                        totalPledgeMl = yieldObj.optFiniteDouble("total_pledge_ml", 0.0),
                        totalDelegatedMl = yieldObj.optFiniteDouble("total_delegated_ml", 0.0),
                        totalFleetStakeMl = yieldObj.optFiniteDouble("total_fleet_stake_ml", 0.0),
                        blocks24h = yieldObj?.optInt("blocks_24h", 0) ?: 0,
                        blocks7d = yieldObj?.optInt("blocks_7d", 0) ?: 0,
                        blocks30d = yieldObj?.optInt("blocks_30d", 0) ?: 0,
                        estDailyYieldMl = yieldObj.optFiniteDouble("est_daily_yield_ml", 0.0),
                        estMonthlyYieldMl = yieldObj.optFiniteDouble("est_monthly_yield_ml", 0.0)
                    ),
                    harvestQueue = PoolOpsHarvestQueueTelemetry(
                        eligiblePoolCount = harvObj?.optInt("eligible_pool_count", 0) ?: 0,
                        nextBatchCount = harvObj?.optInt("next_batch_count", 0) ?: 0,
                        remainingAfterNextBatch = harvObj?.optInt("remaining_after_next_batch", 0) ?: 0,
                        inMempoolCooldownCount = harvObj?.optInt("in_mempool_cooldown_count", 0) ?: 0,
                        maxPerTick = harvObj?.optInt("max_per_tick", 5) ?: 5,
                        lastHarvestAt = harvObj?.optCleanString("last_harvest_at").orEmpty(),
                        totalAutoHarvestedMl = harvObj.optFiniteDouble("total_auto_harvested_ml", 0.0),
                        nextAutopilotSyncInSec = harvObj.optNullableInt("next_autopilot_sync_in_sec")
                    ),
                    rewardStrategy = stratObj?.let { s ->
                        val txArr = s.optJSONArray("flow_recent_transfers")
                        val recentTransfers = buildList {
                            if (txArr != null) {
                                val limit = minOf(txArr.length(), 10)
                                for (i in 0 until limit) {
                                    val tx = txArr.optJSONObject(i) ?: continue
                                    val amt = tx.optFiniteDouble("amount_ml", 0.0)
                                    if (amt <= 0.0) continue
                                    add(
                                        PoolOpsRedistributionTransfer(
                                            id = tx.optCleanString("id", "af_tx_$i"),
                                            timestamp = tx.optCleanString("timestamp"),
                                            direction = tx.optCleanString("direction", "auto_fill_in"),
                                            poolLabel = tx.optCleanString("pool_label"),
                                            amountMl = amt,
                                            txHash = tx.optCleanString("tx_hash")
                                        )
                                    )
                                }
                            }
                        }
                        PoolOpsRewardStrategyTelemetry(
                            mode = s.optCleanString("mode", "sweep_to_wallet"),
                            launchBehavior = s.optCleanString("launch_behavior", "manual_hold"),
                            autoFillPhase = s.optCleanString("auto_fill_phase", "accumulating_next_pool"),
                            autoFillPoolSelection = s.optCleanString("auto_fill_pool_selection", "lowest_saturation"),
                            autoFillTargetSaturationPct = s.optFiniteDouble("auto_fill_target_saturation_pct", 100.0),
                            autoFillTargetCapMl = s.optFiniteDouble("auto_fill_target_cap_ml", 0.0),
                            autoFillActivePoolId = s.optCleanString("auto_fill_active_pool_id"),
                            autoFillActivePoolLabel = s.optCleanString("auto_fill_active_pool_label"),
                            autoFillActivePoolSaturationPct = s.optNullableDouble("auto_fill_active_pool_saturation_pct"),
                            autoFillRemainingToTargetMl = s.optFiniteDouble("auto_fill_remaining_to_target_ml", 0.0),
                            autoFillTotalFleetRemainingMl = s.optFiniteDouble("auto_fill_total_fleet_remaining_ml", 0.0),
                            autoFillMinBatchMl = s.optFiniteDouble("auto_fill_min_batch_ml", 100.0),
                            harvestThresholdMl = s.optFiniteDouble("harvest_threshold_ml", 0.0),
                            autoFillTotalStakedMl = s.optFiniteDouble("auto_fill_total_staked_ml", 0.0),
                            autoFillLastStakedAt = s.optCleanString("auto_fill_last_staked_at"),
                            autoFillStatusSummary = s.optCleanString("auto_fill_status_summary"),
                            nextPoolNumber = s.optInt("next_pool_number", 1).coerceAtLeast(1),
                            nextPoolReserveMl = s.optFiniteDouble("next_pool_reserve_ml", 0.0),
                            nextPoolRequiredMl = s.optFiniteDouble("next_pool_required_ml", 40_025.0),
                            nextPoolProgressPct = s.optFiniteDouble("next_pool_progress_pct", 0.0),
                            readyToLaunchPool = s.optBoolean("ready_to_launch_pool", false),
                            stagingSpendableMl = s.optFiniteDouble("staging_spendable_ml", t.optFiniteDouble("wallet_liquid_ml", 0.0)),
                            flowHarvestedOutMl = s.optFiniteDouble("flow_harvested_out_ml", 0.0),
                            flowHarvestedOutCount = s.optInt("flow_harvested_out_count", 0).coerceAtLeast(0),
                            flowLastHarvestOutAt = s.optCleanString("flow_last_harvest_out_at"),
                            flowMaturingHarvestMl = s.optFiniteDouble("flow_maturing_harvest_ml", 0.0),
                            flowMaturingHarvestCount = s.optInt("flow_maturing_harvest_count", 0).coerceAtLeast(0),
                            flowNextMaturingBlocks = s.optNullableLong("flow_next_maturing_blocks")?.takeIf { it >= 0L },
                            flowAutoFilledInMl = s.optFiniteDouble("flow_auto_filled_in_ml", s.optFiniteDouble("auto_fill_total_staked_ml", 0.0)),
                            flowAutoFilledInCount = s.optInt("flow_auto_filled_in_count", 0).coerceAtLeast(0),
                            flowRecentTransfers = recentTransfers
                        )
                    },
                    rpcIndexer = PoolOpsRpcIndexerTelemetry(
                        walletRpcLastLatencyMs = rpcObj.optNullableLong("wallet_rpc_last_latency_ms"),
                        walletRpcAvgLatencyMs = rpcObj.optNullableLong("wallet_rpc_avg_latency_ms"),
                        walletRpcErrorCount = rpcObj?.optInt("wallet_rpc_error_count", 0) ?: 0,
                        nodeRpcLastLatencyMs = rpcObj.optNullableLong("node_rpc_last_latency_ms"),
                        indexerFreshPools = rpcObj?.optInt("indexer_fresh_pools", 0) ?: 0,
                        indexerStalePools = rpcObj?.optInt("indexer_stale_pools", 0) ?: 0,
                        indexerTotalPools = rpcObj?.optInt("indexer_total_pools", 0) ?: 0,
                        indexer429Count = rpcObj?.optInt("indexer_429_count", 0) ?: 0,
                        indexerErrorCount = rpcObj?.optInt("indexer_error_count", 0) ?: 0
                    ),
                    pcSafety = PoolOpsPcSafetyTelemetry(
                        activeTier = safetyObj?.optCleanString("active_tier", "conservative").orEmpty()
                            .ifBlank { "conservative" },
                        activePools = safetyObj?.optInt("active_pools", 0) ?: 0,
                        maxSafePools = safetyObj?.optInt("max_safe_pools", 0) ?: 0,
                        globalHardCap = safetyObj?.optInt("global_hard_cap", 250) ?: 250,
                        ramUsedPct = safetyObj.optFiniteDouble("ram_used_pct", 0.0),
                        ramUsedGb = safetyObj.optFiniteDouble("ram_used_gb", 0.0),
                        ramTotalGb = safetyObj.optFiniteDouble("ram_total_gb", 0.0),
                        ramPressureGatePct = safetyObj.optFiniteDouble("ram_pressure_gate_pct", 90.0),
                        ramPressureBlocked = safetyObj?.optBoolean("ram_pressure_blocked", false) ?: false,
                        ssdFreeGb = safetyObj.optFiniteDouble("ssd_free_gb", 0.0),
                        lowDiskBrakeActive = safetyObj?.optBoolean("low_disk_brake_active", false) ?: false,
                        lowDiskThresholdGb = safetyObj.optFiniteDouble("low_disk_threshold_gb", 5.0)
                    ),
                    anomalies = anomalies
                )
            }

            val nodeVersionStr = obj.optCleanString("node_version")
            val networkStr = obj.optCleanString("network", "mainnet")
            val bestBlockHeightVal = syncObj?.optLong("best_block_height", 0L) ?: 0L
            val isIbdVal = syncObj?.optBoolean("is_initial_block_download", false) ?: false

            // Canonical Core v1.5.x / Mainnet block 806,500 upgrade readiness parsing (`telemetry.core_upgrade`)
            val upgradeObj = telObj?.optJSONObject("core_upgrade")
                ?: obj.optJSONObject("core_upgrade")
            val installedVersionStr = upgradeObj?.optCleanString("installed_version").orEmpty()
                .ifBlank { nodeVersionStr }
            val nodeDaemonVerStr = upgradeObj?.optCleanString("node_daemon_version").orEmpty()
            val walletDaemonVerStr = upgradeObj?.optCleanString("wallet_daemon_version").orEmpty()
            val inferredAtLeastV150 = PoolOpsCoreUpgradeReadiness.isVersionAtLeast(installedVersionStr, 1, 5, 0)
            val parsedUpgradeReadiness: PoolOpsCoreUpgradeReadiness? = if (
                upgradeObj != null || inferredAtLeastV150 != null
            ) {
                val targetVer = PoolOpsCoreUpgradeReadiness.normalizeTargetVersion(
                    upgradeObj?.optCleanString("target_version").orEmpty()
                )
                val recommendedVer = PoolOpsCoreUpgradeReadiness.normalizeTargetVersion(
                    upgradeObj?.optCleanString("recommended_version").orEmpty()
                        .ifBlank { PoolOpsCoreUpgradeReadiness.CORE_RECOMMENDED_VERSION }
                )
                val forkHeight = upgradeObj?.optLong("activation_block_height", -1L)
                    ?.takeIf { it > 0L }
                    ?: PoolOpsCoreUpgradeReadiness.CORE_V150_MAINNET_FORK_HEIGHT
                val explicitBlocksRem = upgradeObj
                    ?.takeIf { it.has("blocks_remaining") && !it.isNull("blocks_remaining") }
                    ?.optLong("blocks_remaining", -1L)
                    ?.takeIf { it >= 0L }
                val computedBlocksRem = explicitBlocksRem ?: if (bestBlockHeightVal > 0L) {
                    (forkHeight - bestBlockHeightVal).coerceAtLeast(0L)
                } else {
                    null
                }
                val supportedRange = upgradeObj?.optCleanString("supported_core_range").orEmpty()
                    .ifBlank { PoolOpsCoreUpgradeReadiness.SUPPORTED_CORE_RANGE }
                val compatStatusRaw = upgradeObj?.optCleanString("compatibility_status").orEmpty()
                    .ifBlank { PoolOpsCoreUpgradeReadiness.classifyCoreCompatibility(installedVersionStr) }
                val requiresPoolOpsUpdate = when {
                    upgradeObj != null && upgradeObj.has("requires_poolops_update") && !upgradeObj.isNull("requires_poolops_update") ->
                        upgradeObj.optBoolean("requires_poolops_update", false)
                    else -> compatStatusRaw.equals(
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER,
                        ignoreCase = true
                    ) || compatStatusRaw.equals(
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED,
                        ignoreCase = true
                    )
                }
                val daemonVersionSkew = upgradeObj?.optBoolean("daemon_version_skew", false) ?: false
                val daemonVersionSkewCritical = upgradeObj?.optBoolean("daemon_version_skew_critical", false) ?: false
                val explicitReadyFlag: Boolean? = if (
                    upgradeObj != null && upgradeObj.has("is_core_v150_compatible") && !upgradeObj.isNull("is_core_v150_compatible")
                ) {
                    upgradeObj.optBoolean("is_core_v150_compatible", false)
                } else {
                    null
                }
                val blockedByCompatOrSkew = daemonVersionSkewCritical ||
                    requiresPoolOpsUpdate ||
                    compatStatusRaw.equals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER, ignoreCase = true) ||
                    compatStatusRaw.equals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED, ignoreCase = true) ||
                    compatStatusRaw.equals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UPGRADE_REQUIRED, ignoreCase = true)
                val isReady = if (blockedByCompatOrSkew) {
                    false
                } else {
                    explicitReadyFlag ?: inferredAtLeastV150 ?: compatStatusRaw.equals(
                        PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_COMPATIBLE,
                        ignoreCase = true
                    )
                }
                val upgradeReq = when {
                    upgradeObj != null && upgradeObj.has("upgrade_required") && !upgradeObj.isNull("upgrade_required") ->
                        upgradeObj.optBoolean("upgrade_required", !isReady)
                    compatStatusRaw.equals(PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER, ignoreCase = true) ||
                        requiresPoolOpsUpdate -> false
                    else -> !isReady
                }
                val resolvedCompatStatus = compatStatusRaw.ifBlank {
                    when {
                        requiresPoolOpsUpdate -> PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER
                        isReady -> PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_COMPATIBLE
                        else -> PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UPGRADE_REQUIRED
                    }
                }
                val installedSemver = PoolOpsCoreUpgradeReadiness.parseSemver(installedVersionStr)
                val recommendedSemver = PoolOpsCoreUpgradeReadiness.parseSemver(recommendedVer)
                val statusLbl = upgradeObj?.optCleanString("status").orEmpty().ifBlank {
                    when {
                        daemonVersionSkewCritical -> "DAEMON VERSION SKEW CRITICAL"
                        resolvedCompatStatus.equals(
                            PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_PRERELEASE_BLOCKED,
                            ignoreCase = true
                        ) -> "PRERELEASE CORE BLOCKED"
                        resolvedCompatStatus.equals(
                            PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UNSUPPORTED_NEWER,
                            ignoreCase = true
                        ) || requiresPoolOpsUpdate -> "POOLOPS UPDATE REQUIRED"
                        resolvedCompatStatus.equals(
                            PoolOpsCoreUpgradeReadiness.COMPAT_STATUS_UPGRADE_REQUIRED,
                            ignoreCase = true
                        ) || upgradeReq -> "UPGRADE TO v$recommendedVer REQUIRED"
                        isReady -> when {
                            installedSemver != null && recommendedSemver != null && installedSemver < recommendedSemver ->
                                "CORE v${installedSemver.versionString} COMPATIBLE (v$recommendedVer AVAILABLE)"
                            installedSemver != null ->
                                "CORE v${installedSemver.versionString} READY"
                            else -> "CORE v1.5.x COMPATIBLE"
                        }
                        else -> "UPGRADE TO v$recommendedVer REQUIRED"
                    }
                }
                val headlineStr = upgradeObj?.optCleanString("headline").orEmpty()
                val detailStr = upgradeObj?.optCleanString("detail").orEmpty()
                val rawWarning = upgradeObj?.optCleanString("warning").orEmpty()
                    .ifBlank { detailStr }
                val warningMsg = if (rawWarning.equals(headlineStr, ignoreCase = true)) "" else rawWarning
                PoolOpsCoreUpgradeReadiness(
                    targetVersion = targetVer,
                    recommendedVersion = recommendedVer,
                    installedVersion = installedVersionStr,
                    nodeDaemonVersion = nodeDaemonVerStr,
                    walletDaemonVersion = walletDaemonVerStr,
                    consensusForkHeight = forkHeight,
                    blocksRemaining = computedBlocksRem,
                    isNodeReady = isReady,
                    upgradeRequired = upgradeReq,
                    statusLabel = statusLbl,
                    warningMessage = warningMsg,
                    detail = detailStr,
                    supportedCoreRange = supportedRange,
                    compatibilityStatus = resolvedCompatStatus,
                    requiresPoolOpsUpdate = requiresPoolOpsUpdate,
                    daemonVersionSkew = daemonVersionSkew,
                    daemonVersionSkewCritical = daemonVersionSkewCritical,
                    headline = headlineStr
                )
            } else {
                null
            }

            return PoolOpsHealthSnapshot(
                schemaVersion = obj.optInt("schema_version", 1),
                timestampMs = obj.optLong("timestamp_ms", System.currentTimeMillis()),
                nodeId = obj.optCleanString("node_id", fallbackNodeId).ifBlank { fallbackNodeId },
                network = networkStr,
                nodeVersion = nodeVersionStr,
                poolopsVersion = obj.optCleanString("poolops_version"),
                sync = PoolOpsSyncTelemetry(
                    isSynced = isSyncedVal,
                    syncProgressPct = syncProgressVal,
                    isInitialBlockDownload = isIbdVal,
                    bestBlockHeight = bestBlockHeightVal,
                    bestBlockId = syncObj?.optCleanString("best_block_id").orEmpty(),
                    bestBlockTimestampSec = syncObj?.optLong("best_block_timestamp_sec", 0L) ?: 0L,
                    tipLagSeconds = syncObj?.optLong("tip_lag_seconds", 0L) ?: 0L,
                    peerCount = syncObj?.optInt("peer_count", 0) ?: 0
                ),
                staking = PoolOpsStakingTelemetry(
                    stakingEnabled = stakingObj?.optBoolean("staking_enabled", false) ?: false,
                    activePoolsOperated = stakingObj?.optInt("active_pools_operated", 0) ?: 0,
                    walletLocked = stakingObj?.optBoolean("wallet_locked", false) ?: false,
                    lastBlockProducedHeight = stakingObj?.optLong("last_block_produced_height", 0L) ?: 0L,
                    lastBlockProducedAtMs = stakingObj?.optLong("last_block_produced_at_ms", 0L) ?: 0L,
                    blocksProduced24h = stakingObj?.optInt("blocks_produced_24h", 0) ?: 0,
                    blocksProduced7d = stakingObj?.optInt("blocks_produced_7d", 0) ?: 0,
                    blocksProduced30d = stakingObj?.optInt("blocks_produced_30d", 0) ?: 0,
                    expectedBlocks7d = stakingObj?.optDouble("expected_blocks_7d", 0.0)?.takeIf { it.isFinite() } ?: 0.0,
                    uptimeSeconds = stakingObj?.optLong("uptime_seconds", 0L) ?: 0L
                ),
                status = PoolOpsNodeStatus.fromWire(obj.optCleanString("status", "OFFLINE")),
                latencyMs = latencyMs,
                telemetry = parsedTelemetry,
                upgradeReadiness = parsedUpgradeReadiness
            )
        }

        fun parsePoolsJson(rawJson: String): List<PoolOpsPoolSnapshot> =
            parsePoolsPayloadJson(rawJson).pools

        fun parsePoolsPayloadJson(rawJson: String): PoolOpsPoolsPayload {
            val root = JSONObject(rawJson)
            val observedBlockTimeSec = root.optDouble("observed_avg_block_time_sec", 120.0)
                .takeIf { it.isFinite() && it in 30.0..600.0 } ?: 120.0
            val arr = root.optJSONArray("pools")
            val pools = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val poolId = o.optCleanString("pool_id")
                        if (poolId.isEmpty()) continue
                        val flagsArr = o.optJSONArray("health_flags")
                        val flags = buildList {
                            if (flagsArr != null) {
                                for (j in 0 until flagsArr.length()) {
                                    if (flagsArr.isNull(j)) continue
                                    val f = flagsArr.optString(j, "").trim()
                                    if (f.isNotEmpty() && !f.equals("null", ignoreCase = true)) add(f)
                                }
                            }
                        }
                        val unbondStart = if (o.has("unbonding_start_height") && !o.isNull("unbonding_start_height")) {
                            o.optLong("unbonding_start_height", -1L).takeIf { it > 0L }
                        } else null
                        val unbondTotal = o.optLong("unbonding_total_blocks", 7_200L).takeIf { it > 0L } ?: 7_200L
                        val unbondRem = o.optLong("unbonding_blocks_remaining", 0L).coerceAtLeast(0L)
                        val unbondUnlock = if (o.has("unbonding_unlock_height") && !o.isNull("unbonding_unlock_height")) {
                            o.optLong("unbonding_unlock_height", -1L).takeIf { it > 0L }
                        } else unbondStart?.let { it + unbondTotal }
                        val unbondEta = o.optLong("unbonding_eta_seconds", -1L).takeIf { it >= 0L }
                            ?: if (unbondRem > 0L) (unbondRem * MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC).toLong() else 0L
                        add(
                            PoolOpsPoolSnapshot(
                                poolId = poolId,
                                poolName = o.optCleanString("pool_name", poolId.take(14)),
                                role = o.optCleanString("role", "OPERATED"),
                                operatorAddress = o.optCleanString("operator_address"),
                                decommissionDestination = o.optCleanString("decommission_destination"),
                                vrfPublicKey = o.optCleanString("vrf_public_key"),
                                isDecommissioned = o.optBoolean("is_decommissioned", false),
                                statusLabel = o.optCleanString("status_label"),
                                totalStakedMl = o.optDouble("total_staked_ml", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                operatorPledgeMl = o.optDouble("operator_pledge_ml", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                delegatedBalanceMl = o.optDouble("delegated_balance_ml", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                marginPercent = o.optDouble("margin_percent", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                costPerBlockMl = o.optDouble("cost_per_block_ml", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                effectiveApyPercent = o.optDouble("effective_apy_percent", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                saturationPercent = o.optDouble("saturation_percent", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                delegatorCount = o.optInt("delegator_count", 0),
                                blocksProduced24h = o.optInt("blocks_produced_24h", 0).coerceAtLeast(0),
                                blocksProduced7d = o.optInt("blocks_produced_7d", 0).coerceAtLeast(0),
                                blocksProduced30d = o.optInt("blocks_produced_30d", 0).coerceAtLeast(0),
                                blocksSignedTotal = o.optInt("blocks_signed_total", 0).coerceAtLeast(0),
                                rewardsEarned24hMl = o.optDouble("rewards_earned_24h_ml", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                lastParameterChangeHeight = o.optLong("last_parameter_change_height", 0L),
                                healthFlags = flags,
                                unbondingStartHeight = unbondStart,
                                unbondingBlocksRemaining = unbondRem,
                                unbondingTotalBlocks = unbondTotal,
                                unbondingUnlockHeight = unbondUnlock,
                                unbondingEtaSeconds = unbondEta,
                                isAutoFillTarget = o.optBoolean("is_auto_fill_target", false),
                                harvestedOutMl = o.optDouble("harvested_out_ml", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                                lastHarvestOutAt = o.optCleanString("last_harvest_out_at"),
                                maturingOutMl = o.optDouble("maturing_out_ml", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                                autoFilledInMl = o.optDouble("auto_filled_in_ml", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                                lastAutoFillInAt = o.optCleanString("last_auto_fill_in_at"),
                                netAutoFillFlowMl = o.optDouble("net_auto_fill_flow_ml", 0.0).takeIf { it.isFinite() } ?: 0.0
                            )
                        )
                    }
                }
            }
            val delgArr = root.optJSONArray("unbonding_delegations")
            val unbondingDelegations = buildList {
                if (delgArr != null) {
                    for (i in 0 until delgArr.length()) {
                        val o = delgArr.optJSONObject(i) ?: continue
                        val id = o.optCleanString("id")
                        if (id.isEmpty()) continue
                        val total = o.optLong("total_blocks", 7_200L).takeIf { it > 0L } ?: 7_200L
                        val rem = o.optLong("blocks_remaining", 0L).coerceAtLeast(0L)
                        val startH = if (o.has("start_height") && !o.isNull("start_height")) {
                            o.optLong("start_height", -1L).takeIf { it > 0L }
                        } else null
                        val unlockH = if (o.has("unlock_height") && !o.isNull("unlock_height")) {
                            o.optLong("unlock_height", -1L).takeIf { it > 0L }
                        } else startH?.let { it + total }
                        val etaSec = o.optLong("eta_seconds", -1L).takeIf { it >= 0L }
                            ?: if (rem > 0L) (rem * MINTLAYER_PROTOCOL_TARGET_BLOCK_TIME_SEC).toLong() else 0L
                        add(
                            PoolOpsUnbondingDelegationSnapshot(
                                id = id,
                                kind = o.optCleanString("kind", "delegation_unstake"),
                                status = o.optCleanString("status", "UNBONDING_LOCK"),
                                poolId = o.optCleanString("pool_id"),
                                poolLabel = o.optCleanString("pool_label"),
                                delegationId = o.optCleanString("delegation_id"),
                                amountMl = o.optDouble("amount_ml", 0.0).takeIf { it.isFinite() } ?: 0.0,
                                destinationAddress = o.optCleanString("destination_address"),
                                txHash = o.optCleanString("tx_hash"),
                                startHeight = startH,
                                totalBlocks = total,
                                blocksRemaining = rem,
                                unlockHeight = unlockH,
                                etaSeconds = etaSec,
                                startedAt = o.optCleanString("started_at"),
                                maturedAt = o.optCleanString("matured_at"),
                                pendingMempool = o.optBoolean("pending_mempool", false)
                            )
                        )
                    }
                }
            }
            return PoolOpsPoolsPayload(
                pools = pools,
                unbondingDelegations = unbondingDelegations,
                observedAvgBlockTimeSec = observedBlockTimeSec
            )
        }

        fun parseSseEventJson(
            rawData: String,
            frameId: String = "",
            frameEvent: String = ""
        ): PoolOpsSseEvent? {
            return runCatching {
                val o = JSONObject(rawData)
                val evType = o.optCleanString("event_type", frameEvent.trim())
                if (evType.isEmpty()) return null
                val evId = o.optCleanString("event_id", frameId.trim()).ifBlank { "${evType}_${System.currentTimeMillis()}" }
                PoolOpsSseEvent(
                    schemaVersion = o.optInt("schema_version", 1),
                    eventId = evId,
                    eventType = evType,
                    severity = o.optCleanString("severity", "INFO"),
                    timestampMs = o.optLong("timestamp_ms", System.currentTimeMillis()),
                    poolId = o.optCleanString("pool_id"),
                    walletAddress = o.optCleanString("wallet_address"),
                    delegationId = o.optCleanString("delegation_id"),
                    txHash = o.optCleanString("tx_hash"),
                    direction = o.optCleanString("direction"),
                    amountMl = o.optDouble("amount_ml", 0.0).takeIf { it.isFinite() } ?: 0.0,
                    previousValue = if (o.has("previous_value") && !o.isNull("previous_value")) {
                        o.optDouble("previous_value", Double.NaN).takeIf { it.isFinite() }
                    } else null,
                    newValue = if (o.has("new_value") && !o.isNull("new_value")) {
                        o.optDouble("new_value", Double.NaN).takeIf { it.isFinite() }
                    } else null,
                    title = o.optCleanString("title", evType.replace('_', ' ').uppercase()),
                    message = o.optCleanString("message")
                )
            }.getOrNull()
        }

        fun parseWatchlistJson(rawJson: String): PoolOpsWatchlistBundle {
            // Tolerate UTF-8 BOM, zero-width spaces, and HTML/Unicode NBSP carried by Windows
            // Notepad / Edge / Phone Link Ctrl+V pastes into the watchlist JSON text field.
            val sanitizedJson = rawJson
                .replace("\uFEFF", "")
                .replace("\u200B", "")
                .replace("\u200C", "")
                .replace("\u200D", "")
                .replace("\u2060", "")
                .replace('\u00A0', ' ')
                .replace('\u2007', ' ')
                .replace('\u202F', ' ')
                .replace('\u3000', ' ')
                .trim()
            val root = JSONObject(sanitizedJson)
            val arr = root.optJSONArray("entries") ?: JSONArray()
            val entries = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optCleanString("identifier")
                    if (id.isEmpty()) continue
                    add(
                        PoolOpsWatchlistEntry(
                            identifier = id,
                            kind = o.optCleanString("kind", "WALLET_ADDRESS"),
                            nickname = o.optCleanString("nickname", id.take(14)),
                            category = o.optCleanString("category", "Staking Pool"),
                            notes = o.optCleanString("notes"),
                            alertsEnabled = o.optBoolean("alerts_enabled", true),
                            minAlertAmountMl = o.optDouble("min_alert_amount_ml", 5_000.0).takeIf { it.isFinite() } ?: 5_000.0
                        )
                    )
                }
            }
            return PoolOpsWatchlistBundle(
                schemaVersion = root.optInt("schema_version", 1),
                exportedAtMs = root.optLong("exported_at_ms", System.currentTimeMillis()),
                source = root.optCleanString("source", "ml-poolops"),
                network = root.optCleanString("network", "mainnet"),
                entries = entries
            )
        }

        fun serializeWatchlistJson(bundle: PoolOpsWatchlistBundle): String {
            val entriesArr = JSONArray()
            bundle.entries.forEach { e ->
                entriesArr.put(
                    JSONObject().apply {
                        put("identifier", e.identifier)
                        put("kind", e.kind)
                        put("nickname", e.nickname)
                        put("category", e.category)
                        put("notes", e.notes)
                        put("alerts_enabled", e.alertsEnabled)
                        put("min_alert_amount_ml", e.minAlertAmountMl)
                    }
                )
            }
            return JSONObject().apply {
                put("schema_version", bundle.schemaVersion)
                put("exported_at_ms", bundle.exportedAtMs)
                put("source", bundle.source)
                put("network", bundle.network)
                put("entries", entriesArr)
            }.toString(2)
        }

        /**
         * Strictly sanitizes SSE `Last-Event-ID` values to printable ASCII (`0x21..0x7E`, max 256 chars)
         * so malformed server-provided IDs can never throw `IllegalArgumentException` inside OkHttp headers.
         */
        fun sanitizeSseLastEventId(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            val sb = StringBuilder(minOf(trimmed.length, 256))
            for (ch in trimmed) {
                if (ch.code in 0x21..0x7E) {
                    sb.append(ch)
                    if (sb.length >= 256) break
                }
            }
            return sb.toString()
        }

        internal data class BoundedSseLine(
            val line: String,
            val truncated: Boolean
        )

        /**
         * Reads a single SSE line bounded to [maxChars] characters in memory (with a hard drain ceiling
         * of `4 * maxChars` without a newline) to prevent OOM DoS from unbounded SSE frames.
         */
        internal fun readBoundedSseLine(
            reader: BufferedReader,
            maxChars: Int = MAX_SSE_EVENT_BYTES
        ): BoundedSseLine? {
            val safeMax = maxChars.coerceAtLeast(1)
            val hardDrainCap = maxOf(safeMax * 4, MAX_SSE_EVENT_BYTES * 4)
            val sb = StringBuilder(minOf(safeMax, 256))
            var sawAnyChar = false
            var truncated = false
            var totalChars = 0
            while (true) {
                val ch = reader.read()
                if (ch == -1) {
                    return if (!sawAnyChar) null else BoundedSseLine(sb.toString(), truncated)
                }
                sawAnyChar = true
                if (ch == '\n'.code) {
                    return BoundedSseLine(sb.toString(), truncated)
                }
                if (ch == '\r'.code) {
                    reader.mark(1)
                    val next = reader.read()
                    if (next != -1 && next != '\n'.code) {
                        reader.reset()
                    }
                    return BoundedSseLine(sb.toString(), truncated)
                }
                totalChars++
                if (totalChars > hardDrainCap) {
                    throw java.io.IOException("PoolOps SSE line exceeded hard safety cap ($hardDrainCap chars without newline)")
                }
                if (sb.length < safeMax) {
                    sb.append(ch.toChar())
                } else {
                    truncated = true
                }
            }
        }
    }
}
