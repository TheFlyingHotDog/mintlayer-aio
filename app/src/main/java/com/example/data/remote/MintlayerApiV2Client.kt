package com.example.data.remote

import com.example.data.model.MintlayerBech32mCodec
import com.example.data.model.MintlayerNetwork
import com.example.data.model.Mls01TokenBalance
import com.example.poolops.PoolOpsTransportGuard
import com.example.util.BoundedLruMap
import com.example.util.SharedNetworkPool
import com.example.util.optCleanString
import com.example.util.readBoundedUtf8
import java.io.BufferedReader
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Dedicated Mintlayer Mainnet API v2 client (`https://api-server.mintlayer.org/api/v2`)
 * engineered for strict atom-exact (`10^11` atoms = 1 ML) reconciliation across:
 *  - `GET /address/{address}`
 *  - `GET /address/{address}/spendable-utxos`
 *  - `GET /address/{address}/all-utxos`
 *  - `GET /token/{token_id}`
 *  - `GET /chain/tip`
 *
 * Key guarantees:
 *  1. Outpoint-aware set difference (`AllOutpoints \ SpendableOutpoints`) prevents double-counting
 *     and classifies `LockThenTransfer`, `Htlc`, and `CreateStakePool`/`ProduceBlockFromStake` locks.
 *  2. Automatic block-tip skew detection & atomic re-read when a new block lands mid-query between
 *     `/spendable-utxos` and `/all-utxos`.
 *  3. Exact `BigInteger` / `BigDecimal` math for native ML coins and MLS-01 `TokenV1` UTXOs.
 *  4. Upfront Mainnet-only guard rejecting Testnet (`tmt1...`) identifiers.
 */
class MintlayerApiV2Client(
    private val config: MintlayerApiV2Config = MintlayerApiV2Config(),
    httpClient: OkHttpClient? = null
) {
    private val client: OkHttpClient = httpClient ?: SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout((config.connectTimeoutMs + config.readTimeoutMs).coerceAtLeast(35_000L), TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Dedicated non-idempotent broadcast client: never silently retries a timed-out POST.
    private val broadcastClient: OkHttpClient = client.newBuilder()
        .connectTimeout(config.connectTimeoutMs.coerceAtMost(12_000L), TimeUnit.MILLISECONDS)
        .readTimeout(20_000L, TimeUnit.MILLISECONDS)
        .callTimeout(25_000L, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // SSRF-hardened DNS resolver for untrusted off-chain token metadata URIs:
    // rejects localhost, RFC1918 LAN, Tailscale CGNAT, link-local, multicast, and ULA targets.
    private val publicOnlyDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val cleanHost = hostname.trim()
            if (cleanHost.isBlank() || PoolOpsTransportGuard.isPrivateOrTailscaleHost(cleanHost)) {
                throw UnknownHostException("Blocked non-public token metadata host: $cleanHost")
            }
            val resolved = Dns.SYSTEM.lookup(cleanHost)
            val publicOnly = resolved.filter { addr ->
                !addr.isAnyLocalAddress &&
                    !addr.isLoopbackAddress &&
                    !addr.isLinkLocalAddress &&
                    !addr.isSiteLocalAddress &&
                    !addr.isMulticastAddress &&
                    !PoolOpsTransportGuard.isPrivateOrTailscaleHost(addr.hostAddress.orEmpty())
            }
            if (publicOnly.isEmpty()) {
                throw UnknownHostException("Token metadata host resolved only to non-public IP: $cleanHost")
            }
            return publicOnly
        }
    }

    private val metadataHttpClient: OkHttpClient = client.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .dns(publicOnlyDns)
        .connectTimeout(config.connectTimeoutMs.coerceAtMost(3_500L), TimeUnit.MILLISECONDS)
        .readTimeout(config.readTimeoutMs.coerceAtMost(3_500L), TimeUnit.MILLISECONDS)
        .callTimeout(6_000L, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    private val tokenMetadataCache = BoundedLruMap<String, Mls01TokenMetadata>(maxEntries = 256)
    private val resolvedLogoCache = BoundedLruMap<String, String>(maxEntries = 256)
    private val confirmedTxDetailCache = BoundedLruMap<String, String>(maxEntries = 300)
    private val blockHeightByIdCache = BoundedLruMap<String, Long>(maxEntries = 512)
    // Cap concurrent blocking HTTP calls across parallel HD scans so burst waves stay below Core/Cloudflare 429 limits.
    private val inFlightApiSemaphore = Semaphore(permits = 8)

    private data class HttpPayload(
        val httpStatus: Int,
        val body: String?,
        val retryAfterMs: Long? = null
    ) {
        val isSuccess: Boolean get() = httpStatus in 200..299 && !body.isNullOrBlank()
    }

    private data class RawAddressSummarySnapshot(
        val httpStatus: Int,
        val succeeded: Boolean,
        val liquidAtoms: BigInteger = BigInteger.ZERO,
        val lockedAtoms: BigInteger = BigInteger.ZERO,
        val txHistoryIds: List<String> = emptyList(),
        val summaryTokens: List<Mls01TokenBalance> = emptyList(),
        val isTxHistoryTruncated: Boolean = false,
        val errorDetail: String? = null
    )

    private data class RawUtxoEndpointSnapshot(
        val httpStatus: Int,
        val succeeded: Boolean,
        val parsedUtxos: List<MintlayerParsedUtxo> = emptyList(),
        val allCarryExplicitOutpoints: Boolean = false,
        val isTruncated: Boolean = false,
        val errorDetail: String? = null
    ) {
        val coinUtxos: List<MintlayerParsedUtxo>
            get() = parsedUtxos.filter { !it.isTokenV1 && it.coinAtoms > BigInteger.ZERO }
        val tokenUtxos: List<MintlayerParsedUtxo>
            get() = parsedUtxos.filter { it.isTokenV1 && it.tokenId.isNotBlank() }
        val coinAtomsSum: BigInteger
            get() = coinUtxos.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
    }

    internal fun buildApiUrl(
        vararg pathSegments: String,
        queryParams: Map<String, String> = emptyMap()
    ): HttpUrl? {
        val base = config.normalizedBaseUrl.toHttpUrlOrNull() ?: return null
        if (!base.isHttps) return null
        if (base.username.isNotEmpty() || base.password.isNotEmpty()) return null
        val builder = base.newBuilder()
        for (rawSeg in pathSegments) {
            val seg = rawSeg.trim()
            if (seg.isEmpty() ||
                seg == "." ||
                seg == ".." ||
                seg.contains('/') ||
                seg.contains('\\') ||
                seg.contains('?') ||
                seg.contains('#')
            ) {
                return null
            }
            builder.addPathSegment(seg)
        }
        for ((k, v) in queryParams) {
            builder.addQueryParameter(k, v)
        }
        val built = builder.build()
        return if (built.isHttps) built else null
    }

    /**
     * Fetches the current Mintlayer Mainnet chain tip height (`GET /chain/tip`).
     */
    suspend fun fetchChainTipHeight(): Long? = withContext(Dispatchers.IO) {
        val url = buildApiUrl("chain", "tip") ?: return@withContext null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext null
        runCatching {
            val json = JSONObject(payload.body!!)
            val h = json.optLong("block_height", -1L)
            if (h >= 0L) h else null
        }.getOrNull()
    }

    /**
     * Blocking variant of [fetchChainTipHeight] for synchronous repository scan pipelines.
     */
    fun fetchChainTipHeightBlocking(): Long? {
        val url = buildApiUrl("chain", "tip") ?: return null
        val payload = executeGetBlocking(url)
        if (!payload.isSuccess) return null
        return runCatching {
            val json = JSONObject(payload.body!!)
            val h = json.optLong("block_height", -1L)
            if (h >= 0L) h else null
        }.getOrNull()
    }

    /**
     * Resolves and caches MLS-01 fungible token metadata (`GET /token/{token_id}`),
     * including `token_ticker` and `number_of_decimals` for exact `TokenV1` atom scaling.
     */
    suspend fun resolveTokenMetadata(tokenId: String): Mls01TokenMetadata = withContext(Dispatchers.IO) {
        resolveTokenMetadataBlocking(tokenId)
    }

    internal fun peekCachedTokenMetadata(tokenId: String): Mls01TokenMetadata? {
        val clean = tokenId.trim().lowercase()
        if (clean.isBlank()) return null
        return tokenMetadataCache[clean]
    }

    internal fun resolveTokenMetadataBlocking(
        tokenId: String,
        fetchLogo: Boolean = true
    ): Mls01TokenMetadata {
        val clean = tokenId.trim()
        if (clean.isBlank()) {
            return Mls01TokenMetadata(tokenId = "", symbol = "", numberOfDecimals = 0)
        }
        val cacheKey = clean.lowercase()
        val cached = tokenMetadataCache[cacheKey]
        if (cached != null) {
            if (!fetchLogo ||
                cached.iconUrl.isNotBlank() ||
                cached.metadataUri.isBlank() ||
                resolvedLogoCache.containsKey(cached.metadataUri.trim())
            ) {
                return cached
            }
            val resolvedIcon = resolveMls01LogoUrl(cached.metadataUri)
            val upgraded = if (resolvedIcon.isNotBlank()) cached.copy(iconUrl = resolvedIcon) else cached
            tokenMetadataCache[cacheKey] = upgraded
            return upgraded
        }

        val tokenUrl = buildApiUrl("token", clean)
        val payload = if (tokenUrl != null) executeGetBlocking(tokenUrl) else HttpPayload(0, null)
        if (payload.isSuccess) {
            runCatching {
                val json = JSONObject(payload.body!!)
                val ticker = json.optJSONObject("token_ticker")?.optCleanString("string")
                    ?.ifBlank { json.optCleanString("token_ticker") }
                    ?.ifBlank { json.optCleanString("symbol") }
                    .orEmpty()
                    .let { if (it.startsWith("{")) "" else it }
                val decimals = json.optInt("number_of_decimals", -1).let {
                    if (it in 0..18) it else 11
                }
                val isLocked = json.optBoolean("is_locked", false)
                val metadataUri = extractMetadataUriFromTokenJson(json)
                val resolvedIconUrl = if (metadataUri.isNotBlank()) {
                    if (fetchLogo) resolveMls01LogoUrl(metadataUri)
                    else resolvedLogoCache[metadataUri.trim()].orEmpty()
                } else {
                    ""
                }
                val meta = Mls01TokenMetadata(
                    tokenId = clean,
                    symbol = ticker,
                    numberOfDecimals = decimals,
                    isLocked = isLocked,
                    metadataUri = metadataUri,
                    iconUrl = resolvedIconUrl
                )
                if (ticker.isNotBlank() || json.has("number_of_decimals")) {
                    tokenMetadataCache[cacheKey] = meta
                }
                return meta
            }
        }
        return Mls01TokenMetadata(tokenId = clean, symbol = "", numberOfDecimals = 11)
    }

    internal fun extractMetadataUriFromTokenJson(json: JSONObject): String {
        val uriObj = json.optJSONObject("metadata_uri")
        if (uriObj != null) {
            val strVal = uriObj.optCleanString("string")
            if (strVal.isNotBlank()) return strVal
            val hexVal = uriObj.optCleanString("hex")
            if (hexVal.isNotBlank()) {
                val decoded = decodeHexToUtf8OrEmpty(hexVal)
                if (decoded.isNotBlank()) return decoded
            }
            return ""
        }
        val flatVal = json.optCleanString("metadata_uri")
        return if (flatVal.startsWith("{")) "" else flatVal
    }

    /**
     * Resolves an off-chain MLS-01 `metadata_uri` into a concrete HTTP(S) token icon URL.
     * Supports:
     *  - Off-chain MLS-01 JSON documents (`logo_uri`, `icon`, `image`, `logoURI`, `logo`)
     *  - Direct image URIs (`.png`, `.svg`, `.webp`, `.jpg`, `.jpeg` or image MIME types)
     *  - Multi-gateway IPFS fallback (`w3s.link`, `dweb.link`, `ipfs.io`) for `ipfs://` and `/ipfs/<CID>`
     *  - Negative caching for empty or HTML pages (e.g., `example.com`) to prevent repeat fetches
     */
    internal fun resolveMls01LogoUrl(rawMetadataUri: String): String {
        val trimmed = rawMetadataUri.trim()
        if (trimmed.isBlank()) return ""
        resolvedLogoCache[trimmed]?.let { return it }

        val pathBeforeQuery = trimmed.substringBefore('?').substringBefore('#').lowercase()
        if (pathBeforeQuery.endsWith(".html") || pathBeforeQuery.endsWith(".htm")) {
            resolvedLogoCache[trimmed] = ""
            return ""
        }

        // Direct image extension shortcut (avoid downloading binary image bytes just to verify)
        if (hasDirectImageExtension(pathBeforeQuery)) {
            val normalizedImg = normalizeTokenImageUri(trimmed)
            resolvedLogoCache[trimmed] = normalizedImg
            return normalizedImg
        }

        val candidates = expandMetadataCandidateUrls(trimmed)
        if (candidates.isEmpty()) {
            resolvedLogoCache[trimmed] = ""
            return ""
        }

        for (candidateUrl in candidates) {
            try {
                val req = Request.Builder()
                    .url(candidateUrl)
                    .header("Accept", "application/json, image/*;q=0.9, */*;q=0.5")
                    .header("User-Agent", "MintlayerSurveillance-ApiV2Client/2.0")
                    .build()
                var authoritativeEmptyDocument = false
                var resolvedIcon = ""
                metadataHttpClient.newCall(req).execute().use { resp ->
                    if (resp.code in 200..299) {
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        if (contentType.startsWith("image/")) {
                            resolvedIcon = normalizeTokenImageUri(candidateUrl)
                        } else if (contentType.contains("text/html")) {
                            authoritativeEmptyDocument = true
                        } else {
                            val rawBody = resp.body.readBoundedUtf8(maxBytes = 256 * 1024)?.trim().orEmpty()
                            when {
                                rawBody.startsWith("{") -> {
                                    val manifest = runCatching { JSONObject(rawBody) }.getOrNull()
                                    val extracted = manifest?.let { extractLogoFieldFromManifest(it) }.orEmpty()
                                    if (extracted.isNotBlank()) {
                                        resolvedIcon = normalizeTokenImageUri(extracted, baseManifestUrl = candidateUrl)
                                    } else {
                                        authoritativeEmptyDocument = true
                                    }
                                }
                                rawBody.startsWith("<svg", ignoreCase = true) -> {
                                    resolvedIcon = normalizeTokenImageUri(candidateUrl)
                                }
                                rawBody.startsWith("<!doctype html", ignoreCase = true) ||
                                    rawBody.startsWith("<html", ignoreCase = true) -> {
                                    authoritativeEmptyDocument = true
                                }
                            }
                        }
                    }
                }
                if (resolvedIcon.isNotBlank()) {
                    resolvedLogoCache[trimmed] = resolvedIcon
                    return resolvedIcon
                }
                if (authoritativeEmptyDocument) {
                    resolvedLogoCache[trimmed] = ""
                    return ""
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Gateway timeout or error; continue to next candidate gateway
            }
        }

        resolvedLogoCache[trimmed] = ""
        return ""
    }

    private fun extractLogoFieldFromManifest(manifest: JSONObject): String {
        val candidateKeys = listOf("logo_uri", "icon", "image", "logoURI", "logo", "icon_url", "image_url")
        for (key in candidateKeys) {
            val nestedObj = manifest.optJSONObject(key)
            if (nestedObj != null) {
                val nestedStr = nestedObj.optCleanString("url")
                    .ifBlank { nestedObj.optCleanString("string") }
                    .ifBlank { nestedObj.optCleanString("uri") }
                if (nestedStr.isNotBlank() && !nestedStr.startsWith("{")) return nestedStr
            }
            val directStr = manifest.optCleanString(key)
            if (directStr.isNotBlank() && !directStr.startsWith("{")) return directStr
        }
        val propsObj = manifest.optJSONObject("properties")
        if (propsObj != null) {
            for (key in candidateKeys) {
                val pVal = propsObj.optCleanString(key)
                if (pVal.isNotBlank() && !pVal.startsWith("{")) return pVal
            }
        }
        return ""
    }

    private fun isSafePublicHttpsUrl(rawUrl: String): Boolean {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
        if (!parsed.isHttps) return false
        val host = parsed.host.trim().lowercase()
        if (host.isBlank() ||
            host == "localhost" ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.endsWith(".lan") ||
            host.startsWith("0.") ||
            host.startsWith("127.") ||
            host.startsWith("169.254.") ||
            host == "::" ||
            host == "::1"
        ) {
            return false
        }
        return !PoolOpsTransportGuard.isPrivateOrTailscaleHost(host)
    }

    internal fun expandMetadataCandidateUrls(rawUri: String): List<String> {
        val clean = rawUri.trim()
        if (clean.isBlank()) return emptyList()
        if (clean.startsWith("ipfs://", ignoreCase = true)) {
            val cidAndPath = clean.substring(7).removePrefix("ipfs/").trimStart('/')
            if (cidAndPath.isBlank()) return emptyList()
            return IPFS_GATEWAYS.map { gw -> "$gw/$cidAndPath" }
        }
        val ipfsPathIndex = clean.indexOf("/ipfs/", ignoreCase = true)
        if (ipfsPathIndex >= 0 && clean.startsWith("https://", ignoreCase = true)) {
            val cidAndPathWithQuery = clean.substring(ipfsPathIndex + 6).trimStart('/')
            if (cidAndPathWithQuery.isNotBlank()) {
                val list = LinkedHashSet<String>()
                // Only permit public HTTPS hosts; route ipfs.io through resilient gateways first.
                val isPublicIpfsIo = clean.contains("://ipfs.io/ipfs/", ignoreCase = true)
                val isCleanSafe = isSafePublicHttpsUrl(clean)
                if (!isPublicIpfsIo && isCleanSafe) {
                    list.add(clean)
                }
                IPFS_GATEWAYS.forEach { gw -> list.add("$gw/$cidAndPathWithQuery") }
                if (isCleanSafe) {
                    list.add(clean)
                }
                return list.toList()
            }
        }
        if (clean.startsWith("https://", ignoreCase = true) && isSafePublicHttpsUrl(clean)) {
            return listOf(clean)
        }
        return emptyList()
    }

    internal fun normalizeTokenImageUri(rawLogoUri: String, baseManifestUrl: String = ""): String {
        val clean = rawLogoUri.trim()
        if (clean.isBlank()) return ""
        val pathPart = clean.substringBefore('?').substringBefore('#').lowercase()
        if (pathPart.endsWith(".html") || pathPart.endsWith(".htm")) return ""

        if (clean.startsWith("ipfs://", ignoreCase = true)) {
            val cidAndPath = clean.substring(7).removePrefix("ipfs/").trimStart('/')
            return if (cidAndPath.isNotBlank()) "${IPFS_GATEWAYS.first()}/$cidAndPath" else ""
        }
        if (clean.startsWith("https://", ignoreCase = true) &&
            clean.contains("://ipfs.io/ipfs/", ignoreCase = true)
        ) {
            val afterIpfs = clean.substringAfter("/ipfs/", "").trimStart('/')
            if (afterIpfs.isNotBlank()) {
                return "${IPFS_GATEWAYS.first()}/$afterIpfs"
            }
        }
        if (clean.startsWith("https://", ignoreCase = true)) {
            return if (isSafePublicHttpsUrl(clean)) clean else ""
        }
        if (clean.startsWith("http://", ignoreCase = true)) {
            return ""
        }
        if (baseManifestUrl.startsWith("https://", ignoreCase = true) &&
            isSafePublicHttpsUrl(baseManifestUrl)
        ) {
            val baseDir = baseManifestUrl.substringBefore('?').substringBeforeLast('/', "")
            val rel = clean.removePrefix("./").trimStart('/')
            if (baseDir.isNotBlank() &&
                rel.isNotBlank() &&
                !rel.contains("..") &&
                hasDirectImageExtension(rel.lowercase())
            ) {
                val candidate = "$baseDir/$rel"
                if (isSafePublicHttpsUrl(candidate)) return candidate
            }
        }
        return ""
    }

    private fun hasDirectImageExtension(lowercasePath: String): Boolean {
        return lowercasePath.endsWith(".png") ||
            lowercasePath.endsWith(".svg") ||
            lowercasePath.endsWith(".webp") ||
            lowercasePath.endsWith(".jpg") ||
            lowercasePath.endsWith(".jpeg") ||
            lowercasePath.endsWith(".gif") ||
            lowercasePath.endsWith(".avif")
    }

    private fun decodeHexToUtf8OrEmpty(hex: String): String {
        val cleanHex = hex.removePrefix("0x").removePrefix("0X").trim()
        if (cleanHex.length < 8 || cleanHex.length % 2 != 0) return ""
        return runCatching {
            val bytes = ByteArray(cleanHex.length / 2)
            for (i in cleanHex.indices step 2) {
                val hi = Character.digit(cleanHex[i], 16)
                val lo = Character.digit(cleanHex[i + 1], 16)
                if (hi < 0 || lo < 0) return ""
                bytes[i / 2] = ((hi shl 4) + lo).toByte()
            }
            val decoded = String(bytes, Charsets.UTF_8).trim()
            if (decoded.all { it.code in 32..126 }) decoded else ""
        }.getOrDefault("")
    }

    /**
     * Reconciles a single Mintlayer Mainnet address across `/address/{addr}`,
     * `/address/{addr}/spendable-utxos`, and `/address/{addr}/all-utxos`.
     */
    suspend fun reconcileAddressAccounting(
        address: String,
        includeChainTip: Boolean = false
    ): AddressUtxoReconciliationReport = withContext(Dispatchers.IO) {
        reconcileAddressAccountingInternal(address = address, includeChainTip = includeChainTip, previousHint = null)
    }

    /**
     * Incremental delta-aware reconciliation for HD wallet refreshes: skips `/spendable-utxos`
     * and `/all-utxos` when `/address/{addr}` reports identical `transaction_history` and coin
     * balances for an address with no active locks/tokens, and avoids redundant `/spendable-utxos`
     * on cold zero-balance spent addresses whose `/all-utxos` array is empty.
     */
    suspend fun reconcileAddressAccountingWithHint(
        address: String,
        previousHint: PreviousAddressSyncHint? = null
    ): AddressUtxoReconciliationReport = withContext(Dispatchers.IO) {
        reconcileAddressAccountingInternal(
            address = address,
            includeChainTip = false,
            previousHint = previousHint
        )
    }

    /**
     * Blocking entry point for callers already executing inside a bounded IO worker pool.
     */
    fun reconcileAddressAccountingBlocking(address: String): AddressUtxoReconciliationReport {
        val clean = address.trim()
        val guardError = validateMainnetAddressGuard(clean)
        if (guardError != null) return guardError

        val summary = fetchAddressSummaryBlocking(clean)
        if (!summary.succeeded) {
            return buildFailureOrRejectedReport(clean, summary.httpStatus, summary.errorDetail)
        }
        if (summary.httpStatus == 404) {
            return AddressUtxoReconciliationReport(
                address = clean,
                status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                httpStatus = 404
            )
        }

        var spendable = fetchUtxoEndpointBlocking(clean, "spendable-utxos", defaultLocked = false)
        var all = fetchUtxoEndpointBlocking(clean, "all-utxos", defaultLocked = true)
        var finalSummary = summary
        var tipSkewRetried = false

        if (spendable.succeeded && all.succeeded && isTipSkewDetected(summary, spendable, all)) {
            tipSkewRetried = true
            val reSummary = fetchAddressSummaryBlocking(clean)
            val reSpendable = fetchUtxoEndpointBlocking(clean, "spendable-utxos", defaultLocked = false)
            val reAll = fetchUtxoEndpointBlocking(clean, "all-utxos", defaultLocked = true)
            if (reSummary.succeeded && reSummary.httpStatus in 200..299) {
                finalSummary = reSummary
            }
            if (reSpendable.succeeded) spendable = reSpendable
            if (reAll.succeeded) all = reAll
        }

        return assembleReconciliationReport(
            address = clean,
            summary = finalSummary,
            spendable = spendable,
            all = all,
            chainTipHeight = null,
            tipSkewRetried = tipSkewRetried
        )
    }

    private suspend fun reconcileAddressAccountingInternal(
        address: String,
        includeChainTip: Boolean,
        previousHint: PreviousAddressSyncHint? = null
    ): AddressUtxoReconciliationReport = coroutineScope {
        val clean = address.trim()
        val guardError = validateMainnetAddressGuard(clean)
        if (guardError != null) return@coroutineScope guardError

        val tipDeferred = if (includeChainTip) async { fetchChainTipHeight() } else null
        val summaryDeferred = async { fetchAddressSummarySuspend(clean) }
        val summary = summaryDeferred.await()

        if (!summary.succeeded) {
            return@coroutineScope buildFailureOrRejectedReport(clean, summary.httpStatus, summary.errorDetail)
        }
        if (summary.httpStatus == 404) {
            return@coroutineScope AddressUtxoReconciliationReport(
                address = clean,
                status = UtxoReconciliationStatus.UNINDEXED_ZERO_ADDRESS,
                httpStatus = 404,
                chainTipHeight = tipDeferred?.await()
            )
        }

        // Incremental Delta Fast-Path: when transaction_history & balances are unchanged, prior
        // snapshot was UTXO-cross-checked with matching non-HTLC coin outpoint sum, and no
        // locks/tokens require re-evaluation, reuse cached spendable outpoints with 0 UTXO calls.
        // Core v1.5.0: never skip live UTXO reconciliation when transaction_history is truncated at 1,000 rows.
        val hintCoinOutpoints = previousHint?.spendableAllOutpoints
            ?.filter { !it.isTokenV1 && !it.isHtlcContract() }
            .orEmpty()
        val hintCoinAtomsSum = hintCoinOutpoints.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
        if (previousHint != null &&
            previousHint.utxoCrossChecked &&
            !previousHint.hasLocksOrTokens &&
            !summary.isTxHistoryTruncated &&
            summary.httpStatus in 200..299 &&
            summary.txHistoryIds == previousHint.txHistoryIds &&
            summary.liquidAtoms == previousHint.liquidAtoms &&
            summary.lockedAtoms == previousHint.lockedAtoms &&
            summary.summaryTokens.isEmpty() &&
            (summary.liquidAtoms == BigInteger.ZERO || hintCoinAtomsSum == summary.liquidAtoms)
        ) {
            val hintSpendableAllClean = previousHint.spendableAllOutpoints.filter { !it.isHtlcContract() }
            return@coroutineScope AddressUtxoReconciliationReport(
                address = clean,
                status = UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH,
                httpStatus = summary.httpStatus,
                chainTipHeight = tipDeferred?.await(),
                liquidAtoms = summary.liquidAtoms,
                lockedAtoms = summary.lockedAtoms,
                summaryLiquidAtoms = summary.liquidAtoms,
                summaryLockedAtoms = summary.lockedAtoms,
                spendableCoinUtxoCount = hintCoinOutpoints.size,
                spendableOutpoints = hintCoinOutpoints,
                spendableAllOutpoints = hintSpendableAllClean,
                hasEmbeddedSpendableUtxos = true,
                transactionHistoryIds = summary.txHistoryIds,
                isTransactionHistoryTruncated = false
            )
        }

        // Cold Spent-Address Fast-Path: if /address summary reports 0 liquid, 0 locked, and no
        // summary tokens, query /all-utxos first — if empty [] (and not truncated), /spendable-utxos is guaranteed empty.
        var spendable: RawUtxoEndpointSnapshot
        var all: RawUtxoEndpointSnapshot
        if (summary.liquidAtoms == BigInteger.ZERO &&
            summary.lockedAtoms == BigInteger.ZERO &&
            summary.summaryTokens.isEmpty()
        ) {
            all = fetchUtxoEndpointSuspend(clean, "all-utxos", defaultLocked = true)
            spendable = if (all.succeeded && !all.isTruncated && all.parsedUtxos.isEmpty()) {
                RawUtxoEndpointSnapshot(
                    httpStatus = all.httpStatus,
                    succeeded = true,
                    parsedUtxos = emptyList(),
                    allCarryExplicitOutpoints = true,
                    isTruncated = false
                )
            } else {
                fetchUtxoEndpointSuspend(clean, "spendable-utxos", defaultLocked = false)
            }
        } else {
            // Parallel fetch of /spendable-utxos and /all-utxos
            val spendableDef = async { fetchUtxoEndpointSuspend(clean, "spendable-utxos", defaultLocked = false) }
            val allDef = async { fetchUtxoEndpointSuspend(clean, "all-utxos", defaultLocked = true) }
            spendable = spendableDef.await()
            all = allDef.await()
        }
        var finalSummary = summary
        var tipSkewRetried = false

        // Detect mid-block race/skew between /address, /spendable-utxos, and /all-utxos and re-read atomically
        if (spendable.succeeded && all.succeeded && isTipSkewDetected(summary, spendable, all)) {
            tipSkewRetried = true
            val reSumDef = async { fetchAddressSummarySuspend(clean) }
            val reSpDef = async { fetchUtxoEndpointSuspend(clean, "spendable-utxos", defaultLocked = false) }
            val reAllDef = async { fetchUtxoEndpointSuspend(clean, "all-utxos", defaultLocked = true) }
            val reSum = reSumDef.await()
            val reSp = reSpDef.await()
            val reAll = reAllDef.await()
            if (reSum.succeeded && reSum.httpStatus in 200..299) finalSummary = reSum
            if (reSp.succeeded) spendable = reSp
            if (reAll.succeeded) all = reAll
        }

        assembleReconciliationReport(
            address = clean,
            summary = finalSummary,
            spendable = spendable,
            all = all,
            chainTipHeight = tipDeferred?.await(),
            tipSkewRetried = tipSkewRetried
        )
    }

    private fun validateMainnetAddressGuard(clean: String): AddressUtxoReconciliationReport? {
        if (clean.isBlank() || MintlayerNetwork.isTestnetAddress(clean) || !MintlayerNetwork.isMainnetAddress(clean)) {
            return AddressUtxoReconciliationReport(
                address = clean,
                status = UtxoReconciliationStatus.REJECTED_NON_MAINNET_OR_MALFORMED,
                httpStatus = 400,
                diagnosticDetail = "Only Mintlayer Mainnet Bech32m addresses (mtc1..., mpkc1..., mshc1..., mptc1...) are permitted."
            )
        }
        if (config.enforceStrictBech32mChecksum) {
            val check = MintlayerBech32mCodec.validate(clean)
            if (!check.isValidMainnet) {
                return AddressUtxoReconciliationReport(
                    address = clean,
                    status = UtxoReconciliationStatus.REJECTED_NON_MAINNET_OR_MALFORMED,
                    httpStatus = 400,
                    diagnosticDetail = check.diagnosticMessage
                )
            }
        }
        return null
    }

    private fun buildFailureOrRejectedReport(
        address: String,
        httpStatus: Int,
        rawErrorDetail: String? = null
    ): AddressUtxoReconciliationReport {
        val status = if (httpStatus == 400) {
            UtxoReconciliationStatus.REJECTED_NON_MAINNET_OR_MALFORMED
        } else {
            UtxoReconciliationStatus.TRANSIENT_INDEXER_ERROR
        }
        val cleanErr = rawErrorDetail?.trim().orEmpty()
        val isCatchup = httpStatus == 503 && isCatchupInProgressBody(cleanErr)
        val detail = when {
            httpStatus == 400 -> "Mintlayer API v2 rejected the address syntax (HTTP 400)."
            isCatchup -> "Mintlayer API v2 is catching up / rescanning storage (HTTP 503 CatchupInProgress)."
            httpStatus == 503 -> "Mintlayer API v2 temporarily unavailable (HTTP 503)."
            httpStatus == 429 -> "Mintlayer API v2 rate-limited (HTTP 429 Too Many Requests)."
            else -> "Transient Mintlayer API v2 error (HTTP $httpStatus)."
        }
        return AddressUtxoReconciliationReport(
            address = address,
            status = status,
            httpStatus = httpStatus,
            diagnosticDetail = detail
        )
    }

    private fun MintlayerParsedUtxo.isHtlcContract(): Boolean =
        utxoType.equals("Htlc", ignoreCase = true) || lockType == MintlayerLockType.HTLC_CONTRACT

    private fun matchesAddress(utxo: MintlayerParsedUtxo, address: String): Boolean {
        if (utxo.isHtlcContract()) {
            if (utxo.destination.equals(address, ignoreCase = true) ||
                utxo.htlcSpendKey.equals(address, ignoreCase = true) ||
                utxo.htlcRefundKey.equals(address, ignoreCase = true)
            ) {
                return true
            }
            return utxo.destination.isBlank() &&
                utxo.htlcSpendKey.isBlank() &&
                utxo.htlcRefundKey.isBlank()
        }
        return utxo.destination.isBlank() || utxo.destination.equals(address, ignoreCase = true)
    }

    /**
     * Detects block-tip skew between `/spendable-utxos` and `/all-utxos`:
     *  - A spendable explicit outpoint is absent from `/all-utxos`
     *  - Spendable coin atoms or UTXO count exceed `/all-utxos`
     */
    private fun isTipSkewDetected(
        summary: RawAddressSummarySnapshot,
        spendable: RawUtxoEndpointSnapshot,
        all: RawUtxoEndpointSnapshot
    ): Boolean {
        // Core v1.5.0: when either UTXO listing is capped at 1,000 rows (`truncated: true`),
        // partial UTXO sums will legitimately be smaller than /address summary totals and
        // outpoint sets may differ — do not misclassify capped responses as block-tip skew.
        if (spendable.isTruncated || all.isTruncated) {
            return false
        }
        if (spendable.coinAtomsSum > all.coinAtomsSum) return true
        if (spendable.coinUtxos.size > all.coinUtxos.size) return true
        if (summary.succeeded && summary.httpStatus in 200..299) {
            val spendableNonHtlcCoinSum = spendable.coinUtxos
                .filter { !it.isHtlcContract() }
                .fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
            if (spendableNonHtlcCoinSum != summary.liquidAtoms &&
                spendable.coinAtomsSum != summary.liquidAtoms
            ) {
                return true
            }
        }
        if (spendable.allCarryExplicitOutpoints && all.allCarryExplicitOutpoints) {
            val allKeys = all.parsedUtxos.mapTo(HashSet()) { it.outpoint.canonicalKey }
            if (spendable.parsedUtxos.any { it.outpoint.canonicalKey !in allKeys }) {
                return true
            }
        }
        return false
    }

    private fun isTransientEndpointFailure(httpStatus: Int): Boolean =
        httpStatus == 0 || httpStatus == 408 || httpStatus == 429 || httpStatus >= 500

    private fun assembleReconciliationReport(
        address: String,
        summary: RawAddressSummarySnapshot,
        spendable: RawUtxoEndpointSnapshot,
        all: RawUtxoEndpointSnapshot,
        chainTipHeight: Long?,
        tipSkewRetried: Boolean
    ): AddressUtxoReconciliationReport {
        // Case 1: Both /spendable-utxos and /all-utxos succeeded -> full 3-way outpoint reconciliation
        if (spendable.succeeded && all.succeeded) {
            val anyUtxoTruncated = spendable.isTruncated || all.isTruncated
            val useExplicitOutpointDiff =
                !anyUtxoTruncated && spendable.allCarryExplicitOutpoints && all.allCarryExplicitOutpoints

            // HTLC UTXOs (including expired ones returned by /spendable-utxos) require dedicated
            // HTLC spend/refund witnesses and must NEVER leak into normal spendable balances/UTXOs.
            val spendableCoins = spendable.coinUtxos.filter {
                !it.isHtlcContract() && matchesAddress(it, address)
            }
            val allCoins = all.coinUtxos.filter {
                matchesAddress(it, address)
            }

            val lockedCoins: List<MintlayerParsedUtxo>
            val liquidAtoms: BigInteger
            val lockedAtoms: BigInteger
            val spendableCount: Int
            val lockedCount: Int

            if (anyUtxoTruncated) {
                // Core v1.5.0 safety: when /spendable-utxos or /all-utxos is truncated at 1,000 rows,
                // NEVER overwrite authoritative /address summary balances with partial sums and never
                // treat missing rows from a truncated /spendable-utxos list as locked UTXOs.
                val spendableKeys = spendableCoins.mapTo(HashSet()) { it.outpoint.canonicalKey }
                lockedCoins = if (!spendable.isTruncated && spendable.allCarryExplicitOutpoints && all.allCarryExplicitOutpoints) {
                    allCoins.filter { it.outpoint.canonicalKey !in spendableKeys }
                } else {
                    allCoins.filter { it.lockType != MintlayerLockType.NONE || it.isHtlcContract() }
                }
                val parsedSpendSum = spendableCoins.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
                val parsedLockSum = lockedCoins.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
                liquidAtoms = if (summary.liquidAtoms > BigInteger.ZERO || parsedSpendSum == BigInteger.ZERO) {
                    summary.liquidAtoms
                } else {
                    parsedSpendSum
                }
                lockedAtoms = if (summary.lockedAtoms > BigInteger.ZERO || parsedLockSum == BigInteger.ZERO) {
                    summary.lockedAtoms
                } else {
                    parsedLockSum
                }
                spendableCount = spendableCoins.size
                lockedCount = lockedCoins.size.coerceAtLeast(if (lockedAtoms > BigInteger.ZERO) 1 else 0)
            } else if (useExplicitOutpointDiff) {
                val spendableKeys = spendableCoins.mapTo(HashSet()) { it.outpoint.canonicalKey }
                lockedCoins = allCoins.filter { it.outpoint.canonicalKey !in spendableKeys }
                liquidAtoms = spendableCoins.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
                lockedAtoms = lockedCoins.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
                spendableCount = spendableCoins.size
                lockedCount = lockedCoins.size
            } else {
                liquidAtoms = spendableCoins.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
                val allCoinSum = allCoins.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
                lockedAtoms = (allCoinSum - liquidAtoms).max(BigInteger.ZERO)
                spendableCount = spendableCoins.size
                lockedCount = (allCoins.size - spendableCoins.size).coerceAtLeast(0)
                lockedCoins = allCoins.filter { it.lockType != MintlayerLockType.NONE || it.isHtlcContract() }
                    .let { explicitLocked ->
                        if (explicitLocked.size == lockedCount) explicitLocked
                        else allCoins.drop(spendableCoins.size.coerceAtMost(allCoins.size))
                    }
            }

            val htlcByKey = LinkedHashMap<String, MintlayerParsedUtxo>()
            all.parsedUtxos.asSequence()
                .filter { it.isHtlcContract() && matchesAddress(it, address) }
                .forEach { htlcByKey[it.outpoint.canonicalKey] = it }
            spendable.parsedUtxos.asSequence()
                .filter { it.isHtlcContract() && matchesAddress(it, address) }
                .forEach { htlcByKey.putIfAbsent(it.outpoint.canonicalKey, it) }
            val htlcOutpoints = htlcByKey.values.toList()

            var timelocks = 0
            var htlcs = 0
            var stakerLocks = 0
            for (lu in lockedCoins) {
                when (lu.lockType) {
                    MintlayerLockType.HTLC_CONTRACT -> htlcs++
                    MintlayerLockType.POOL_STAKER_LOCK -> stakerLocks++
                    MintlayerLockType.FOR_BLOCK_COUNT,
                    MintlayerLockType.FOR_SECONDS,
                    MintlayerLockType.UNTIL_HEIGHT,
                    MintlayerLockType.UNTIL_TIME,
                    MintlayerLockType.UNSPECIFIED_LOCK,
                    MintlayerLockType.NONE -> timelocks++
                }
            }
            if (htlcOutpoints.size > htlcs) {
                htlcs = htlcOutpoints.size
            }

            val reconciledTokens = reconcileTokenBalances(
                address = address,
                spendable = spendable,
                all = all,
                useExplicitOutpoints = useExplicitOutpointDiff,
                fallbackSummaryTokens = summary.summaryTokens,
                preserveUnlistedSummaryTokens = anyUtxoTruncated
            )

            val isExactMatchWithSummary =
                liquidAtoms == summary.liquidAtoms && lockedAtoms == summary.lockedAtoms

            val status = when {
                anyUtxoTruncated -> UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED
                tipSkewRetried && isExactMatchWithSummary -> UtxoReconciliationStatus.TIP_SKEW_AUTO_RECONCILED
                isExactMatchWithSummary -> UtxoReconciliationStatus.EXACT_UTXO_AND_SUMMARY_MATCH
                else -> UtxoReconciliationStatus.UTXO_AUTHORITATIVE_RESOLVED
            }

            val spendableAllFiltered = spendable.parsedUtxos.filter {
                !it.isHtlcContract() && matchesAddress(it, address)
            }

            val truncDiag = if (anyUtxoTruncated || summary.isTxHistoryTruncated) {
                "Mintlayer Core v1.5+ API capped listing at 1,000 items (truncated=true); authoritative /address summary balances preserved."
            } else {
                null
            }

            return AddressUtxoReconciliationReport(
                address = address,
                status = status,
                httpStatus = summary.httpStatus,
                chainTipHeight = chainTipHeight,
                liquidAtoms = liquidAtoms,
                lockedAtoms = lockedAtoms,
                summaryLiquidAtoms = summary.liquidAtoms,
                summaryLockedAtoms = summary.lockedAtoms,
                tipSkewRetried = tipSkewRetried,
                spendableCoinUtxoCount = spendableCount,
                lockedCoinUtxoCount = lockedCount,
                timelockUtxoCount = timelocks,
                htlcUtxoCount = htlcs,
                stakerLockUtxoCount = stakerLocks,
                spendableOutpoints = spendableCoins,
                spendableAllOutpoints = spendableAllFiltered,
                hasEmbeddedSpendableUtxos = true,
                lockedOutpoints = lockedCoins,
                htlcOutpoints = htlcOutpoints,
                mls01Tokens = reconciledTokens,
                transactionHistoryIds = summary.txHistoryIds,
                diagnosticDetail = truncDiag,
                isTransactionHistoryTruncated = summary.isTxHistoryTruncated,
                isSpendableUtxosTruncated = spendable.isTruncated,
                isAllUtxosTruncated = all.isTruncated
            )
        }

        // Case 2: /spendable-utxos succeeded, /all-utxos unavailable -> verify liquid UTXOs & preserve summary locked
        // Never mask a transient /all-utxos failure (429/503/408/0) on an active address as verified when
        // locked balances, tokens, or tx history require /all-utxos reconciliation.
        if (spendable.succeeded) {
            if (isTransientEndpointFailure(all.httpStatus) &&
                (summary.lockedAtoms > BigInteger.ZERO ||
                    summary.summaryTokens.isNotEmpty() ||
                    summary.txHistoryIds.isNotEmpty())
            ) {
                return buildFailureOrRejectedReport(address, all.httpStatus, all.errorDetail)
            }
            val spendableCoins = spendable.coinUtxos.filter {
                !it.isHtlcContract() && matchesAddress(it, address)
            }
            val spendableAllFiltered = spendable.parsedUtxos.filter {
                !it.isHtlcContract() && matchesAddress(it, address)
            }
            val htlcOutpoints = spendable.parsedUtxos.filter {
                it.isHtlcContract() && matchesAddress(it, address)
            }
            val parsedSpendSum = spendableCoins.fold(BigInteger.ZERO) { acc, u -> acc + u.coinAtoms }
            val liquidAtoms = if (spendable.isTruncated && summary.liquidAtoms > BigInteger.ZERO) {
                summary.liquidAtoms
            } else {
                parsedSpendSum
            }
            val reconciledTokens = reconcileTokenBalances(
                address = address,
                spendable = spendable,
                all = null,
                useExplicitOutpoints = false,
                fallbackSummaryTokens = summary.summaryTokens,
                preserveUnlistedSummaryTokens = spendable.isTruncated
            )
            return AddressUtxoReconciliationReport(
                address = address,
                status = if (spendable.isTruncated) {
                    UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED
                } else {
                    UtxoReconciliationStatus.PARTIAL_SPENDABLE_UTXO_VERIFIED
                },
                httpStatus = summary.httpStatus,
                chainTipHeight = chainTipHeight,
                liquidAtoms = liquidAtoms,
                lockedAtoms = summary.lockedAtoms,
                summaryLiquidAtoms = summary.liquidAtoms,
                summaryLockedAtoms = summary.lockedAtoms,
                spendableCoinUtxoCount = spendableCoins.size,
                lockedCoinUtxoCount = if (summary.lockedAtoms > BigInteger.ZERO) 1 else 0,
                timelockUtxoCount = if (summary.lockedAtoms > BigInteger.ZERO) 1 else 0,
                htlcUtxoCount = htlcOutpoints.size,
                spendableOutpoints = spendableCoins,
                spendableAllOutpoints = spendableAllFiltered,
                hasEmbeddedSpendableUtxos = true,
                htlcOutpoints = htlcOutpoints,
                mls01Tokens = reconciledTokens,
                transactionHistoryIds = summary.txHistoryIds,
                diagnosticDetail = if (spendable.isTruncated || summary.isTxHistoryTruncated) {
                    "Mintlayer Core v1.5+ API capped listing at 1,000 items (truncated=true); authoritative /address summary balances preserved."
                } else null,
                isTransactionHistoryTruncated = summary.isTxHistoryTruncated,
                isSpendableUtxosTruncated = spendable.isTruncated,
                isAllUtxosTruncated = all.isTruncated
            )
        }

        // Case 3: /address/{address} summary succeeded while UTXO array endpoints failed/unavailable.
        // Never mask a transient /spendable-utxos failure (429/503/408/0) as SUMMARY_ONLY_VERIFIED (HTTP 200),
        // which would cause WalletHdSyncEngine to treat the address as freshly verified with zero spendable UTXOs.
        if (isTransientEndpointFailure(spendable.httpStatus)) {
            return buildFailureOrRejectedReport(address, spendable.httpStatus, spendable.errorDetail)
        }
        val enrichedFallbackTokens = summary.summaryTokens.map { tk ->
            val meta = resolveTokenMetadataBlocking(tk.tokenId, fetchLogo = false)
            tk.copy(
                symbol = tk.symbol.ifBlank { meta.symbol },
                metadataUri = tk.metadataUri.ifBlank { meta.metadataUri },
                iconUrl = tk.iconUrl.ifBlank { meta.iconUrl }
            )
        }
        return AddressUtxoReconciliationReport(
            address = address,
            status = UtxoReconciliationStatus.SUMMARY_ONLY_VERIFIED,
            httpStatus = summary.httpStatus,
            chainTipHeight = chainTipHeight,
            liquidAtoms = summary.liquidAtoms,
            lockedAtoms = summary.lockedAtoms,
            summaryLiquidAtoms = summary.liquidAtoms,
            summaryLockedAtoms = summary.lockedAtoms,
            mls01Tokens = enrichedFallbackTokens,
            transactionHistoryIds = summary.txHistoryIds,
            diagnosticDetail = if (summary.isTxHistoryTruncated) {
                "Mintlayer Core v1.5+ API capped transaction_history at 1,000 items (truncated=true)."
            } else null,
            isTransactionHistoryTruncated = summary.isTxHistoryTruncated,
            isSpendableUtxosTruncated = spendable.isTruncated,
            isAllUtxosTruncated = all.isTruncated
        )
    }

    private fun reconcileTokenBalances(
        address: String,
        spendable: RawUtxoEndpointSnapshot,
        all: RawUtxoEndpointSnapshot?,
        useExplicitOutpoints: Boolean,
        fallbackSummaryTokens: List<Mls01TokenBalance>,
        preserveUnlistedSummaryTokens: Boolean = false
    ): List<Mls01TokenBalance> {
        val spTokens = spendable.tokenUtxos.filter {
            !it.isHtlcContract() && matchesAddress(it, address)
        }
        val allTokens = all?.tokenUtxos?.filter {
            matchesAddress(it, address)
        }.orEmpty()

        val tokenIds = LinkedHashSet<String>()
        spTokens.forEach { tokenIds.add(it.tokenId) }
        allTokens.forEach { tokenIds.add(it.tokenId) }

        if (tokenIds.isEmpty()) {
            return fallbackSummaryTokens.map { tk ->
                val meta = resolveTokenMetadataBlocking(tk.tokenId, fetchLogo = false)
                tk.copy(
                    symbol = tk.symbol.ifBlank { meta.symbol },
                    metadataUri = tk.metadataUri.ifBlank { meta.metadataUri },
                    iconUrl = tk.iconUrl.ifBlank { meta.iconUrl }
                )
            }
        }

        val spKeys = if (useExplicitOutpoints) {
            spTokens.mapTo(HashSet()) { it.outpoint.canonicalKey }
        } else emptySet()

        val reconciledFromUtxos = tokenIds.mapNotNull { tid ->
            val meta = resolveTokenMetadataBlocking(tid, fetchLogo = false)
            val safeDecimals = meta.numberOfDecimals.coerceIn(0, 18)

            fun sumTokenUtxosExact(list: List<MintlayerParsedUtxo>): BigDecimal {
                var atomsSum = BigInteger.ZERO
                var decimalOnlySum = BigDecimal.ZERO
                for (u in list) {
                    val atoms = u.rawTokenAtoms
                    if (atoms != null) {
                        if (atoms < BigInteger.ZERO) continue
                        atomsSum += atoms
                    } else {
                        val dec = u.rawTokenDecimal
                        if (dec != null && dec >= BigDecimal.ZERO) {
                            decimalOnlySum = decimalOnlySum.add(dec)
                        }
                    }
                }
                return atomsToExactDecimal(atomsSum, safeDecimals).add(decimalOnlySum)
            }

            val spendDec = sumTokenUtxosExact(
                spTokens.filter { it.tokenId.equals(tid, ignoreCase = true) }
            )

            val lockDec = when {
                all == null -> BigDecimal.ZERO
                useExplicitOutpoints -> {
                    sumTokenUtxosExact(
                        allTokens.filter { it.tokenId.equals(tid, ignoreCase = true) && it.outpoint.canonicalKey !in spKeys }
                    )
                }
                else -> {
                    val allSum = sumTokenUtxosExact(
                        allTokens.filter { it.tokenId.equals(tid, ignoreCase = true) }
                    )
                    allSum.subtract(spendDec).max(BigDecimal.ZERO)
                }
            }

            val totalDec = spendDec.add(lockDec)
            if (totalDec > BigDecimal.ZERO) {
                Mls01TokenBalance(
                    tokenId = tid,
                    symbol = meta.symbol,
                    spendableBalance = spendDec.toDouble(),
                    lockedBalance = lockDec.toDouble(),
                    totalBalance = totalDec.toDouble(),
                    metadataUri = meta.metadataUri,
                    iconUrl = meta.iconUrl
                )
            } else {
                null
            }
        }

        if (!preserveUnlistedSummaryTokens || fallbackSummaryTokens.isEmpty()) {
            return reconciledFromUtxos.sortedByDescending { it.totalBalance }
        }
        val mergedByLower = LinkedHashMap<String, Mls01TokenBalance>()
        reconciledFromUtxos.forEach { mergedByLower[it.tokenId.lowercase()] = it }
        for (tk in fallbackSummaryTokens) {
            val lower = tk.tokenId.lowercase()
            val existing = mergedByLower[lower]
            if (existing == null || tk.totalBalance > existing.totalBalance) {
                val meta = resolveTokenMetadataBlocking(tk.tokenId, fetchLogo = false)
                mergedByLower[lower] = tk.copy(
                    symbol = tk.symbol.ifBlank { meta.symbol },
                    metadataUri = tk.metadataUri.ifBlank { meta.metadataUri },
                    iconUrl = tk.iconUrl.ifBlank { meta.iconUrl }
                )
            }
        }
        return mergedByLower.values.sortedByDescending { it.totalBalance }
    }

    internal fun atomsToExactDecimal(atoms: BigInteger, decimals: Int): BigDecimal {
        if (atoms <= BigInteger.ZERO) return BigDecimal.ZERO
        val safeDecimals = decimals.coerceIn(0, 18)
        if (safeDecimals == 0) return BigDecimal(atoms)
        val scaleDivisor = BigDecimal.TEN.pow(safeDecimals)
        return BigDecimal(atoms).divide(scaleDivisor, safeDecimals, RoundingMode.DOWN)
    }

    private suspend fun fetchAddressSummarySuspend(address: String): RawAddressSummarySnapshot {
        val url = buildApiUrl("address", address)
            ?: return RawAddressSummarySnapshot(httpStatus = 400, succeeded = false)
        val payload = executeGetWithRetry(url, fastAbortOn503BodyMatch = ::isCatchupInProgressBody)
        return parseAddressSummaryPayload(payload)
    }

    private fun fetchAddressSummaryBlocking(address: String): RawAddressSummarySnapshot {
        val url = buildApiUrl("address", address)
            ?: return RawAddressSummarySnapshot(httpStatus = 400, succeeded = false)
        val payload = executeGetBlocking(url, fastAbortOn503BodyMatch = ::isCatchupInProgressBody)
        return parseAddressSummaryPayload(payload)
    }

    private fun parseAddressSummaryPayload(payload: HttpPayload): RawAddressSummarySnapshot {
        if (payload.httpStatus == 404) {
            return RawAddressSummarySnapshot(httpStatus = 404, succeeded = true)
        }
        if (!payload.isSuccess) {
            return RawAddressSummarySnapshot(
                httpStatus = payload.httpStatus,
                succeeded = false,
                errorDetail = payload.body
            )
        }
        return runCatching {
            val json = JSONObject(payload.body!!)
            val coinObj = json.optJSONObject("coin_balance") ?: json.optJSONObject("amount")
            val lockedObj = json.optJSONObject("locked_coin_balance")
            if (hasNegativeAmount(coinObj, json.opt("coin_balance")) ||
                hasNegativeAmount(lockedObj, json.opt("locked_coin_balance"))
            ) {
                return RawAddressSummarySnapshot(httpStatus = payload.httpStatus, succeeded = false)
            }

            val liquidAtoms = parseCoinAtomsExact(coinObj, json.opt("coin_balance"))
            val lockedAtoms = parseCoinAtomsExact(lockedObj, json.opt("locked_coin_balance"))
            val isTxHistoryTruncated = json.optBoolean("truncated", false)

            val txIds = ArrayList<String>()
            val txArr = json.optJSONArray("transaction_history")
            if (txArr != null) {
                for (i in 0 until txArr.length()) {
                    if (txArr.isNull(i)) continue
                    val txId = txArr.optString(i, "").trim()
                    if (txId.isNotEmpty() && !txId.equals("null", ignoreCase = true)) txIds.add(txId)
                }
            }

            val summaryTokens = ArrayList<Mls01TokenBalance>()
            val tokensArr = json.optJSONArray("tokens") ?: json.optJSONArray("token_balances")
            if (tokensArr != null) {
                for (i in 0 until tokensArr.length()) {
                    val tObj = tokensArr.optJSONObject(i) ?: continue
                    val tid = tObj.optCleanString("token_id")
                    val amtObj = tObj.optJSONObject("amount") ?: tObj
                    if (hasNegativeAmount(amtObj, null)) continue
                    val dec = parseOptionalDecimal(amtObj)
                    if (tid.isNotBlank() && dec != null && dec > BigDecimal.ZERO) {
                        summaryTokens.add(
                            Mls01TokenBalance(
                                tokenId = tid,
                                symbol = tObj.optCleanString("symbol"),
                                spendableBalance = dec.toDouble(),
                                lockedBalance = 0.0,
                                totalBalance = dec.toDouble()
                            )
                        )
                    }
                }
            }

            RawAddressSummarySnapshot(
                httpStatus = payload.httpStatus,
                succeeded = true,
                liquidAtoms = liquidAtoms,
                lockedAtoms = lockedAtoms,
                txHistoryIds = txIds,
                summaryTokens = summaryTokens,
                isTxHistoryTruncated = isTxHistoryTruncated
            )
        }.getOrElse {
            RawAddressSummarySnapshot(httpStatus = payload.httpStatus, succeeded = false)
        }
    }

    private suspend fun fetchUtxoEndpointSuspend(
        address: String,
        endpointSuffix: String,
        defaultLocked: Boolean
    ): RawUtxoEndpointSnapshot {
        val url = buildApiUrl("address", address, endpointSuffix)
            ?: return RawUtxoEndpointSnapshot(httpStatus = 400, succeeded = false)
        val payload = executeGetWithRetry(url, fastAbortOn503BodyMatch = ::isCatchupInProgressBody)
        return parseUtxoEndpointPayload(payload, defaultLocked)
    }

    private fun fetchUtxoEndpointBlocking(
        address: String,
        endpointSuffix: String,
        defaultLocked: Boolean
    ): RawUtxoEndpointSnapshot {
        val url = buildApiUrl("address", address, endpointSuffix)
            ?: return RawUtxoEndpointSnapshot(httpStatus = 400, succeeded = false)
        val payload = executeGetBlocking(url, fastAbortOn503BodyMatch = ::isCatchupInProgressBody)
        return parseUtxoEndpointPayload(payload, defaultLocked)
    }

    private fun parseUtxoEndpointPayload(
        payload: HttpPayload,
        defaultLocked: Boolean
    ): RawUtxoEndpointSnapshot {
        if (!payload.isSuccess) {
            return RawUtxoEndpointSnapshot(
                httpStatus = payload.httpStatus,
                succeeded = false,
                errorDetail = payload.body
            )
        }
        return runCatching {
            val listing = parsePossiblyTruncatedJsonArray(payload.body, "utxos", "data")
                ?: return RawUtxoEndpointSnapshot(httpStatus = payload.httpStatus, succeeded = false)
            val arr = listing.items
            val isTruncated = listing.isTruncated

            val parsedList = ArrayList<MintlayerParsedUtxo>(arr.length())
            var allExplicitOutpoints = true

            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val outpoint = parseOutpoint(item.optJSONObject("outpoint"), fallbackIndex = i)
                if (!outpoint.hasExplicitOutpoint) {
                    allExplicitOutpoints = false
                }

                val utxoObj = item.optJSONObject("utxo") ?: item
                val utxoType = utxoObj.optCleanString("type")
                val destination = utxoObj.optCleanString("destination")
                val valueObj = utxoObj.optJSONObject("value") ?: utxoObj
                val valType = valueObj.optCleanString("type")
                val tokenId = valueObj.optCleanString("token_id")
                    .ifBlank { utxoObj.optCleanString("token_id") }
                val amountObj = valueObj.optJSONObject("amount") ?: utxoObj.optJSONObject("amount")
                val htlcObj = utxoObj.optJSONObject("htlc")
                val htlcSecretHash = htlcObj?.optJSONObject("secret_hash")?.optCleanString("hex")
                    ?.ifBlank { htlcObj.optCleanString("secret_hash") }
                    .orEmpty()
                val htlcSpendKey = htlcObj?.optCleanString("spend_key").orEmpty()
                val htlcRefundKey = htlcObj?.optCleanString("refund_key").orEmpty()

                val lockClass = classifyUtxoLock(
                    utxoType = utxoType,
                    lockObj = utxoObj.optJSONObject("lock")
                        ?: utxoObj.optJSONObject("time_lock")
                        ?: utxoObj.optJSONObject("timelock")
                        ?: htlcObj?.optJSONObject("refund_timelock"),
                    defaultLockedHint = defaultLocked
                )

                val isToken = valType.equals("TokenV1", ignoreCase = true) ||
                    tokenId.startsWith("mmltk1", ignoreCase = true) ||
                    tokenId.startsWith("mmls1", ignoreCase = true)

                // P2-16: Strictly reject malformed UTXOs carrying negative atoms or negative decimals.
                if (hasNegativeAmount(amountObj, null)) {
                    continue
                }

                if (isToken) {
                    val rawAtoms = parseOptionalAtoms(amountObj)
                    val rawDec = parseOptionalDecimal(amountObj)
                    if (rawAtoms == null && rawDec == null) continue
                    parsedList.add(
                        MintlayerParsedUtxo(
                            outpoint = outpoint,
                            utxoType = utxoType,
                            destination = destination,
                            isTokenV1 = true,
                            tokenId = tokenId,
                            rawTokenAtoms = rawAtoms,
                            rawTokenDecimal = rawDec,
                            lockType = lockClass.lockType,
                            lockValue = lockClass.lockValue,
                            htlcSecretHashHex = htlcSecretHash,
                            htlcSpendKey = htlcSpendKey,
                            htlcRefundKey = htlcRefundKey,
                            htlcRefundLockKind = lockClass.htlcRefundLockKind
                        )
                    )
                } else if (valType.isBlank() || valType.equals("Coin", ignoreCase = true)) {
                    val atoms = parseCoinAtomsExact(amountObj, null)
                    parsedList.add(
                        MintlayerParsedUtxo(
                            outpoint = outpoint,
                            utxoType = utxoType,
                            destination = destination,
                            isTokenV1 = false,
                            coinAtoms = atoms,
                            lockType = lockClass.lockType,
                            lockValue = lockClass.lockValue,
                            htlcSecretHashHex = htlcSecretHash,
                            htlcSpendKey = htlcSpendKey,
                            htlcRefundKey = htlcRefundKey,
                            htlcRefundLockKind = lockClass.htlcRefundLockKind
                        )
                    )
                }
            }

            RawUtxoEndpointSnapshot(
                httpStatus = payload.httpStatus,
                succeeded = true,
                parsedUtxos = parsedList,
                allCarryExplicitOutpoints = allExplicitOutpoints,
                isTruncated = isTruncated
            )
        }.getOrElse {
            RawUtxoEndpointSnapshot(httpStatus = payload.httpStatus, succeeded = false)
        }
    }

    internal fun parseOutpoint(outpointObj: JSONObject?, fallbackIndex: Int): MintlayerOutpoint {
        if (outpointObj == null) {
            return MintlayerOutpoint(
                sourceType = "SyntheticPosition",
                sourceId = "idx",
                index = fallbackIndex,
                hasExplicitOutpoint = false
            )
        }
        val index = outpointObj.optInt("index", fallbackIndex)
        val sourceObj = outpointObj.optJSONObject("source_id")
        if (sourceObj != null) {
            // Externally-tagged {"Transaction": "<64-hex>"} / {"BlockReward": "<64-hex>"}
            val extTxObj = sourceObj.optJSONObject("Transaction")
            val extTxStr = if (extTxObj != null) {
                extTxObj.optCleanString("tx_id")
                    .ifBlank { extTxObj.optCleanString("id") }
                    .ifBlank { extTxObj.optCleanString("content") }
            } else {
                sourceObj.optCleanString("Transaction").takeIf { !it.startsWith("{") }.orEmpty()
            }
            if (extTxStr.isNotBlank()) {
                return MintlayerOutpoint(
                    sourceType = "Transaction",
                    sourceId = extTxStr,
                    index = index,
                    hasExplicitOutpoint = true
                )
            }
            val extRewardObj = sourceObj.optJSONObject("BlockReward")
            val extRewardStr = if (extRewardObj != null) {
                extRewardObj.optCleanString("block_id")
                    .ifBlank { extRewardObj.optCleanString("id") }
                    .ifBlank { extRewardObj.optCleanString("content") }
            } else {
                sourceObj.optCleanString("BlockReward").takeIf { !it.startsWith("{") }.orEmpty()
            }
            if (extRewardStr.isNotBlank()) {
                return MintlayerOutpoint(
                    sourceType = "BlockReward",
                    sourceId = extRewardStr,
                    index = index,
                    hasExplicitOutpoint = true
                )
            }

            val sType = sourceObj.optCleanString("type", "Transaction").ifBlank { "Transaction" }
            val contentObj = sourceObj.optJSONObject("content")
            val sId = contentObj?.optCleanString("tx_id")
                ?.ifBlank { contentObj.optCleanString("block_id") }
                ?.ifBlank { contentObj.optCleanString("id") }
                ?: sourceObj.optCleanString("content").takeIf { !it.startsWith("{") }.orEmpty()
                    .ifBlank { sourceObj.optCleanString("tx_id") }
                    .ifBlank { sourceObj.optCleanString("block_id") }
                    .ifBlank { sourceObj.optCleanString("id") }
            if (sId.isNotBlank()) {
                return MintlayerOutpoint(
                    sourceType = sType,
                    sourceId = sId,
                    index = index,
                    hasExplicitOutpoint = true
                )
            }
        }
        val flatTxId = outpointObj.optCleanString("tx_id")
            .ifBlank { outpointObj.optCleanString("source_id") }
        val flatSourceType = outpointObj.optCleanString("source_type", "Transaction")
            .ifBlank { "Transaction" }
        return if (flatTxId.isNotBlank() && !flatTxId.startsWith("{")) {
            MintlayerOutpoint(
                sourceType = flatSourceType,
                sourceId = flatTxId,
                index = index,
                hasExplicitOutpoint = true
            )
        } else {
            MintlayerOutpoint(
                sourceType = "SyntheticPosition",
                sourceId = "idx",
                index = fallbackIndex,
                hasExplicitOutpoint = false
            )
        }
    }

    internal data class LockClassification(
        val lockType: MintlayerLockType,
        val lockValue: Long?,
        val htlcRefundLockKind: MintlayerLockType = MintlayerLockType.UNSPECIFIED_LOCK
    )

    private fun extractNonNegativeLongFromLockValue(raw: Any?, depth: Int = 0): Long? {
        if (raw == null || raw == JSONObject.NULL || depth > 3) return null
        return when (raw) {
            is Number -> raw.toLong().takeIf { it >= 0L }
            is String -> raw.trim().toLongOrNull()?.takeIf { it >= 0L }
            is JSONObject -> {
                val keys = listOf("count", "block_count", "height", "seconds", "timestamp", "content")
                for (k in keys) {
                    if (raw.has(k) && !raw.isNull(k)) {
                        val parsed = extractNonNegativeLongFromLockValue(raw.opt(k), depth + 1)
                        if (parsed != null) return parsed
                    }
                }
                null
            }
            else -> null
        }
    }

    private fun parseLockObjectKindAndValue(lockObj: JSONObject): Pair<MintlayerLockType, Long?> {
        val lType = lockObj.optCleanString("type")
        val contentRaw = if (lockObj.has("content") && !lockObj.isNull("content")) lockObj.opt("content") else null
        val contentObj = lockObj.optJSONObject("content")
        val contentNumeric = extractNonNegativeLongFromLockValue(contentRaw)

        if (lType.isNotBlank()) {
            val mapped = when {
                lType.equals("ForBlockCount", ignoreCase = true) -> MintlayerLockType.FOR_BLOCK_COUNT
                lType.equals("ForSeconds", ignoreCase = true) -> MintlayerLockType.FOR_SECONDS
                lType.equals("UntilHeight", ignoreCase = true) -> MintlayerLockType.UNTIL_HEIGHT
                lType.equals("UntilTime", ignoreCase = true) -> MintlayerLockType.UNTIL_TIME
                else -> MintlayerLockType.UNSPECIFIED_LOCK
            }
            return mapped to contentNumeric
        }

        // Externally-tagged forms: {"ForBlockCount": 7200}, {"UntilHeight": ...}, {"UntilTime": ...}, {"ForSeconds": ...}
        val externalTagged = listOf(
            "ForBlockCount" to MintlayerLockType.FOR_BLOCK_COUNT,
            "for_block_count" to MintlayerLockType.FOR_BLOCK_COUNT,
            "UntilHeight" to MintlayerLockType.UNTIL_HEIGHT,
            "until_height" to MintlayerLockType.UNTIL_HEIGHT,
            "UntilTime" to MintlayerLockType.UNTIL_TIME,
            "until_time" to MintlayerLockType.UNTIL_TIME,
            "ForSeconds" to MintlayerLockType.FOR_SECONDS,
            "for_seconds" to MintlayerLockType.FOR_SECONDS
        )
        for ((key, kind) in externalTagged) {
            if (lockObj.has(key) && !lockObj.isNull(key)) {
                return kind to extractNonNegativeLongFromLockValue(lockObj.opt(key))
            }
        }

        // Fallback inference from untyped content object fields
        val inferredKind = when {
            contentObj?.has("block_count") == true && !contentObj.isNull("block_count") -> MintlayerLockType.FOR_BLOCK_COUNT
            contentObj?.has("height") == true && !contentObj.isNull("height") -> MintlayerLockType.UNTIL_HEIGHT
            contentObj?.has("seconds") == true && !contentObj.isNull("seconds") -> MintlayerLockType.FOR_SECONDS
            contentObj?.has("timestamp") == true && !contentObj.isNull("timestamp") -> MintlayerLockType.UNTIL_TIME
            else -> MintlayerLockType.UNSPECIFIED_LOCK
        }
        return inferredKind to contentNumeric
    }

    internal fun classifyUtxoLock(
        utxoType: String,
        lockObj: JSONObject?,
        defaultLockedHint: Boolean
    ): LockClassification {
        if (utxoType.equals("Htlc", ignoreCase = true)) {
            val (refundKind, htlcLockVal) = if (lockObj != null) {
                parseLockObjectKindAndValue(lockObj)
            } else {
                MintlayerLockType.UNSPECIFIED_LOCK to null
            }
            return LockClassification(
                lockType = MintlayerLockType.HTLC_CONTRACT,
                lockValue = htlcLockVal,
                htlcRefundLockKind = refundKind
            )
        }
        if (utxoType.equals("CreateStakePool", ignoreCase = true) ||
            utxoType.equals("ProduceBlockFromStake", ignoreCase = true)
        ) {
            return LockClassification(MintlayerLockType.POOL_STAKER_LOCK, null)
        }
        if (lockObj != null) {
            val (kind, numericVal) = parseLockObjectKindAndValue(lockObj)
            val resolvedKind = if (kind == MintlayerLockType.UNSPECIFIED_LOCK &&
                utxoType.equals("LockThenTransfer", ignoreCase = true) &&
                lockObj.optCleanString("type").isBlank() &&
                (lockObj.optJSONObject("content")?.has("count") == true || lockObj.optJSONObject("content")?.has("block_count") == true)
            ) {
                MintlayerLockType.FOR_BLOCK_COUNT
            } else {
                kind
            }
            return LockClassification(resolvedKind, numericVal)
        }
        if (utxoType.equals("LockThenTransfer", ignoreCase = true)) {
            return LockClassification(MintlayerLockType.FOR_BLOCK_COUNT, null)
        }
        return if (defaultLockedHint && !utxoType.equals("Transfer", ignoreCase = true)) {
            LockClassification(MintlayerLockType.UNSPECIFIED_LOCK, null)
        } else {
            LockClassification(MintlayerLockType.NONE, null)
        }
    }

    private fun hasNegativeAmount(amountObj: JSONObject?, rawFallback: Any?): Boolean {
        if (amountObj != null) {
            val atomsStr = amountObj.optCleanString("atoms")
            if (atomsStr.isNotEmpty()) {
                val parsed = atomsStr.toBigIntegerOrNull()
                if (parsed != null && parsed < BigInteger.ZERO) return true
            }
            val decStr = amountObj.optCleanString("decimal")
            if (decStr.isNotEmpty()) {
                val parsed = decStr.toBigDecimalOrNull()
                if (parsed != null && parsed < BigDecimal.ZERO) return true
            }
        }
        when (rawFallback) {
            is String -> {
                val trimmed = rawFallback.trim()
                val bi = trimmed.toBigIntegerOrNull()
                if (bi != null && bi < BigInteger.ZERO) return true
                val bd = trimmed.toBigDecimalOrNull()
                if (bd != null && bd < BigDecimal.ZERO) return true
            }
            is Number -> {
                val d = rawFallback.toDouble()
                if (!d.isFinite() || d < 0.0) return true
            }
        }
        return false
    }

    private fun parseCoinAtomsExact(amountObj: JSONObject?, rawFallback: Any?): BigInteger {
        if (hasNegativeAmount(amountObj, rawFallback)) return BigInteger.ZERO
        parseOptionalAtoms(amountObj)?.let { return it }
        parseOptionalDecimal(amountObj)?.let { dec ->
            return dec.multiply(ATOMS_PER_ML_DECIMAL)
                .setScale(0, RoundingMode.HALF_UP)
                .toBigInteger()
                .max(BigInteger.ZERO)
        }
        when (rawFallback) {
            is String -> {
                val trimmed = rawFallback.trim()
                trimmed.toBigIntegerOrNull()?.takeIf { it >= BigInteger.ZERO }?.let { return it }
                trimmed.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO }?.let { dec ->
                    return dec.multiply(ATOMS_PER_ML_DECIMAL)
                        .setScale(0, RoundingMode.HALF_UP)
                        .toBigInteger()
                        .max(BigInteger.ZERO)
                }
            }
            is Number -> {
                val d = rawFallback.toDouble()
                if (!d.isFinite() || d < 0.0) return BigInteger.ZERO
                return BigDecimal.valueOf(d)
                    .multiply(ATOMS_PER_ML_DECIMAL)
                    .setScale(0, RoundingMode.HALF_UP)
                    .toBigInteger()
                    .max(BigInteger.ZERO)
            }
        }
        return BigInteger.ZERO
    }

    private fun parseOptionalAtoms(amountObj: JSONObject?): BigInteger? {
        if (amountObj == null) return null
        val atomsStr = amountObj.optCleanString("atoms")
        if (atomsStr.isEmpty()) return null
        val parsed = atomsStr.toBigIntegerOrNull() ?: return null
        return if (parsed >= BigInteger.ZERO) parsed else null
    }

    private fun parseOptionalDecimal(amountObj: JSONObject?): BigDecimal? {
        if (amountObj == null) return null
        val decStr = amountObj.optCleanString("decimal")
        if (decStr.isEmpty()) return null
        val parsed = decStr.toBigDecimalOrNull() ?: return null
        return if (parsed >= BigDecimal.ZERO) parsed else null
    }

    private fun computeRetryDelayMs(payload: HttpPayload, attempt: Int): Long {
        val shift = attempt.coerceIn(0, 3)
        return if (payload.httpStatus == 429) {
            val base = payload.retryAfterMs
                ?: (config.rateLimitRetryDelayMs * (1L shl shift)).coerceAtMost(10_000L)
            val jitter = if (config.rateLimitRetryDelayMs >= 500L) (0L..200L).random() else 0L
            (base + jitter).coerceAtMost(12_000L)
        } else {
            payload.retryAfterMs
                ?: (config.baseRetryDelayMs * (1L shl shift)).coerceAtMost(6_000L)
        }
    }

    private fun isNonRetryableClientError(httpStatus: Int): Boolean =
        httpStatus in 400..499 && httpStatus != 408 && httpStatus != 429

    data class ApiRawGetResult(
        val httpStatus: Int,
        val body: String?
    ) {
        val isSuccess: Boolean get() = httpStatus in 200..299 && body != null
    }

    /**
     * Executes a retried HTTPS GET against an API v2 path with HTTP 429 `Retry-After` and
     * transient HTTP 5xx/503 exponential backoff.
     */
    suspend fun fetchRawEndpointWithRetry(
        vararg pathSegments: String,
        queryParams: Map<String, String> = emptyMap(),
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): ApiRawGetResult = withContext(Dispatchers.IO) {
        val url = buildApiUrl(*pathSegments, queryParams = queryParams)
            ?: return@withContext ApiRawGetResult(httpStatus = 400, body = null)
        val payload = executeGetWithRetry(url, maxBodyBytes = maxBodyBytes)
        ApiRawGetResult(httpStatus = payload.httpStatus, body = payload.body)
    }

    /**
     * Blocking variant of [fetchRawEndpointWithRetry] for background workers and synchronous paths,
     * honoring HTTP 429 `Retry-After` and bounded retries.
     */
    fun fetchRawEndpointBlocking(
        vararg pathSegments: String,
        queryParams: Map<String, String> = emptyMap(),
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): ApiRawGetResult {
        val url = buildApiUrl(*pathSegments, queryParams = queryParams)
            ?: return ApiRawGetResult(httpStatus = 400, body = null)
        val payload = executeGetBlocking(url, maxBodyBytes = maxBodyBytes)
        return ApiRawGetResult(httpStatus = payload.httpStatus, body = payload.body)
    }

    private suspend fun executeGetWithRetry(
        url: HttpUrl,
        fastAbortOn503BodyMatch: ((String?) -> Boolean)? = null,
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): HttpPayload {
        if (!url.isHttps) return HttpPayload(httpStatus = 0, body = null)
        var lastStatus = 0
        var lastBody: String? = null
        val totalAttempts = (config.maxRetries + 1).coerceAtLeast(1)
        for (attempt in 0 until totalAttempts) {
            val payload = inFlightApiSemaphore.withPermit {
                executeSingleCallSuspend(url, maxBodyBytes = maxBodyBytes)
            }
            lastStatus = payload.httpStatus
            lastBody = payload.body
            if (payload.httpStatus in 200..299 || isNonRetryableClientError(payload.httpStatus)) {
                return payload
            }
            if (payload.httpStatus == 503 && fastAbortOn503BodyMatch?.invoke(payload.body) == true) {
                return payload
            }
            if (attempt < totalAttempts - 1) {
                delay(computeRetryDelayMs(payload, attempt))
            }
        }
        return HttpPayload(httpStatus = lastStatus, body = lastBody)
    }

    private fun executeGetBlocking(
        url: HttpUrl,
        fastAbortOn503BodyMatch: ((String?) -> Boolean)? = null,
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): HttpPayload {
        if (!url.isHttps) return HttpPayload(httpStatus = 0, body = null)
        var lastStatus = 0
        var lastBody: String? = null
        val totalAttempts = (config.maxRetries + 1).coerceAtLeast(1)
        for (attempt in 0 until totalAttempts) {
            val payload = executeSingleCall(url, maxBodyBytes = maxBodyBytes)
            lastStatus = payload.httpStatus
            lastBody = payload.body
            if (payload.httpStatus in 200..299 || isNonRetryableClientError(payload.httpStatus)) {
                return payload
            }
            if (payload.httpStatus == 503 && fastAbortOn503BodyMatch?.invoke(payload.body) == true) {
                return payload
            }
            if (attempt < totalAttempts - 1) {
                try {
                    Thread.sleep(computeRetryDelayMs(payload, attempt))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
        return HttpPayload(httpStatus = lastStatus, body = lastBody)
    }

    private suspend fun executeSingleCallSuspend(
        url: HttpUrl,
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): HttpPayload = withContext(Dispatchers.IO) {
        if (!url.isHttps) return@withContext HttpPayload(httpStatus = 0, body = null)
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "MintlayerSurveillance-ApiV2Client/2.0")
            .build()
        val call = client.newCall(req)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }
        try {
            call.execute().use { resp ->
                val retryAfterMs = resp.header("Retry-After")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.let { (it * 1_000L).coerceIn(500L, 12_000L) }
                HttpPayload(
                    httpStatus = resp.code,
                    body = resp.body.readBoundedUtf8(maxBytes = maxBodyBytes),
                    retryAfterMs = retryAfterMs
                )
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (_: IOException) {
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("Mintlayer API v2 request cancelled")
            }
            HttpPayload(httpStatus = 0, body = null)
        } catch (_: Exception) {
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("Mintlayer API v2 request cancelled")
            }
            HttpPayload(httpStatus = 0, body = null)
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun executeSingleCall(
        url: HttpUrl,
        maxBodyBytes: Int = 2 * 1024 * 1024
    ): HttpPayload {
        if (!url.isHttps) return HttpPayload(httpStatus = 0, body = null)
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "MintlayerSurveillance-ApiV2Client/2.0")
                .build()
            client.newCall(req).execute().use { resp ->
                val retryAfterMs = resp.header("Retry-After")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.let { (it * 1_000L).coerceIn(500L, 12_000L) }
                HttpPayload(
                    httpStatus = resp.code,
                    body = resp.body.readBoundedUtf8(maxBytes = maxBodyBytes),
                    retryAfterMs = retryAfterMs
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            HttpPayload(httpStatus = 0, body = null)
        } catch (_: Exception) {
            HttpPayload(httpStatus = 0, body = null)
        }
    }

    sealed class MintlayerStreamEvent {
        abstract val receivedAtMs: Long

        data class TxSeen(
            val txId: String,
            val origin: String = "remote",
            override val receivedAtMs: Long = System.currentTimeMillis()
        ) : MintlayerStreamEvent()

        data class BlockIndexed(
            val blockId: String,
            val blockHeight: Long? = null,
            override val receivedAtMs: Long = System.currentTimeMillis()
        ) : MintlayerStreamEvent()

        data class Reorg(
            val detail: String = "Chain reorg detected",
            override val receivedAtMs: Long = System.currentTimeMillis()
        ) : MintlayerStreamEvent()

        data class Lag(
            val skipped: Int,
            override val receivedAtMs: Long = System.currentTimeMillis()
        ) : MintlayerStreamEvent()
    }

    /**
     * Parses a Mintlayer Mainnet API v2 Server-Sent Event (`GET /api/v2/stream`) payload.
     * Supports `tx_seen`, `block`, `reorg`, and `lag` events.
     */
    fun parseSseEventPayload(
        eventName: String?,
        dataLine: String,
        receivedAtMs: Long = System.currentTimeMillis()
    ): MintlayerStreamEvent? {
        val cleanData = dataLine.trim()
        if (cleanData.isBlank() || !cleanData.startsWith("{")) return null
        val root = runCatching { JSONObject(cleanData) }.getOrNull() ?: return null
        val typeStr = root.optCleanString("type")
            .ifBlank { eventName.orEmpty().trim() }
            .lowercase()
        val content = root.optJSONObject("content") ?: root

        return when (typeStr) {
            "tx_seen" -> {
                val txId = content.optCleanString("tx_id")
                    .ifBlank { content.optCleanString("id") }
                if (txId.isBlank()) return null
                val origin = content.optCleanString("origin", "remote").ifBlank { "remote" }
                MintlayerStreamEvent.TxSeen(
                    txId = txId,
                    origin = origin,
                    receivedAtMs = receivedAtMs
                )
            }
            "block" -> {
                val blockId = content.optCleanString("block_id")
                    .ifBlank { content.optCleanString("id") }
                val height = when {
                    content.has("block_height") && !content.isNull("block_height") ->
                        content.optLong("block_height", -1L).takeIf { it >= 0L }
                    content.has("height") && !content.isNull("height") ->
                        content.optLong("height", -1L).takeIf { it >= 0L }
                    else -> null
                }
                MintlayerStreamEvent.BlockIndexed(
                    blockId = blockId,
                    blockHeight = height,
                    receivedAtMs = receivedAtMs
                )
            }
            "reorg" -> {
                val detail = content.optCleanString("block_id").ifBlank { "Chain reorg event" }
                MintlayerStreamEvent.Reorg(detail = detail, receivedAtMs = receivedAtMs)
            }
            "lag" -> {
                val skipped = content.optInt("skipped", root.optInt("skipped", 0)).coerceAtLeast(0)
                MintlayerStreamEvent.Lag(skipped = skipped, receivedAtMs = receivedAtMs)
            }
            else -> null
        }
    }

    /**
     * Streams live Mainnet mempool (`tx_seen`) and block events from `GET /api/v2/stream`.
     * Returns gracefully when the connection closes or throws `CancellationException` when cancelled.
     */
    suspend fun streamMainnetEvents(
        types: String = "tx_seen,block,reorg,lag",
        onConnected: () -> Unit = {},
        onKeepalive: () -> Unit = {},
        onEvent: suspend (MintlayerStreamEvent) -> Unit
    ) = withContext(Dispatchers.IO) {
        val sseClient = client.newBuilder()
            .dispatcher(SharedNetworkPool.sseStreamDispatcher)
            .connectionPool(SharedNetworkPool.sseConnectionPool)
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val sseUrl = buildApiUrl("stream", queryParams = mapOf("types" to types))
            ?: return@withContext
        val req = Request.Builder()
            .url(sseUrl)
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "MintlayerSurveillance-ApiV2Client/2.0")
            .build()
        val call = sseClient.newCall(req)
        // Cancel the blocking OkHttp socket immediately when the parent coroutine is cancelled.
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return@withContext
                onConnected()
                val body = resp.body ?: return@withContext
                val reader = body.charStream().buffered()
                var currentEventName: String? = null
                val dataBuffer = StringBuilder()
                var oversizedEvent = false

                while (currentCoroutineContext().isActive) {
                    val boundedLine = readBoundedSseLine(reader, MAX_SSE_EVENT_BYTES) ?: break
                    val line = boundedLine.line
                    if (boundedLine.truncated) {
                        if (!line.startsWith(":")) {
                            oversizedEvent = true
                            dataBuffer.setLength(0)
                        }
                        continue
                    }
                    when {
                        line.startsWith(":") -> onKeepalive() // SSE keepalive comment refreshes heartbeat liveness
                        line.startsWith("event:") -> {
                            currentEventName = line.removePrefix("event:").trim()
                        }
                        line.startsWith("data:") -> {
                            val chunk = line.removePrefix("data:").trim()
                            if (!oversizedEvent) {
                                if (dataBuffer.length + chunk.length + 1 > MAX_SSE_EVENT_BYTES) {
                                    oversizedEvent = true
                                    dataBuffer.setLength(0)
                                } else {
                                    if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                                    dataBuffer.append(chunk)
                                }
                            }
                        }
                        line.isEmpty() -> {
                            if (oversizedEvent) {
                                oversizedEvent = false
                                dataBuffer.setLength(0)
                                currentEventName = null
                            } else if (dataBuffer.isNotEmpty()) {
                                val parsed = parseSseEventPayload(
                                    eventName = currentEventName,
                                    dataLine = dataBuffer.toString(),
                                    receivedAtMs = System.currentTimeMillis()
                                )
                                dataBuffer.setLength(0)
                                currentEventName = null
                                if (parsed != null) {
                                    onEvent(parsed)
                                }
                            } else {
                                currentEventName = null
                            }
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (_: Exception) {
            call.cancel()
        } finally {
            cancelHandle?.dispose()
        }
    }

    /**
     * Fetches all immediately spendable UTXOs (both native ML Coin and MLS-01 TokenV1/NFT)
     * for [address] via `GET /api/v2/address/{address}/spendable-utxos`.
     * Excludes HTLC contracts, which require dedicated HTLC claim/refund witnesses.
     */
    suspend fun fetchSpendableUtxosForSigning(address: String): List<MintlayerParsedUtxo> = withContext(Dispatchers.IO) {
        val clean = address.trim()
        if (!MintlayerBech32mCodec.validate(clean).isValidMainnet) return@withContext emptyList()
        val snapshot = fetchUtxoEndpointSuspend(clean, "spendable-utxos", defaultLocked = false)
        if (!snapshot.succeeded) emptyList() else snapshot.parsedUtxos.filter { !it.isHtlcContract() }
    }

    private fun sanitizeFeeRateAtomsPerKb(candidate: BigInteger?): BigInteger? =
        candidate?.takeIf { it > BigInteger.ZERO && it <= MAX_SAFE_FEERATE_ATOMS_PER_KB }

    /**
     * Queries `GET /api/v2/feerate?in_top_x_mb={inTopXMb}` returning atoms per kilobyte.
     * Enforces an upper sanity bound ([MAX_SAFE_FEERATE_ATOMS_PER_KB]) and falls back
     * conservatively to 1.0 ML / KB (`100_000_000_000` atoms/KB) if unavailable or anomalous.
     */
    suspend fun fetchFeeRateAtomsPerKb(inTopXMb: Int = 1): BigInteger = withContext(Dispatchers.IO) {
        val mb = inTopXMb.coerceIn(0, 20)
        val url = buildApiUrl("feerate", queryParams = mapOf("in_top_x_mb" to mb.toString()))
            ?: return@withContext DEFAULT_FALLBACK_FEERATE_ATOMS_PER_KB
        val payload = executeGetWithRetry(
            url = url,
            fastAbortOn503BodyMatch = { body ->
                val lower = body.orEmpty().lowercase()
                lower.contains("feerate") || lower.contains("unavailable")
            }
        )
        if (payload.isSuccess) {
            val raw = payload.body.orEmpty().trim().trim('"').trim()
            sanitizeFeeRateAtomsPerKb(raw.toBigIntegerOrNull())?.let { return@withContext it }
            runCatching {
                val obj = JSONObject(payload.body!!)
                val nestedObj = obj.optJSONObject("amount_per_kb")
                    ?.let { it.optJSONObject("amount") ?: it }
                    ?: obj.optJSONObject("atoms_per_kb")
                        ?.let { it.optJSONObject("amount") ?: it }
                    ?: obj.optJSONObject("amount")
                    ?: obj.optJSONObject("feerate")
                val nestedAtoms = sanitizeFeeRateAtomsPerKb(
                    nestedObj?.optCleanString("atoms")?.toBigIntegerOrNull()
                )
                if (nestedAtoms != null) return@runCatching nestedAtoms
                val nestedDec = nestedObj?.optCleanString("decimal")?.toBigDecimalOrNull()
                if (nestedDec != null && nestedDec > BigDecimal.ZERO) {
                    sanitizeFeeRateAtomsPerKb(
                        nestedDec.multiply(ATOMS_PER_ML_DECIMAL).toBigInteger()
                    )?.let { return@runCatching it }
                }
                val str = obj.optCleanString("amount_per_kb")
                    .ifBlank { obj.optCleanString("atoms_per_kb") }
                    .ifBlank { obj.optCleanString("atoms") }
                    .ifBlank { obj.optCleanString("feerate") }
                sanitizeFeeRateAtomsPerKb(str.toBigIntegerOrNull())
            }.getOrNull()?.let { return@withContext it }
        }
        DEFAULT_FALLBACK_FEERATE_ATOMS_PER_KB
    }

    /**
     * Broadcasts a signed hex-encoded Mintlayer transaction via `POST /api/v2/transaction`.
     * Uses a non-retrying broadcast client and idempotently reconciles ambiguous network errors
     * or duplicate-mempool rejections against `GET /api/v2/transaction/{expectedTxId}` when supplied.
     */
    suspend fun submitSignedTransaction(
        signedTxHex: String,
        expectedTxId: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanHex = signedTxHex.trim().removePrefix("0x").removePrefix("0X").lowercase(java.util.Locale.US)
        if (cleanHex.isEmpty() ||
            cleanHex.length % 2 != 0 ||
            !cleanHex.all { it in '0'..'9' || it in 'a'..'f' }
        ) {
            return@withContext Result.failure(IllegalArgumentException("Signed transaction hex is invalid."))
        }
        val cleanExpectedTxId = expectedTxId.trim().lowercase()
        val submitUrl = buildApiUrl("transaction")
            ?: return@withContext Result.failure(IllegalArgumentException("Mintlayer API v2 endpoint must use HTTPS."))
        try {
            // Mintlayer api-server (`v2.rs::submit_transaction`) extracts the raw HTTP body as `String`
            // and decodes `HexEncoded::<SignedTransaction>::from_str(&body)` directly — never wrap in
            // JSON quotes, which causes HTTP 400 `Invalid signed transaction` on every broadcast.
            val textPlainMediaType = "text/plain; charset=utf-8".toMediaType()
            val req = Request.Builder()
                .url(submitUrl)
                .post(cleanHex.toRequestBody(textPlainMediaType))
                .header("Accept", "application/json")
                .header("User-Agent", "MintlayerSurveillance-ApiV2Client/2.0")
                .build()
            broadcastClient.newCall(req).execute().use { resp ->
                val respBody = resp.body.readBoundedUtf8(maxBytes = 256 * 1024)?.trim().orEmpty()
                if (resp.code !in 200..299) {
                    val errMsg = runCatching {
                        JSONObject(respBody).optCleanString("error", respBody)
                    }.getOrDefault(respBody).ifBlank { "HTTP ${resp.code}" }
                    val lowerErr = errMsg.lowercase()
                    val isAlreadyAccepted = lowerErr.contains("already in mempool") ||
                        lowerErr.contains("already exists") ||
                        lowerErr.contains("already known") ||
                        lowerErr.contains("transaction already")
                    // Mintlayer Core v1.5.0: POST /api/v2/transaction no longer echoes raw node error
                    // strings and instead returns generic "Transaction submission failed" on rejection
                    // (including duplicate-in-mempool submissions). Probe GET /transaction/{expectedTxId}
                    // to distinguish already-accepted transactions from genuine node rejections.
                    val isGenericV150Rejection = lowerErr.contains("transaction submission failed")
                    // P3-7: On ambiguous HTTP 5xx, 408, or 429 broadcast outcomes, probe mempool/on-chain
                    // for expectedTxId before declaring failure so already-accepted txs are never re-broadcast.
                    val isAmbiguousHttpOutcome = resp.code in 500..599 || resp.code == 408 || resp.code == 429
                    if ((isAlreadyAccepted || isAmbiguousHttpOutcome || isGenericV150Rejection) && cleanExpectedTxId.length >= 32) {
                        val existing = fetchTransactionDetailJson(cleanExpectedTxId)
                        if (existing != null) {
                            return@withContext Result.success(cleanExpectedTxId)
                        }
                        if (isAmbiguousHttpOutcome) {
                            delay(minOf(config.baseRetryDelayMs.coerceAtLeast(1L), 350L))
                            val retryExisting = fetchTransactionDetailJson(cleanExpectedTxId)
                            if (retryExisting != null) {
                                return@withContext Result.success(cleanExpectedTxId)
                            }
                        }
                    }
                    val prefix = if (isAmbiguousHttpOutcome) "Broadcast status ambiguous" else "Broadcast rejected"
                    val formattedReason = if (isGenericV150Rejection) {
                        "Transaction submission failed — node did not accept transaction (verify inputs are unspent, fee rate is sufficient, and outputs obey Mainnet rules)."
                    } else {
                        errMsg
                    }
                    return@withContext Result.failure(
                        IOException("$prefix (HTTP ${resp.code}): $formattedReason")
                    )
                }
                val txId = when {
                    respBody.startsWith("{") -> {
                        val obj = JSONObject(respBody)
                        obj.optCleanString("tx_id").ifBlank { obj.optCleanString("id") }
                    }
                    else -> respBody.trim('"').trim()
                }
                if (txId.isBlank()) {
                    Result.failure(IOException("Broadcast succeeded but returned empty tx_id"))
                } else {
                    Result.success(txId)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ioe: IOException) {
            if (cleanExpectedTxId.length >= 32) {
                val existing = runCatching { fetchTransactionDetailJson(cleanExpectedTxId) }.getOrNull()
                if (existing != null) {
                    return@withContext Result.success(cleanExpectedTxId)
                }
            }
            Result.failure(ioe)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    data class FetchedTransactionDetail(
        val httpStatus: Int,
        val json: JSONObject?,
        val fromCache: Boolean
    )

    /**
     * Fetches full transaction JSON (`GET /api/v2/transaction/{tx_id}`), reporting whether the payload
     * came from [confirmedTxDetailCache] (`fromCache = true`) or a fresh network response (`fromCache = false`),
     * so callers never compute `chainTip - confirmations + 1` from stale cached `confirmations`.
     */
    suspend fun fetchTransactionDetailFreshness(txId: String): FetchedTransactionDetail = withContext(Dispatchers.IO) {
        val clean = txId.trim().lowercase()
        if (clean.length < 32) return@withContext FetchedTransactionDetail(400, null, fromCache = false)
        confirmedTxDetailCache[clean]?.let { cachedBody ->
            runCatching { JSONObject(cachedBody) }.getOrNull()?.let {
                return@withContext FetchedTransactionDetail(200, it, fromCache = true)
            }
        }
        fetchTransactionDetailUncachedInternal(clean)
    }

    /**
     * Fetches full transaction JSON (`GET /api/v2/transaction/{tx_id}`) directly from the network,
     * bypassing [confirmedTxDetailCache] reads (while refreshing the cache for confirmed txs).
     */
    suspend fun fetchTransactionJsonUncached(txId: String): JSONObject? = withContext(Dispatchers.IO) {
        val clean = txId.trim().lowercase()
        if (clean.length < 32) return@withContext null
        fetchTransactionDetailUncachedInternal(clean).json
    }

    private suspend fun fetchTransactionDetailUncachedInternal(cleanTxId: String): FetchedTransactionDetail {
        val url = buildApiUrl("transaction", cleanTxId)
            ?: return FetchedTransactionDetail(400, null, fromCache = false)
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return FetchedTransactionDetail(payload.httpStatus, null, fromCache = false)
        val body = payload.body ?: return FetchedTransactionDetail(payload.httpStatus, null, fromCache = false)
        val parsed = runCatching { JSONObject(body) }.getOrNull()
            ?: return FetchedTransactionDetail(payload.httpStatus, null, fromCache = false)
        val hasBlockId = parsed.optCleanString("block_id").isNotBlank()
        val hasBlockHeight = parsed.has("block_height") && !parsed.isNull("block_height") && parsed.optLong("block_height", -1L) >= 0L
        if (hasBlockId || hasBlockHeight) {
            confirmedTxDetailCache[cleanTxId] = body
        }
        return FetchedTransactionDetail(payload.httpStatus, parsed, fromCache = false)
    }

    /**
     * Fetches full transaction JSON (`GET /api/v2/transaction/{tx_id}`) along with its HTTP status
     * so callers can distinguish HTTP `503 CatchupInProgress` / `429` from genuine HTTP `404`.
     */
    suspend fun fetchTransactionDetailWithStatus(txId: String): Pair<Int, JSONObject?> {
        val res = fetchTransactionDetailFreshness(txId)
        return res.httpStatus to res.json
    }

    /**
     * Fetches full transaction JSON (`GET /api/v2/transaction/{tx_id}`) for either confirmed
     * or pending mempool transactions. Shared between Wallet History and Phase 5 Block Explorer.
     */
    suspend fun fetchTransactionDetailJson(txId: String): JSONObject? =
        fetchTransactionDetailWithStatus(txId).second

    /**
     * Fetches active delegations for a Mainnet address (`GET /api/v2/address/{address}/delegations`)
     * with HTTP status, handling both legacy `[...]` arrays and Core v1.5.0 `{ "items": [...], "truncated": true }`.
     */
    suspend fun fetchAddressDelegationsListingWithStatus(address: String): Pair<Int, ParsedApiListingResult?> = withContext(Dispatchers.IO) {
        val clean = address.trim()
        if (!MintlayerBech32mCodec.validate(clean).isValidMainnet) return@withContext 400 to null
        val url = buildApiUrl("address", clean, "delegations") ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        payload.httpStatus to parsePossiblyTruncatedJsonArray(payload.body, "delegations", "data")
    }

    /**
     * Fetches active delegations for a Mainnet address (`GET /api/v2/address/{address}/delegations`),
     * handling both legacy `[...]` arrays and Core v1.5.0 `{ "items": [...], "truncated": true }`.
     */
    suspend fun fetchAddressDelegationsListing(address: String): ParsedApiListingResult? =
        fetchAddressDelegationsListingWithStatus(address).second

    /**
     * Fetches active delegations for a Mainnet address (`GET /api/v2/address/{address}/delegations`).
     */
    suspend fun fetchAddressDelegationsJson(address: String): JSONArray? =
        fetchAddressDelegationsListing(address)?.items

    /**
     * Fetches delegators for a staking pool (`GET /api/v2/pool/{pool_id}/delegations`) with HTTP status,
     * handling both legacy `[...]` arrays and Core v1.5.0 `{ "items": [...], "truncated": true }`.
     */
    suspend fun fetchPoolDelegationsListingWithStatus(poolId: String): Pair<Int, ParsedApiListingResult?> = withContext(Dispatchers.IO) {
        val clean = poolId.trim()
        if (!clean.startsWith("mpool1", ignoreCase = true) || !MintlayerBech32mCodec.validate(clean).isValidMainnet) {
            return@withContext 400 to null
        }
        val url = buildApiUrl("pool", clean, "delegations") ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        payload.httpStatus to parsePossiblyTruncatedJsonArray(payload.body, "delegations", "data")
    }

    /**
     * Fetches delegators for a staking pool (`GET /api/v2/pool/{pool_id}/delegations`),
     * handling both legacy `[...]` arrays and Core v1.5.0 `{ "items": [...], "truncated": true }`.
     */
    suspend fun fetchPoolDelegationsListing(poolId: String): ParsedApiListingResult? =
        fetchPoolDelegationsListingWithStatus(poolId).second

    /**
     * Fetches authoritative single delegation state (`GET /api/v2/delegation/{delegation_id}`)
     * along with its HTTP status.
     */
    suspend fun fetchDelegationDetailWithStatus(delegationId: String): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val clean = delegationId.trim()
        if (!clean.startsWith("mdelg1", ignoreCase = true)) return@withContext 400 to null
        val url = buildApiUrl("delegation", clean) ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        val json = parseOrderJsonObject(payload.body)
        payload.httpStatus to json
    }

    /**
     * Fetches authoritative single delegation state (`GET /api/v2/delegation/{delegation_id}`),
     * including `next_nonce`, `pool_id`, `spend_destination`, and live `balance`.
     */
    suspend fun fetchDelegationDetailJson(delegationId: String): JSONObject? =
        fetchDelegationDetailWithStatus(delegationId).second

    /**
     * Fetches open native DEX (`mordr1`) orders (`GET /api/v2/order?offset=...&items=...`).
     * Enforces Core v1.5.0's legacy `offset <= 1_000_000` cap so requests never trigger HTTP 400.
     */
    suspend fun fetchOpenOrdersJson(offset: Int = 0, items: Int = 50): JSONArray? = withContext(Dispatchers.IO) {
        if (offset > MAX_LEGACY_PAGINATION_OFFSET) return@withContext JSONArray()
        val url = buildApiUrl(
            "order",
            queryParams = mapOf(
                "offset" to offset.coerceIn(0, MAX_LEGACY_PAGINATION_OFFSET).toString(),
                "items" to items.coerceIn(1, 100).toString()
            )
        ) ?: return@withContext null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext null
        val safeBody = payload.body?.let { preserveUnsigned64OrderNonces(it) }
        parsePossiblyTruncatedJsonArray(safeBody, "orders", "data")?.items
    }

    /**
     * Fetches live pair order-book depth (`GET /api/v2/order-book/{ask_currency}/{give_currency}`),
     * forward-compatible with Core v1.5.0 object responses carrying `"truncated": true`.
     */
    suspend fun fetchOrderBookJson(
        askCurrency: String,
        giveCurrency: String
    ): JSONObject? = withContext(Dispatchers.IO) {
        val cleanAsk = askCurrency.trim()
        val cleanGive = giveCurrency.trim()
        if (cleanAsk.isEmpty() || cleanGive.isEmpty()) return@withContext null
        val url = buildApiUrl("order-book", cleanAsk, cleanGive) ?: return@withContext null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext null
        runCatching { JSONObject(payload.body!!) }.getOrNull()
    }

    /**
     * Fetches a single tip-pinned page of unconcluded native DEX (`mordr1`) orders owned by
     * [address] (`GET /api/v2/address/{address}/orders?items=...&cursor=...`, added in Core v1.5.3).
     *
     * Handles Core v1.5.3 protocol contracts strictly:
     *  - Sends only `items` (1..100) and optional non-blank `cursor` (unknown/duplicate params return 400).
     *  - Maps HTTP 404 -> [AddressOrdersFetchStatus.NOT_SUPPORTED] (graceful pre-v1.5.3 fallback).
     *  - Maps HTTP 409 -> [AddressOrdersFetchStatus.STALE_CURSOR] (tip moved; caller must discard & restart).
     *  - Maps HTTP 503 / 429 / network failure -> [AddressOrdersFetchStatus.CATCHUP_OR_RETRY].
     */
    suspend fun fetchAddressOrdersPage(
        address: String,
        items: Int = 50,
        cursor: String? = null
    ): AddressOrdersPageResult = withContext(Dispatchers.IO) {
        val cleanAddr = address.trim()
        if (cleanAddr.isEmpty() || !MintlayerNetwork.isMainnetAddress(cleanAddr)) {
            return@withContext AddressOrdersPageResult(
                status = AddressOrdersFetchStatus.ERROR,
                httpStatus = 400
            )
        }
        val query = LinkedHashMap<String, String>(2)
        query["items"] = items.coerceIn(1, 100).toString()
        val cleanCursor = cursor?.trim().orEmpty()
        if (cleanCursor.isNotEmpty()) {
            query["cursor"] = cleanCursor
        }
        val url = buildApiUrl("address", cleanAddr, "orders", queryParams = query)
            ?: return@withContext AddressOrdersPageResult(
                status = AddressOrdersFetchStatus.ERROR,
                httpStatus = 400
            )
        val payload = executeGetWithRetry(
            url,
            fastAbortOn503BodyMatch = { isCatchupInProgressBody(it) }
        )
        if (!payload.isSuccess) {
            val status = when {
                payload.httpStatus == 404 -> AddressOrdersFetchStatus.NOT_SUPPORTED
                payload.httpStatus == 409 -> AddressOrdersFetchStatus.STALE_CURSOR
                payload.httpStatus == 503 || payload.httpStatus == 429 || payload.httpStatus == 0 || payload.httpStatus >= 500 ->
                    AddressOrdersFetchStatus.CATCHUP_OR_RETRY
                else -> AddressOrdersFetchStatus.ERROR
            }
            return@withContext AddressOrdersPageResult(
                status = status,
                httpStatus = payload.httpStatus
            )
        }
        val root = parseOrderJsonObject(payload.body)
            ?: return@withContext AddressOrdersPageResult(
                status = AddressOrdersFetchStatus.ERROR,
                httpStatus = payload.httpStatus
            )
        val ordersArr = root.optJSONArray("orders")
            ?: return@withContext AddressOrdersPageResult(
                status = AddressOrdersFetchStatus.ERROR,
                httpStatus = payload.httpStatus
            )
        val rows = ArrayList<JSONObject>(ordersArr.length())
        for (i in 0 until ordersArr.length()) {
            ordersArr.optJSONObject(i)?.let { rows.add(it) }
        }
        val blockId = root.optCleanString("block_id")
        val blockHeight = root.optLong("block_height", -1L).takeIf { it >= 0L } ?: 0L
        val complete = root.optBoolean("complete", false)
        val nextCursor = if (root.has("next_cursor") && !root.isNull("next_cursor")) {
            root.optCleanString("next_cursor").takeIf { it.isNotEmpty() }
        } else {
            null
        }
        AddressOrdersPageResult(
            status = AddressOrdersFetchStatus.OK,
            blockId = blockId,
            blockHeight = blockHeight,
            orders = rows,
            nextCursor = nextCursor,
            complete = complete,
            httpStatus = payload.httpStatus
        )
    }

    /**
     * Walks all unconcluded orders for [address] via Core v1.5.3 `GET /api/v2/address/{address}/orders`,
     * verifying identical `(block_id, block_height)` across every page and discarding/restarting
     * the entire walk cleanly on HTTP 409 `stale_cursor` or tip advancement.
     */
    suspend fun fetchAllUnconcludedOrdersForAddress(
        address: String,
        itemsPerPage: Int = 50,
        maxPages: Int = 20,
        maxTipRestarts: Int = 2
    ): AddressOrdersWalkResult {
        val boundedPages = maxPages.coerceIn(1, 50)
        val boundedRestarts = maxTipRestarts.coerceIn(0, 5)
        for (attempt in 0..boundedRestarts) {
            var cursor: String? = null
            var pinnedBlockId = ""
            var pinnedBlockHeight = 0L
            val collected = ArrayList<JSONObject>()
            val seenCursors = HashSet<String>()
            var restartWalk = false
            for (pageIndex in 0 until boundedPages) {
                val page = fetchAddressOrdersPage(
                    address = address,
                    items = itemsPerPage,
                    cursor = cursor
                )
                if (page.status == AddressOrdersFetchStatus.STALE_CURSOR) {
                    restartWalk = true
                    break
                }
                if (page.status != AddressOrdersFetchStatus.OK) {
                    return AddressOrdersWalkResult(
                        status = page.status,
                        blockId = pinnedBlockId,
                        blockHeight = pinnedBlockHeight,
                        orders = emptyList(),
                        complete = false
                    )
                }
                if (pageIndex == 0) {
                    pinnedBlockId = page.blockId
                    pinnedBlockHeight = page.blockHeight
                } else if (page.blockId != pinnedBlockId || page.blockHeight != pinnedBlockHeight) {
                    // Indexed tip moved between pages; discard entire walk and restart cleanly.
                    restartWalk = true
                    break
                }
                collected.addAll(page.orders)
                if (page.complete) {
                    return AddressOrdersWalkResult(
                        status = AddressOrdersFetchStatus.OK,
                        blockId = pinnedBlockId,
                        blockHeight = pinnedBlockHeight,
                        orders = collected,
                        complete = true
                    )
                }
                val next = page.nextCursor
                if (next.isNullOrBlank() || !seenCursors.add(next)) {
                    // Malformed or repeating cursor on incomplete page: fail closed without claiming complete.
                    return AddressOrdersWalkResult(
                        status = AddressOrdersFetchStatus.ERROR,
                        blockId = pinnedBlockId,
                        blockHeight = pinnedBlockHeight,
                        orders = collected,
                        complete = false
                    )
                }
                cursor = next
            }
            if (!restartWalk) {
                // Reached page cap cleanly on a single tip without `complete == true`.
                return AddressOrdersWalkResult(
                    status = AddressOrdersFetchStatus.OK,
                    blockId = pinnedBlockId,
                    blockHeight = pinnedBlockHeight,
                    orders = collected,
                    complete = false
                )
            }
        }
        return AddressOrdersWalkResult(
            status = AddressOrdersFetchStatus.STALE_CURSOR,
            orders = emptyList(),
            complete = false
        )
    }

    /**
     * Fetches authoritative live state for a single native DEX order (`GET /api/v2/order/{order_id}`)
     * along with its HTTP status.
     */
    suspend fun fetchOrderDetailWithStatus(orderId: String): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val clean = orderId.trim()
        if (!clean.startsWith("mordr1", ignoreCase = true)) return@withContext 400 to null
        val url = buildApiUrl("order", clean) ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        val json = parseOrderJsonObject(payload.body)
        payload.httpStatus to json
    }

    /**
     * Fetches authoritative live state for a single native DEX order (`GET /api/v2/order/{order_id}`),
     * including `initially_asked`, `initially_given`, `ask_balance`, `give_balance`, `next_nonce`,
     * and `conclude_destination`.
     */
    suspend fun fetchOrderDetailJson(orderId: String): JSONObject? =
        fetchOrderDetailWithStatus(orderId).second

    /**
     * Fetches MLS-01 NFT metadata (`GET /api/v2/nft/{token_id}`) when checking NFT holdings.
     */
    suspend fun fetchNftMetadataJson(nftId: String): JSONObject? = withContext(Dispatchers.IO) {
        val clean = nftId.trim()
        if (clean.isBlank()) return@withContext null
        val url = buildApiUrl("nft", clean) ?: return@withContext null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext null
        runCatching { JSONObject(payload.body!!) }.getOrNull()
    }

    // =========================================================================
    // PHASE 5: BUILT-IN MOBILE BLOCK EXPLORER API v2 ENDPOINTS
    // =========================================================================

    /**
     * Fetches the live Mainnet chain tip (`GET /api/v2/chain/tip`) returning `block_height` & `block_id`.
     */
    suspend fun fetchChainTipJson(): JSONObject? = withContext(Dispatchers.IO) {
        val url = buildApiUrl("chain", "tip") ?: return@withContext null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext null
        runCatching { JSONObject(payload.body!!) }.getOrNull()
    }

    /**
     * Resolves the canonical Mainnet block ID at [height] (`GET /api/v2/chain/{height}`)
     * along with its HTTP status.
     */
    suspend fun fetchBlockIdAtHeightWithStatus(height: Long): Pair<Int, String?> = withContext(Dispatchers.IO) {
        if (height < 0L) return@withContext 400 to null
        val url = buildApiUrl("chain", height.toString()) ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        val raw = payload.body.orEmpty().trim().trim('"').trim()
        payload.httpStatus to raw.takeIf { it.length == 64 }
    }

    /**
     * Resolves the canonical Mainnet block ID at [height] (`GET /api/v2/chain/{height}`).
     */
    suspend fun fetchBlockIdAtHeight(height: Long): String? =
        fetchBlockIdAtHeightWithStatus(height).second

    private fun parsePositiveLongField(json: JSONObject, key: String): Long? {
        if (!json.has(key) || json.isNull(key)) return null
        return when (val raw = json.opt(key)) {
            is Number -> raw.toLong().takeIf { it > 0L }
            is String -> raw.trim().toLongOrNull()?.takeIf { it > 0L }
            else -> null
        }
    }

    internal fun parseBlockHeightFromJson(json: JSONObject): Long? {
        return parsePositiveLongField(json, "height")
            ?: parsePositiveLongField(json, "block_height")
            ?: json.optJSONObject("header")?.let { hdr ->
                parsePositiveLongField(hdr, "height") ?: parsePositiveLongField(hdr, "block_height")
            }
    }

    /**
     * Resolves and caches the immutable block height for a confirmed Mainnet block ID
     * via `GET /api/v2/block/{block_id}`. Caches only positive heights (`> 0L`).
     */
    suspend fun fetchBlockHeightById(blockId: String): Long? = withContext(Dispatchers.IO) {
        val clean = blockId.trim().lowercase()
        if (clean.length != 64) return@withContext null
        blockHeightByIdCache[clean]?.let { return@withContext it }
        val url = buildApiUrl("block", clean) ?: return@withContext null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext null
        val height = runCatching {
            parseBlockHeightFromJson(JSONObject(payload.body!!))
        }.getOrNull()
        if (height != null && height > 0L) {
            blockHeightByIdCache[clean] = height
        }
        height
    }

    /**
     * Blocking variant of [fetchBlockHeightById] for synchronous repository scan pipelines.
     */
    fun fetchBlockHeightByIdBlocking(blockId: String): Long? {
        val clean = blockId.trim().lowercase()
        if (clean.length != 64) return null
        blockHeightByIdCache[clean]?.let { return it }
        val url = buildApiUrl("block", clean) ?: return null
        val payload = executeGetBlocking(url)
        if (!payload.isSuccess) return null
        val height = runCatching {
            parseBlockHeightFromJson(JSONObject(payload.body!!))
        }.getOrNull()
        if (height != null && height > 0L) {
            blockHeightByIdCache[clean] = height
        }
        return height
    }

    /**
     * Fetches a full Mainnet block (`GET /api/v2/block/{block_id}`) along with its HTTP status.
     */
    suspend fun fetchBlockDetailWithStatus(blockId: String): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val clean = blockId.trim().lowercase()
        if (clean.length != 64) return@withContext 400 to null
        val url = buildApiUrl("block", clean) ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        val json = runCatching { JSONObject(payload.body!!) }.getOrNull()
        json?.let { parseBlockHeightFromJson(it) }?.takeIf { it > 0L }?.let { h ->
            blockHeightByIdCache[clean] = h
        }
        payload.httpStatus to json
    }

    /**
     * Fetches a full Mainnet block (`GET /api/v2/block/{block_id}`) including header, miner pool,
     * reward outputs, and included transactions.
     */
    suspend fun fetchBlockDetailJson(blockId: String): JSONObject? =
        fetchBlockDetailWithStatus(blockId).second

    /**
     * Fetches live Mainnet native ML coin supply & staking statistics (`GET /api/v2/statistics/coin`).
     */
    suspend fun fetchCoinStatisticsJson(): JSONObject? = withContext(Dispatchers.IO) {
        val url = buildApiUrl("statistics", "coin") ?: return@withContext null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext null
        runCatching { JSONObject(payload.body!!) }.getOrNull()
    }

    /**
     * Fetches live Mainnet staking pool details (`GET /api/v2/pool/{pool_id}`) along with its HTTP status.
     */
    suspend fun fetchPoolDetailWithStatus(poolId: String): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val clean = poolId.trim()
        if (!clean.startsWith("mpool1", ignoreCase = true)) return@withContext 400 to null
        val url = buildApiUrl("pool", clean) ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        val json = parseOrderJsonObject(payload.body)
        payload.httpStatus to json
    }

    /**
     * Fetches live Mainnet staking pool details (`GET /api/v2/pool/{pool_id}`).
     */
    suspend fun fetchPoolDetailJson(poolId: String): JSONObject? =
        fetchPoolDetailWithStatus(poolId).second

    /**
     * Fetches live MLS-01 token metadata & supply (`GET /api/v2/token/{token_id}`) along with its HTTP status.
     */
    suspend fun fetchTokenDetailWithStatus(tokenId: String): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val clean = tokenId.trim()
        if (!clean.startsWith("mmltk1", ignoreCase = true)) return@withContext 400 to null
        val url = buildApiUrl("token", clean) ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        val json = parseOrderJsonObject(payload.body)
        payload.httpStatus to json
    }

    /**
     * Fetches live MLS-01 token metadata & supply (`GET /api/v2/token/{token_id}`).
     */
    suspend fun fetchTokenDetailJson(tokenId: String): JSONObject? =
        fetchTokenDetailWithStatus(tokenId).second

    /**
     * Fetches raw address summary JSON (`GET /api/v2/address/{address}`) along with its HTTP status
     * so callers (e.g. Mobile Block Explorer) can distinguish HTTP `503 CatchupInProgress` / `429`
     * from genuine HTTP `404` / unused addresses.
     */
    suspend fun fetchAddressDetailWithStatus(address: String): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
        val clean = address.trim()
        if (!MintlayerBech32mCodec.validate(clean).isValidMainnet) return@withContext 400 to null
        val url = buildApiUrl("address", clean) ?: return@withContext 400 to null
        val payload = executeGetWithRetry(url)
        if (!payload.isSuccess) return@withContext payload.httpStatus to null
        val json = parseOrderJsonObject(payload.body)
        payload.httpStatus to json
    }

    companion object {
        private val ATOMS_PER_ML_DECIMAL = BigDecimal("100000000000")
        internal val DEFAULT_FALLBACK_FEERATE_ATOMS_PER_KB = BigInteger("100000000000") // 1.0 ML / KB
        private val MAX_SAFE_FEERATE_ATOMS_PER_KB = BigInteger("5000000000000") // 50.0 ML / KB hard safety ceiling
        const val MAX_LEGACY_PAGINATION_OFFSET = 1_000_000
        private const val MAX_SSE_EVENT_BYTES = 256 * 1024
        private const val MAX_SSE_DRAIN_CHARS_PER_LINE = MAX_SSE_EVENT_BYTES * 4

        internal data class BoundedSseLine(
            val line: String,
            val truncated: Boolean
        )

        /**
         * Reads a single SSE line terminated by `\n`, `\r\n`, or `\r` without buffering more than
         * [maxChars] characters in memory, preventing OOM DoS from unbounded newline-less frames.
         */
        internal fun readBoundedSseLine(
            reader: BufferedReader,
            maxChars: Int = MAX_SSE_EVENT_BYTES
        ): BoundedSseLine? {
            val safeMax = maxChars.coerceAtLeast(1)
            val hardDrainCap = maxOf(safeMax * 4, MAX_SSE_DRAIN_CHARS_PER_LINE)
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
                    throw IOException("SSE line exceeded hard safety cap ($hardDrainCap chars without newline)")
                }
                if (sb.length < safeMax) {
                    sb.append(ch.toChar())
                } else {
                    truncated = true
                }
            }
        }
        private val IPFS_GATEWAYS = listOf(
            "https://w3s.link/ipfs",
            "https://dweb.link/ipfs",
            "https://ipfs.io/ipfs"
        )

        /**
         * Parses Mintlayer Core v1.5.0 capped listing responses (`api-server/web-server/src/api/v2.rs`):
         *  - Plain JSON array `[...]` -> `ParsedApiListingResult(items, isTruncated = false)`
         *  - Capped JSON object `{ "items": [...], "truncated": true }` (or fallback object array key) ->
         *    `ParsedApiListingResult(items, isTruncated = root.optBoolean("truncated", false))`
         * Never throws `JSONException`; returns `null` if the payload is blank or malformed.
         */
        fun parsePossiblyTruncatedJsonArray(
            body: String?,
            vararg fallbackObjectArrayKeys: String
        ): ParsedApiListingResult? {
            val trimmed = body?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return runCatching {
                when {
                    trimmed.startsWith("[") -> ParsedApiListingResult(
                        items = JSONArray(trimmed),
                        isTruncated = false
                    )
                    trimmed.startsWith("{") -> {
                        val root = JSONObject(trimmed)
                        var arr: JSONArray? = root.optJSONArray("items")
                        if (arr == null) {
                            for (key in fallbackObjectArrayKeys) {
                                arr = root.optJSONArray(key)
                                if (arr != null) break
                            }
                        }
                        // Defensive fallback: if a Core v1.5+ capped response wraps rows under another
                        // array key alongside `"truncated"`, extract the sole JSONArray field cleanly.
                        if (arr == null && root.has("truncated")) {
                            var soleArray: JSONArray? = null
                            var arrayFieldCount = 0
                            val keys = root.keys()
                            while (keys.hasNext()) {
                                val candidate = root.optJSONArray(keys.next())
                                if (candidate != null) {
                                    soleArray = candidate
                                    arrayFieldCount++
                                }
                            }
                            if (arrayFieldCount == 1) {
                                arr = soleArray
                            }
                        }
                        if (arr == null) return@runCatching null
                        ParsedApiListingResult(
                            items = arr,
                            isTruncated = root.optBoolean("truncated", false)
                        )
                    }
                    else -> null
                }
            }.getOrNull()
        }

        /**
         * Parses Mintlayer API v2 `confirmations` across all Core v1.5.0 wire representations:
         * numeric (`0`, `12`), string (`"0"`, `"12"`), or `null` / absent (pending mempool tx).
         */
        fun parseOptionalConfirmationsLong(json: JSONObject): Long? {
            if (!json.has("confirmations") || json.isNull("confirmations")) return null
            return when (val raw = json.opt("confirmations")) {
                is Number -> raw.toLong().takeIf { it >= 0L }
                is String -> raw.trim().toLongOrNull()?.takeIf { it >= 0L }
                else -> null
            }
        }

        fun parseConfirmationsLong(json: JSONObject): Long =
            parseOptionalConfirmationsLong(json) ?: 0L

        /**
         * Parses Mintlayer Core v1.5.3 explicit `ask_decimals` / `give_decimals` fields.
         * Critically preserves JSON `null` (unknown unissued token precision) as Kotlin `null`
         * instead of coercing it to `0`.
         */
        fun parseExplicitOrderDecimalsOrNull(obj: JSONObject?, key: String): Int? {
            if (obj == null || !obj.has(key) || obj.isNull(key)) return null
            return when (val raw = obj.opt(key)) {
                is Number -> {
                    val d = raw.toDouble()
                    if (d.isFinite() && d == kotlin.math.floor(d) && d in 0.0..18.0) d.toInt() else null
                }
                is String -> raw.trim().toIntOrNull()?.takeIf { it in 0..18 }
                else -> null
            }
        }

        /**
         * Returns `true` when [obj] explicitly includes [key] with JSON `null` (Core v1.5.3
         * unknown precision for an unissued token reference).
         */
        fun hasExplicitNullOrderDecimals(obj: JSONObject?, key: String): Boolean {
            if (obj == null) return false
            return obj.has(key) && obj.isNull(key)
        }

        /**
         * Preserves lossless unsigned 64-bit integer values (`> Long.MAX_VALUE`, such as `u64::MAX`
         * = `18446744073709551615` in Mintlayer Core v1.5.3 `rows.json`) on `"nonce"` / `"next_nonce"`
         * fields before `org.json.JSONObject` parses them into lossy IEEE-754 `Double`s.
         */
        fun preserveUnsigned64OrderNonces(rawJson: String): String {
            if (rawJson.length < 19 || !rawJson.contains("nonce")) return rawJson
            val len = rawJson.length
            val out = StringBuilder(len + 16)
            var i = 0
            var modified = false
            while (i < len) {
                val ch = rawJson[i]
                if (ch != '"') {
                    out.append(ch)
                    i++
                    continue
                }
                val strStart = i
                i++
                var escaped = false
                while (i < len) {
                    val sc = rawJson[i]
                    if (escaped) {
                        escaped = false
                    } else if (sc == '\\') {
                        escaped = true
                    } else if (sc == '"') {
                        i++
                        break
                    }
                    i++
                }
                val token = rawJson.substring(strStart, i)
                out.append(token)
                if (token != "\"nonce\"" && token != "\"next_nonce\"") continue

                var wsEnd = i
                while (wsEnd < len && rawJson[wsEnd].isWhitespace()) wsEnd++
                if (wsEnd >= len || rawJson[wsEnd] != ':') continue

                var valStart = wsEnd + 1
                while (valStart < len && rawJson[valStart].isWhitespace()) valStart++
                if (valStart >= len || rawJson[valStart] !in '0'..'9') continue

                var numEnd = valStart
                while (numEnd < len && rawJson[numEnd] in '0'..'9') numEnd++
                if (numEnd < len && (rawJson[numEnd] == '.' || rawJson[numEnd] == 'e' || rawJson[numEnd] == 'E')) {
                    continue
                }
                val digits = rawJson.substring(valStart, numEnd)
                val exceedsSignedLongMax = digits.length > 19 ||
                    (digits.length == 19 && digits > "9223372036854775807")
                if (exceedsSignedLongMax) {
                    out.append(rawJson, i, valStart)
                    out.append('"').append(digits).append('"')
                    i = numEnd
                    modified = true
                }
            }
            return if (modified) out.toString() else rawJson
        }

        /**
         * Parses an order or order-page JSON object while losslessly preserving unsigned 64-bit
         * `nonce` / `next_nonce` integers (`> Long.MAX_VALUE`).
         */
        fun parseOrderJsonObject(rawJson: String?): JSONObject? {
            if (rawJson.isNullOrBlank()) return null
            return runCatching { JSONObject(preserveUnsigned64OrderNonces(rawJson)) }.getOrNull()
        }

        /**
         * Returns `true` when an order JSON object explicitly indicates frozen state across
         * Core v1.5.3 (`"frozen": true`) and legacy aliases (`"is_frozen": true`).
         */
        fun isOrderFrozen(obj: JSONObject?): Boolean {
            if (obj == null) return false
            return obj.optBoolean("frozen", false) || obj.optBoolean("is_frozen", false)
        }

        /**
         * Returns `true` when an order JSON object explicitly indicates concluded state across
         * Core v1.5.3 (`"concluded": true`) and legacy aliases (`"is_concluded": true`).
         */
        fun isOrderConcluded(obj: JSONObject?): Boolean {
            if (obj == null) return false
            return obj.optBoolean("concluded", false) || obj.optBoolean("is_concluded", false)
        }

        /**
         * Returns `true` when the API response carries an explicit non-null `"concluded"` or
         * `"is_concluded"` boolean flag (Core v1.5.3+).
         */
        fun hasExplicitOrderConcludedFlag(obj: JSONObject?): Boolean {
            if (obj == null) return false
            return (obj.has("concluded") && !obj.isNull("concluded")) ||
                (obj.has("is_concluded") && !obj.isNull("is_concluded"))
        }

        /**
         * Extracts the unsigned 64-bit order `next_nonce` / `nonce` as a clean decimal string
         * without throwing on `u64::MAX` (`18446744073709551615`, Core v1.5.3 `rows.json`).
         */
        fun parseOrderNonceDisplayString(obj: JSONObject?, fallback: Long = 0L): String {
            if (obj == null) return fallback.coerceAtLeast(0L).toString()
            for (key in arrayOf("next_nonce", "nonce")) {
                if (!obj.has(key) || obj.isNull(key)) continue
                when (val raw = obj.opt(key)) {
                    is BigInteger -> if (raw >= BigInteger.ZERO) return raw.toString()
                    is Long -> if (raw >= 0L) return raw.toString()
                    is Int -> if (raw >= 0) return raw.toString()
                    is String -> {
                        val trimmed = raw.trim()
                        if (trimmed.isNotEmpty() && trimmed.all { it.isDigit() }) return trimmed
                    }
                    is Number -> {
                        val d = raw.toDouble()
                        if (d.isFinite() && d >= 0.0) {
                            return BigDecimal.valueOf(d).toBigInteger().toString()
                        }
                    }
                }
            }
            return fallback.coerceAtLeast(0L).toString()
        }

        /**
         * Matches Mintlayer Core v1.5+ secondary-index catch-up HTTP 503 error payloads, including
         * the hyphenated `"Indexing catch-up in progress"` string emitted by `api-server/web-server/src/api/v2.rs`.
         */
        fun isCatchupInProgressBody(body: String?): Boolean {
            val clean = body?.trim().orEmpty()
            if (clean.isEmpty()) return false
            return clean.contains("catch-up", ignoreCase = true) ||
                clean.contains("catchup", ignoreCase = true) ||
                clean.contains("CatchupInProgress", ignoreCase = true)
        }
    }
}
