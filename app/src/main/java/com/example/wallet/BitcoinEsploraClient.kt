package com.example.wallet

import com.example.util.SharedNetworkPool
import com.example.util.readBoundedUtf8
import fr.acinq.bitcoin.Transaction
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class EsploraAddressStats(
    val address: String,
    val confirmedFundedSats: Long = 0L,
    val confirmedSpentSats: Long = 0L,
    val confirmedTxCount: Int = 0,
    val mempoolFundedSats: Long = 0L,
    val mempoolSpentSats: Long = 0L,
    val mempoolTxCount: Int = 0
) {
    val totalTxCount: Int get() = confirmedTxCount + mempoolTxCount
    val confirmedBalanceSats: Long get() = (confirmedFundedSats - confirmedSpentSats).coerceAtLeast(0L)
    val mempoolDeltaSats: Long get() = mempoolFundedSats - mempoolSpentSats
    val isUsed: Boolean get() = totalTxCount > 0 || confirmedFundedSats > 0L || mempoolFundedSats > 0L
}

data class EsploraUtxoItem(
    val txid: String,
    val vout: Int,
    val valueSats: Long,
    val confirmed: Boolean,
    val blockHeight: Long? = null
)

data class BitcoinFeeRecommendations(
    val fastestFeeSatPerVb: Int = 18,
    val halfHourFeeSatPerVb: Int = 12,
    val hourFeeSatPerVb: Int = 8,
    val economyFeeSatPerVb: Int = 4,
    val minimumFeeSatPerVb: Int = 1,
    val isLiveEstimate: Boolean = true
)

interface BitcoinEsploraPort {
    suspend fun fetchAddressStats(address: String): EsploraAddressStats?
    suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem>
    suspend fun fetchAddressTxsJson(address: String): JSONArray?
    suspend fun fetchAddressUtxosResult(address: String): Result<List<EsploraUtxoItem>> =
        try {
            Result.success(fetchAddressUtxos(address))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    suspend fun fetchAddressTxsResult(address: String): Result<JSONArray> =
        try {
            fetchAddressTxsJson(address)?.let { Result.success(it) }
                ?: Result.failure(IOException("Bitcoin Esplora failed to fetch transactions for $address"))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    suspend fun fetchTxJsonResult(txid: String): Result<JSONObject> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun fetchTxOutspendResult(txid: String, vout: Int): Result<Boolean> =
        Result.failure(UnsupportedOperationException("Not implemented"))
    suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations
    suspend fun fetchChainTipHeight(): Long?
    suspend fun fetchBtcSpotPriceUsd(): Double?
    suspend fun broadcastRawTx(rawTxHex: String): Result<String>

    /**
     * P2-5: Pins a single Esplora backend for the full duration of a wallet sync so chain tip,
     * address stats, UTXO sets, and tx history never split-brain mid-sync across different providers.
     */
    suspend fun beginPinnedSyncSession(): BitcoinEsploraPort = this
}

/**
 * Esplora / Mempool.space REST client (`https://mempool.space/api`) for non-custodial Bitcoin
 * UTXO discovery, transaction history, dynamic `sat/vB` fee estimation, BTC/USD spot pricing,
 * and raw transaction broadcast (`POST /tx`).
 */
class BitcoinEsploraClient(
    private val baseUrl: String = DEFAULT_MEMPOOL_API_BASE,
    private val fallbackBaseUrl: String = DEFAULT_FALLBACK_ESPLORA_BASE,
    private val httpClient: OkHttpClient = SharedNetworkPool.baseHttpClient.newBuilder()
        .connectionSpecs(SharedNetworkPool.tlsOnlyConnectionSpecs)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) : BitcoinEsploraPort {

    private val root = baseUrl.trim().trimEnd('/')
    private val fallbackRoot = fallbackBaseUrl.trim().trimEnd('/')
    private val broadcastHttpClient: OkHttpClient = httpClient.newBuilder()
        .retryOnConnectionFailure(false)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    internal val pinnedBackendBaseUrl: String
        get() = root

    init {
        require(root.startsWith("https://", ignoreCase = true)) {
            "Bitcoin Esplora primary endpoint must use HTTPS."
        }
        require(fallbackRoot.isEmpty() || fallbackRoot.startsWith("https://", ignoreCase = true)) {
            "Bitcoin Esplora fallback endpoint must use HTTPS."
        }
    }

    override suspend fun beginPinnedSyncSession(): BitcoinEsploraPort = withContext(Dispatchers.IO) {
        if (fallbackRoot.isBlank() || fallbackRoot == root) {
            return@withContext this@BitcoinEsploraClient
        }
        val primaryHeight = getTextWithRetry("$root/blocks/tip/height", attempts = 1)?.trim()?.toLongOrNull()
        if (primaryHeight != null && primaryHeight > 0L) {
            return@withContext BitcoinEsploraClient(
                baseUrl = root,
                fallbackBaseUrl = "",
                httpClient = httpClient
            )
        }
        val fallbackHeight = getTextWithRetry("$fallbackRoot/blocks/tip/height", attempts = 1)?.trim()?.toLongOrNull()
        if (fallbackHeight != null && fallbackHeight > 0L) {
            return@withContext BitcoinEsploraClient(
                baseUrl = fallbackRoot,
                fallbackBaseUrl = "",
                httpClient = httpClient
            )
        }
        // Neither responded cleanly during probe; pin to primary for this sync attempt so partial calls cannot split-brain.
        BitcoinEsploraClient(
            baseUrl = root,
            fallbackBaseUrl = "",
            httpClient = httpClient
        )
    }

    private fun buildEndpointUrl(base: String, vararg pathSegments: String): String? {
        val builder = base.toHttpUrlOrNull()?.newBuilder() ?: return null
        for (segment in pathSegments) {
            builder.addPathSegment(segment)
        }
        return builder.build().toString()
    }

    override suspend fun fetchAddressStats(address: String): EsploraAddressStats? = withContext(Dispatchers.IO) {
        val cleanAddress = address.trim()
        if (cleanAddress.isEmpty()) return@withContext null
        val body = getTextWithFallbackSegments("address", cleanAddress) ?: return@withContext null
        runCatching {
            val obj = JSONObject(body)
            val chain = obj.optJSONObject("chain_stats") ?: return@withContext null
            val mempool = obj.optJSONObject("mempool_stats") ?: return@withContext null
            val confirmedFunded = parseBoundedSats(chain, "funded_txo_sum") ?: return@withContext null
            val confirmedSpent = parseBoundedSats(chain, "spent_txo_sum") ?: return@withContext null
            val confirmedTxCount = chain.optInt("tx_count", 0)
            val mempoolFunded = parseBoundedSats(mempool, "funded_txo_sum") ?: return@withContext null
            val mempoolSpent = parseBoundedSats(mempool, "spent_txo_sum") ?: return@withContext null
            val mempoolTxCount = mempool.optInt("tx_count", 0)
            if (confirmedTxCount < 0 || mempoolTxCount < 0) return@withContext null
            // Verify sums cannot overflow Long/Int
            Math.addExact(confirmedTxCount, mempoolTxCount)
            Math.subtractExact(confirmedFunded, confirmedSpent)
            Math.subtractExact(mempoolFunded, mempoolSpent)
            EsploraAddressStats(
                address = cleanAddress,
                confirmedFundedSats = confirmedFunded,
                confirmedSpentSats = confirmedSpent,
                confirmedTxCount = confirmedTxCount,
                mempoolFundedSats = mempoolFunded,
                mempoolSpentSats = mempoolSpent,
                mempoolTxCount = mempoolTxCount
            )
        }.getOrNull()
    }

    override suspend fun fetchAddressUtxos(address: String): List<EsploraUtxoItem> =
        fetchAddressUtxosResult(address).getOrDefault(emptyList())

    override suspend fun fetchAddressUtxosResult(address: String): Result<List<EsploraUtxoItem>> = withContext(Dispatchers.IO) {
        val cleanAddress = address.trim()
        if (cleanAddress.isBlank()) return@withContext Result.success(emptyList())
        val body = getTextWithFallbackSegments("address", cleanAddress, "utxo")
            ?: return@withContext Result.failure(IOException("Bitcoin Esplora failed to fetch UTXOs for $cleanAddress"))
        try {
            val arr = JSONArray(body)
            val out = ArrayList<EsploraUtxoItem>(arr.length())
            var cumulativeSats = 0L
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val txid = obj.optString("txid", "").trim().lowercase(Locale.US)
                val vout = obj.optInt("vout", -1)
                val value = obj.optLong("value", -1L)
                val status = obj.optJSONObject("status")
                val confirmed = status?.optBoolean("confirmed", false) ?: false
                val height = status?.optLong("block_height", -1L)?.takeIf { it > 0L }
                if (!HEX_64_REGEX.matches(txid) || vout < 0 || value !in 1L..MAX_BTC_SATS) {
                    continue
                }
                val nextSum = try {
                    Math.addExact(cumulativeSats, value)
                } catch (ae: ArithmeticException) {
                    return@withContext Result.failure(IOException("Bitcoin Esplora UTXO sum overflow", ae))
                }
                if (nextSum > MAX_BTC_SATS) {
                    return@withContext Result.failure(
                        IOException("Bitcoin Esplora UTXO sum ($nextSum sats) exceeds maximum BTC supply")
                    )
                }
                cumulativeSats = nextSum
                out.add(EsploraUtxoItem(txid, vout, value, confirmed, height))
            }
            Result.success(out)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IOException("Invalid Bitcoin Esplora UTXO JSON response", e))
        }
    }

    override suspend fun fetchAddressTxsJson(address: String): JSONArray? =
        fetchAddressTxsResult(address).getOrNull()

    override suspend fun fetchAddressTxsResult(address: String): Result<JSONArray> = withContext(Dispatchers.IO) {
        val cleanAddress = address.trim()
        if (cleanAddress.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Bitcoin address cannot be blank."))
        }
        val firstBody = getTextWithFallbackSegments("address", cleanAddress, "txs")
            ?: return@withContext Result.failure(IOException("Bitcoin Esplora failed to fetch transactions for $cleanAddress"))
        try {
            val merged = JSONArray()
            val seenTxids = HashSet<String>()
            val seenCursors = HashSet<String>()

            fun processPage(pageArr: JSONArray): Pair<Int, String?> {
                var confirmedInPage = 0
                var lastConfirmedTxid: String? = null
                for (i in 0 until pageArr.length()) {
                    val txObj = pageArr.optJSONObject(i) ?: continue
                    val txid = txObj.optString("txid", "").trim().lowercase(Locale.US)
                    if (txid.isNotBlank()) {
                        if (seenTxids.add(txid)) {
                            merged.put(txObj)
                        }
                    } else {
                        merged.put(txObj)
                    }
                    val isConfirmed = txObj.optJSONObject("status")?.optBoolean("confirmed", false) == true
                    if (isConfirmed && txid.isNotBlank()) {
                        confirmedInPage++
                        lastConfirmedTxid = txid
                    }
                }
                return confirmedInPage to lastConfirmedTxid
            }

            var (confirmedInPage, lastConfirmedTxid) = processPage(JSONArray(firstBody))
            var pageCount = 1
            while (pageCount < MAX_TX_PAGES &&
                confirmedInPage >= ESPLORA_CONFIRMED_PAGE_SIZE &&
                lastConfirmedTxid != null &&
                seenCursors.add(lastConfirmedTxid)
            ) {
                val nextBody = getTextWithFallbackSegments(
                    "address",
                    cleanAddress,
                    "txs",
                    "chain",
                    lastConfirmedTxid
                ) ?: return@withContext Result.failure(
                    IOException("Bitcoin Esplora failed to fetch transactions page ${pageCount + 1} for $cleanAddress")
                )
                val nextArr = JSONArray(nextBody)
                if (nextArr.length() == 0) break
                val (pageConfirmed, nextCursor) = processPage(nextArr)
                confirmedInPage = pageConfirmed
                lastConfirmedTxid = nextCursor
                pageCount++
            }
            Result.success(merged)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IOException("Invalid Bitcoin Esplora tx history JSON response", e))
        }
    }

    override suspend fun fetchTxJsonResult(txid: String): Result<JSONObject> = withContext(Dispatchers.IO) {
        val cleanTxid = txid.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
        if (!HEX_64_REGEX.matches(cleanTxid)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Bitcoin txid (expected 64 hex chars)."))
        }
        val body = getTextWithFallbackSegments("tx", cleanTxid)
            ?: return@withContext Result.failure(IOException("Bitcoin Esplora failed to fetch transaction $cleanTxid"))
        try {
            Result.success(JSONObject(body))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IOException("Invalid Bitcoin Esplora tx JSON response for $cleanTxid", e))
        }
    }

    override suspend fun fetchTxOutspendResult(txid: String, vout: Int): Result<Boolean> = withContext(Dispatchers.IO) {
        val cleanTxid = txid.trim().removePrefix("0x").removePrefix("0X").lowercase(Locale.US)
        if (!HEX_64_REGEX.matches(cleanTxid)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Bitcoin txid (expected 64 hex chars)."))
        }
        if (vout < 0) {
            return@withContext Result.failure(IllegalArgumentException("Invalid Bitcoin vout ($vout)."))
        }
        val body = getTextWithFallbackSegments("tx", cleanTxid, "outspend", vout.toString())
            ?: return@withContext Result.failure(IOException("Bitcoin Esplora failed to fetch outspend for $cleanTxid:$vout"))
        try {
            val obj = JSONObject(body)
            if (!obj.has("spent") || obj.isNull("spent")) {
                return@withContext Result.failure(IOException("Missing 'spent' field in outspend response for $cleanTxid:$vout"))
            }
            Result.success(obj.getBoolean("spent"))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IOException("Invalid Bitcoin Esplora outspend JSON response for $cleanTxid:$vout", e))
        }
    }

    override suspend fun fetchRecommendedFees(): BitcoinFeeRecommendations = withContext(Dispatchers.IO) {
        parseMempoolFeesFromBase(root)?.let { return@withContext it }
        // Support Blockstream-style /fee-estimates on the same pinned backend before consulting any fallback.
        parseEsploraFeeEstimatesFromBase(root)?.let { return@withContext it }
        if (fallbackRoot.isNotBlank() && fallbackRoot != root) {
            parseEsploraFeeEstimatesFromBase(fallbackRoot)?.let { return@withContext it }
            parseMempoolFeesFromBase(fallbackRoot)?.let { return@withContext it }
        }
        BitcoinFeeRecommendations(isLiveEstimate = false)
    }

    private suspend fun parseMempoolFeesFromBase(base: String): BitcoinFeeRecommendations? {
        val body = getTextWithRetry("$base/v1/fees/recommended") ?: return null
        if (body.isBlank()) return null
        return try {
            val obj = JSONObject(body)
            val fastest = parseBoundedFeeSatPerVb(obj, "fastestFee")
            val halfHour = parseBoundedFeeSatPerVb(obj, "halfHourFee")
            val hour = parseBoundedFeeSatPerVb(obj, "hourFee")
            val economy = parseBoundedFeeSatPerVb(obj, "economyFee")
            val minimum = parseBoundedFeeSatPerVb(obj, "minimumFee")
            if (fastest != null || halfHour != null || hour != null) {
                BitcoinFeeRecommendations(
                    fastestFeeSatPerVb = fastest ?: 18,
                    halfHourFeeSatPerVb = halfHour ?: 12,
                    hourFeeSatPerVb = hour ?: 8,
                    economyFeeSatPerVb = economy ?: 4,
                    minimumFeeSatPerVb = minimum ?: 1,
                    isLiveEstimate = true
                )
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun parseEsploraFeeEstimatesFromBase(base: String): BitcoinFeeRecommendations? {
        val estBody = getTextWithRetry("$base/fee-estimates") ?: return null
        if (estBody.isBlank()) return null
        return try {
            val obj = JSONObject(estBody)
            val fastest = parseBoundedFeeSatPerVb(obj, "1")
            val halfHour = parseBoundedFeeSatPerVb(obj, "3")
            val hour = parseBoundedFeeSatPerVb(obj, "6")
            val economy = parseBoundedFeeSatPerVb(obj, "24")
                ?: parseBoundedFeeSatPerVb(obj, "20")
                ?: parseBoundedFeeSatPerVb(obj, "12")
            val minimum = parseBoundedFeeSatPerVb(obj, "144")
            if (fastest != null || halfHour != null || hour != null) {
                BitcoinFeeRecommendations(
                    fastestFeeSatPerVb = fastest ?: 18,
                    halfHourFeeSatPerVb = halfHour ?: 12,
                    hourFeeSatPerVb = hour ?: 8,
                    economyFeeSatPerVb = economy ?: 4,
                    minimumFeeSatPerVb = minimum ?: 1,
                    isLiveEstimate = true
                )
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun fetchChainTipHeight(): Long? = withContext(Dispatchers.IO) {
        getTextWithFallbackSegments("blocks", "tip", "height")?.trim()?.toLongOrNull()?.takeIf { it > 0L }
    }

    override suspend fun fetchBtcSpotPriceUsd(): Double? = withContext(Dispatchers.IO) {
        fun parseUsd(rawBody: String?): Double? {
            if (rawBody.isNullOrBlank()) return null
            return try {
                val obj = JSONObject(rawBody)
                val usd = obj.optDouble("USD", Double.NaN)
                usd.takeIf { it.isFinite() && it > 100.0 && it < 10_000_000.0 }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
        }
        val primaryUsd = parseUsd(getTextWithRetry("$root/v1/prices"))
        if (primaryUsd != null) return@withContext primaryUsd
        if (root.contains("blockstream.info", ignoreCase = true)) {
            return@withContext parseUsd(getTextWithRetry("$DEFAULT_MEMPOOL_API_BASE/v1/prices"))
        }
        null
    }

    override suspend fun broadcastRawTx(rawTxHex: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = rawTxHex.trim().removePrefix("0x").removePrefix("0X")
        if (clean.isEmpty() || clean.length % 2 != 0 ||
            !clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        ) {
            return@withContext Result.failure(IllegalArgumentException("Invalid raw Bitcoin transaction hex."))
        }
        val expectedTxid = runCatching { Transaction.read(clean).txid.toString() }.getOrNull()
        val bases = buildList {
            add(root)
            if (fallbackRoot.isNotBlank() && fallbackRoot != root) add(fallbackRoot)
        }
        var lastError: Throwable? = null
        for (base in bases) {
            val url = "$base/tx"
            try {
                val req = Request.Builder()
                    .url(url)
                    .post(clean.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .header("User-Agent", "MintlayerSurveillance-BtcClient/1.0")
                    .build()
                broadcastHttpClient.newCall(req).execute().use { resp ->
                    val respText = resp.body.readBoundedUtf8(maxBytes = MAX_BROADCAST_RESPONSE_BYTES)?.trim().orEmpty()
                    if (resp.isSuccessful) {
                        val txid = respText.ifBlank { expectedTxid.orEmpty() }
                        if (txid.isNotBlank()) {
                            return@withContext Result.success(txid)
                        }
                        throw IOException("Bitcoin broadcast returned empty txid")
                    }
                    // If server returned ambiguous 5xx/408/429 or an "already known" error, probe GET /tx/{txid}
                    // before treating broadcast as failed so we never lose track of an accepted tx.
                    val isAmbiguousOrAlreadyKnown = resp.code >= 500 ||
                        resp.code == 408 ||
                        resp.code == 429 ||
                        respText.contains("already in", ignoreCase = true) ||
                        respText.contains("txn-already-known", ignoreCase = true)
                    if (isAmbiguousOrAlreadyKnown && expectedTxid != null && probeTxExistsOnBase(base, expectedTxid)) {
                        return@withContext Result.success(expectedTxid)
                    }
                    val rejection = IOException(
                        "Bitcoin broadcast rejected (HTTP ${resp.code}): ${respText.ifBlank { "unknown error" }}"
                    )
                    lastError = rejection
                    // Hard 4xx mempool/consensus rejection (not 408/429): stop immediately instead of blindly retrying
                    if (resp.code in 400..499 && resp.code != 408 && resp.code != 429) {
                        return@withContext Result.failure(rejection)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                // Ambiguous transport error (timeout / EOF / connection reset): probe whether the tx landed before failing over
                if (expectedTxid != null && probeTxExistsOnBase(base, expectedTxid)) {
                    return@withContext Result.success(expectedTxid)
                }
                lastError = ioe
            } catch (e: Exception) {
                lastError = e
            }
        }
        Result.failure(lastError ?: IOException("Bitcoin broadcast failed across Esplora endpoints"))
    }

    private fun probeTxExistsOnBase(base: String, txid: String): Boolean {
        return try {
            val req = Request.Builder()
                .url("$base/tx/$txid")
                .get()
                .header("Accept", "application/json")
                .header("User-Agent", "MintlayerSurveillance-BtcClient/1.0")
                .build()
            broadcastHttpClient.newCall(req).execute().use { resp ->
                resp.body?.close()
                resp.isSuccessful
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        }
    }

    private fun parseBoundedSats(obj: JSONObject?, key: String): Long? {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return 0L
        val v = obj.optLong(key, -1L)
        return if (v in 0L..MAX_BTC_SATS) v else null
    }

    private fun parseBoundedFeeSatPerVb(obj: JSONObject, key: String): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val d = obj.optDouble(key, Double.NaN)
        if (!d.isFinite() || d <= 0.0) return null
        return ceil(d).toInt().coerceIn(1, MAX_FEE_SAT_PER_VB)
    }

    private suspend fun getTextWithFallbackSegments(vararg segments: String): String? {
        val primaryUrl = buildEndpointUrl(root, *segments)
        if (primaryUrl != null) {
            getTextWithRetry(primaryUrl)?.let { return it }
        }
        if (fallbackRoot.isNotBlank() && fallbackRoot != root) {
            val fallbackUrl = buildEndpointUrl(fallbackRoot, *segments)
            if (fallbackUrl != null) {
                getTextWithRetry(fallbackUrl)?.let { return it }
            }
        }
        return null
    }

    private suspend fun getTextWithRetry(url: String, attempts: Int = 2): String? {
        for (attempt in 0 until attempts) {
            var retryDelayMs: Long? = null
            var shouldAbortRetries = false
            try {
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Accept", "application/json")
                    .header("User-Agent", "MintlayerSurveillance-BtcClient/1.0")
                    .build()
                val text = httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body.readBoundedUtf8(maxBytes = MAX_ESPLORA_RESPONSE_BYTES)
                    } else {
                        if (resp.code == 429 || resp.code == 503 || resp.code == 408 || resp.code >= 500) {
                            val retryAfterSec = resp.header("Retry-After")?.trim()?.toLongOrNull()
                            retryDelayMs = retryAfterSec
                                ?.let { (it * 1_000L).coerceIn(500L, 5_000L) }
                                ?: ((600L shl attempt).coerceAtMost(3_000L))
                        } else if (resp.code in 400..499) {
                            shouldAbortRetries = true
                        }
                        null
                    }
                }
                if (text != null) return text
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IOException) {
                retryDelayMs = (500L shl attempt).coerceAtMost(2_500L)
            } catch (_: Exception) {
                shouldAbortRetries = true
            }
            if (shouldAbortRetries || attempt + 1 >= attempts) break
            delay(retryDelayMs ?: 600L)
        }
        return null
    }

    companion object {
        const val DEFAULT_MEMPOOL_API_BASE = "https://mempool.space/api"
        const val DEFAULT_FALLBACK_ESPLORA_BASE = "https://blockstream.info/api"
        const val MAX_BTC_SATS = 2_100_000_000_000_000L
        private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")
        private const val MAX_ESPLORA_RESPONSE_BYTES = 2 * 1024 * 1024
        private const val MAX_BROADCAST_RESPONSE_BYTES = 256 * 1024
        private const val MAX_FEE_SAT_PER_VB = 10_000
        private const val MAX_TX_PAGES = 4
        private const val ESPLORA_CONFIRMED_PAGE_SIZE = 25
    }
}
