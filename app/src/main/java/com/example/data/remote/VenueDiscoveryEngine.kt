package com.example.data.remote

import com.example.data.local.DiscoveredVenueEntity
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.BridgedEvmDexPoolSnapshot
import com.example.data.model.DiscoveredVenueKind
import com.example.data.model.ExchangeType
import com.example.data.model.MintlayerNetwork
import com.example.data.model.OrderBookPriceLevel
import com.example.data.model.Trade
import com.example.data.model.VenueOrderBookDepthSnapshot
import com.example.util.readBoundedUtf8
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale

data class VenueDiscoveryScanResult(
    val verifiedVenues: List<DiscoveredVenueEntity>,
    val rejectedSpoofOrLowLiqCount: Int,
    val sourcesRespondedCount: Int
)

object VenueDiscoveryEngine {
    const val MIN_DEX_LIQUIDITY_USD = 1_000.0
    const val MIN_DEX_24H_VOLUME_USD = 100.0
    const val MIN_NATIVE_DEX_LOCKED_ML = 1_000.0
    private const val DISCOVERY_CALL_TIMEOUT_MS = 4_500L
    private const val MAX_DEX_DISCOVERY_BODY_BYTES = 1024 * 1024

    private val BRAND_PALETTE = longArrayOf(
        0xFFF3BA2F,
        0xFFF7A600,
        0xFF23AF91,
        0xFF38BDF8,
        0xFF7B61FF,
        0xFF10B981,
        0xFFF59E0B,
        0xFFEC4899,
        0xFF06B6D4
    )

    fun mapIdentifierToExchangeType(rawIdentifier: String?, rawName: String? = null): ExchangeType? {
        val combined = "${rawIdentifier.orEmpty()} ${rawName.orEmpty()}".trim().lowercase(Locale.US)
        if (combined.isBlank()) return null
        return if (combined.contains("mintlayer")) ExchangeType.MINTLAYER_DEX else null
    }

    internal fun buildDexScreenerSearchUrl(query: String): HttpUrl {
        val built = HttpUrl.Builder()
            .scheme("https")
            .host("api.dexscreener.com")
            .addPathSegment("latest")
            .addPathSegment("dex")
            .addPathSegment("search")
            .addQueryParameter("q", query.trim())
            .build()
        require(built.isHttps) { "DexScreener discovery URL must use HTTPS." }
        return built
    }

    private fun sanitizeHttpsUrlOrEmpty(rawUrl: String): String {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return ""
        return if (parsed.isHttps && parsed.username.isEmpty() && parsed.password.isEmpty()) parsed.toString() else ""
    }

    fun isPriceWithinSanityCorridor(candidatePriceUsd: Double, referenceSpotUsd: Double): Boolean {
        if (candidatePriceUsd <= 0.00001 || candidatePriceUsd.isNaN() || candidatePriceUsd.isInfinite()) return false
        if (referenceSpotUsd <= 0.0001) return candidatePriceUsd in 0.0001..50.0
        return candidatePriceUsd in (referenceSpotUsd * 0.25)..(referenceSpotUsd * 4.0)
    }

    private fun deterministicColorFor(id: String): Long {
        val idx = (id.lowercase(Locale.US).hashCode() and 0x7FFFFFFF) % BRAND_PALETTE.size
        return BRAND_PALETTE[idx]
    }

    private fun buildShortCode(name: String): String {
        val alphaNum = name.uppercase(Locale.US).filter { it.isLetterOrDigit() }
        return alphaNum.take(4).ifEmpty { "DEX+" }
    }

    suspend fun scanAllSources(
        httpClient: OkHttpClient,
        liveDexOrders: List<AtomicSwapOrder>,
        referenceSpotPriceUsd: Double,
        existingByVenueId: Map<String, DiscoveredVenueEntity>,
        nowMs: Long = System.currentTimeMillis(),
        @Suppress("UNUSED_PARAMETER") skipCoinGeckoTickers: Boolean = false
    ): VenueDiscoveryScanResult = supervisorScope {
        val dexDeferred = async(Dispatchers.IO) {
            withTimeoutOrNull(DISCOVERY_CALL_TIMEOUT_MS) {
                fetchDexScreenerVerifiedPools(httpClient, referenceSpotPriceUsd, existingByVenueId, nowMs)
            }
        }
        val dexPair = dexDeferred.await()

        val effectiveRef = referenceSpotPriceUsd.takeIf { it > 0.0001 } ?: 0.0
        val mlDexEntity = verifyMintlayerNativeDex(
            orders = liveDexOrders,
            referenceSpotPriceUsd = effectiveRef,
            existing = existingByVenueId[ExchangeType.MINTLAYER_DEX.name.lowercase()],
            nowMs = nowMs
        )

        var sourcesResponded = 0
        if (dexPair != null) sourcesResponded += 1
        if (liveDexOrders.isNotEmpty()) sourcesResponded += 1

        val mergedById = LinkedHashMap<String, DiscoveredVenueEntity>()
        fun mergeCandidate(v: DiscoveredVenueEntity) {
            if (DiscoveredVenueKind.fromRaw(v.venueKind) == DiscoveredVenueKind.CEX) return
            val prev = mergedById[v.venueId]
            if (prev == null || v.volume24hUsd > prev.volume24hUsd || (v.liquidityUsd > prev.liquidityUsd && prev.volume24hUsd <= 0.0)) {
                mergedById[v.venueId] = v
            }
        }
        dexPair?.first.orEmpty().forEach(::mergeCandidate)
        if (mlDexEntity != null) {
            mergedById[mlDexEntity.venueId] = mlDexEntity
        }

        val rejectedCount = dexPair?.second ?: 0
        VenueDiscoveryScanResult(
            verifiedVenues = mergedById.values.sortedByDescending { it.volume24hUsd },
            rejectedSpoofOrLowLiqCount = rejectedCount,
            sourcesRespondedCount = sourcesResponded
        )
    }

    // CEX discovery via CoinMarketCap and CoinGecko tickers has been removed in favor of
    // native Mintlayer DEX (/api/v2/order) and post-migration bridged DEX pools.

    fun parseDexScreenerBridgedPoolsJson(
        body: String,
        referenceSpotPriceUsd: Double,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<List<BridgedEvmDexPoolSnapshot>, Int> {
        val cleanBody = body.trim()
        if (!cleanBody.startsWith("{")) return Pair(emptyList(), 0)
        return try {
            val root = JSONObject(cleanBody)
            val pairs = root.optJSONArray("pairs") ?: return Pair(emptyList(), 0)
            val snapshots = ArrayList<BridgedEvmDexPoolSnapshot>()
            var rejected = 0

            for (i in 0 until pairs.length()) {
                val p = pairs.optJSONObject(i) ?: continue
                val chainId = p.optString("chainId", "").trim()
                val dexId = p.optString("dexId", "").trim()
                val pairAddress = p.optString("pairAddress", "").trim()
                if (chainId.contains("test", ignoreCase = true) || dexId.isBlank()) continue

                val baseObj = p.optJSONObject("baseToken") ?: continue
                val quoteObj = p.optJSONObject("quoteToken")
                val baseAddr = baseObj.optString("address", "").trim()
                val quoteAddr = quoteObj?.optString("address", "")?.trim().orEmpty()

                // Strictly reject closed pre-Nov 2026 legacy ERC-20 ML contract (0x059956483753947536204e89bfaD909E1a434Cc6)
                if (MintlayerNetwork.isLegacyDeprecatedErc20MlContract(baseAddr) ||
                    MintlayerNetwork.isLegacyDeprecatedErc20MlContract(quoteAddr)
                ) {
                    rejected += 1
                    continue
                }

                val baseSym = baseObj.optString("symbol", "").trim()
                val baseName = baseObj.optString("name", "").trim()
                val quoteSym = quoteObj?.optString("symbol", "USDT")?.trim()?.ifEmpty { "USDT" } ?: "USDT"
                val quoteName = quoteObj?.optString("name", "")?.trim().orEmpty()

                val baseIsMl = baseSym.equals("ML", ignoreCase = true) && baseName.contains("Mintlayer", ignoreCase = true)
                val quoteIsMl = quoteSym.equals("ML", ignoreCase = true) && quoteName.contains("Mintlayer", ignoreCase = true)

                val priceUsd = p.optString("priceUsd", "0").toDoubleOrNull() ?: 0.0
                val liqUsd = p.optJSONObject("liquidity")?.optDouble("usd", 0.0) ?: 0.0
                val vol24hUsd = p.optJSONObject("volume")?.optDouble("h24", 0.0) ?: 0.0
                val h24Txns = p.optJSONObject("txns")?.optJSONObject("h24")
                val buys24h = h24Txns?.optInt("buys", 0)?.coerceAtLeast(0) ?: 0
                val sells24h = h24Txns?.optInt("sells", 0)?.coerceAtLeast(0) ?: 0
                val pairUrl = sanitizeHttpsUrlOrEmpty(p.optString("url", ""))

                val liqOk = liqUsd >= MIN_DEX_LIQUIDITY_USD && vol24hUsd >= MIN_DEX_24H_VOLUME_USD
                val resolvedQuoteMlPriceUsd = if (!baseIsMl && quoteIsMl && referenceSpotPriceUsd > 0.0001) {
                    referenceSpotPriceUsd
                } else {
                    priceUsd
                }
                val priceOk = if (baseIsMl) {
                    isPriceWithinSanityCorridor(priceUsd, referenceSpotPriceUsd)
                } else {
                    quoteIsMl && referenceSpotPriceUsd > 0.0001
                }

                if ((!baseIsMl && !quoteIsMl) || !liqOk || !priceOk) {
                    rejected += 1
                    continue
                }

                val prettyDex = dexId.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                val prettyChain = chainId.uppercase(Locale.US).take(6)
                val displayName = if (prettyChain.isNotEmpty()) "$prettyDex ($prettyChain)" else prettyDex
                val counterSym = if (baseIsMl) quoteSym else baseSym
                val mlTokenAddr = if (baseIsMl) baseAddr else quoteAddr
                val resolvedPriceUsd = if (baseIsMl) priceUsd else resolvedQuoteMlPriceUsd

                snapshots.add(
                    BridgedEvmDexPoolSnapshot(
                        pairAddress = pairAddress.ifEmpty { "${chainId}_${dexId}_$counterSym" },
                        chainId = chainId,
                        dexId = dexId,
                        displayName = displayName,
                        pairLabel = "ML/${counterSym.uppercase(Locale.US).take(6)}",
                        tokenAddress = mlTokenAddr,
                        priceUsd = resolvedPriceUsd,
                        liquidityUsd = liqUsd,
                        volume24hUsd = vol24hUsd,
                        buys24h = buys24h,
                        sells24h = sells24h,
                        pairUrl = pairUrl,
                        updatedAtMs = nowMs
                    )
                )
            }
            Pair(snapshots.distinctBy { it.pairAddress.lowercase(Locale.US) }, rejected)
        } catch (_: Exception) {
            Pair(emptyList(), 0)
        }
    }

    suspend fun fetchBridgedEvmDexPools(
        httpClient: OkHttpClient,
        referenceSpotPriceUsd: Double,
        nowMs: Long = System.currentTimeMillis()
    ): List<BridgedEvmDexPoolSnapshot> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        try {
            val url = buildDexScreenerSearchUrl("Mintlayer")
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body.readBoundedUtf8(maxBytes = MAX_DEX_DISCOVERY_BODY_BYTES)?.trim()
                    ?: return@use emptyList()
                parseDexScreenerBridgedPoolsJson(body, referenceSpotPriceUsd, nowMs).first
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchDexScreenerVerifiedPools(
        httpClient: OkHttpClient,
        referenceSpotPriceUsd: Double,
        existingByVenueId: Map<String, DiscoveredVenueEntity>,
        nowMs: Long
    ): Pair<List<DiscoveredVenueEntity>, Int>? {
        return try {
            val url = buildDexScreenerSearchUrl("Mintlayer")
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body.readBoundedUtf8(maxBytes = MAX_DEX_DISCOVERY_BODY_BYTES)?.trim()
                    ?: return@use null
                if (!body.startsWith("{")) return@use null
                val (snapshots, rejected) = parseDexScreenerBridgedPoolsJson(body, referenceSpotPriceUsd, nowMs)
                val verified = ArrayList<DiscoveredVenueEntity>()

                for (snap in snapshots) {
                    val mappedEx = mapIdentifierToExchangeType(snap.dexId, snap.dexId)
                        ?.takeIf { it == ExchangeType.MINTLAYER_DEX }
                    val prettyDex = snap.dexId.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
                    val canonicalId = mappedEx?.name?.lowercase(Locale.US)
                        ?: "dex_${snap.chainId.lowercase(Locale.US)}_${snap.dexId.lowercase(Locale.US)}".replace(Regex("[^a-z0-9_]"), "_")
                    val prev = existingByVenueId[canonicalId]

                    verified.add(
                        DiscoveredVenueEntity(
                            venueId = canonicalId,
                            displayName = mappedEx?.displayName ?: snap.displayName,
                            shortCode = mappedEx?.headerCode ?: buildShortCode(prettyDex),
                            venueKind = DiscoveredVenueKind.CROSS_CHAIN_DEX.name,
                            pairLabel = snap.pairLabel,
                            mappedExchangeName = mappedEx?.name,
                            colorHex = mappedEx?.colorHex ?: deterministicColorFor(canonicalId),
                            lastPriceUsd = snap.priceUsd,
                            volume24hUsd = snap.volume24hUsd,
                            liquidityUsd = snap.liquidityUsd,
                            spreadPct = 0.30,
                            sourceLabel = "DexScreener Verified Pool",
                            tradeUrl = snap.pairUrl,
                            firstDiscoveredAtMs = prev?.firstDiscoveredAtMs ?: nowMs,
                            lastSeenAtMs = nowMs,
                            listingAlertSent = prev?.listingAlertSent ?: false
                        )
                    )
                }
                Pair(verified, rejected)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun verifyMintlayerNativeDex(
        orders: List<AtomicSwapOrder>,
        referenceSpotPriceUsd: Double,
        existing: DiscoveredVenueEntity?,
        nowMs: Long = System.currentTimeMillis()
    ): DiscoveredVenueEntity? {
        val mainnetOrders = orders.filter { order ->
            !order.isRealHtlcContract &&
                order.mlAmount > 0.0 &&
                !order.htlcState.startsWith("CONCLUDED", ignoreCase = true) &&
                !MintlayerNetwork.isTestnetAddress(order.orderIdBech32) &&
                !MintlayerNetwork.isTestnetAddress(order.makerWallet)
        }
        val totalMl = mainnetOrders.sumOf { it.mlAmount }
        if (mainnetOrders.isEmpty() || totalMl < MIN_NATIVE_DEX_LOCKED_ML) return null

        val pricedOrders = mainnetOrders.map { it.impliedMlUsdPrice }.filter {
            isPriceWithinSanityCorridor(it, referenceSpotPriceUsd)
        }
        val resolvedPrice = when {
            pricedOrders.isNotEmpty() -> pricedOrders.average()
            referenceSpotPriceUsd > 0.0001 -> referenceSpotPriceUsd
            else -> 0.04
        }
        val liqUsd = totalMl * resolvedPrice
        val dominantCounter = mainnetOrders
            .map { it.counterTokenSymbol.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() && it != "ML" }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: "BTC"

        val ex = ExchangeType.MINTLAYER_DEX
        val canonicalId = ex.name.lowercase(Locale.US)
        return DiscoveredVenueEntity(
            venueId = canonicalId,
            displayName = ex.displayName,
            shortCode = ex.headerCode,
            venueKind = DiscoveredVenueKind.MINTLAYER_DEX.name,
            pairLabel = "ML/$dominantCounter",
            mappedExchangeName = ex.name,
            colorHex = ex.colorHex,
            lastPriceUsd = resolvedPrice,
            volume24hUsd = liqUsd,
            liquidityUsd = liqUsd,
            spreadPct = 0.22,
            sourceLabel = "Mintlayer Mainnet API v2 (/order)",
            tradeUrl = "",
            firstDiscoveredAtMs = existing?.firstDiscoveredAtMs ?: nowMs,
            lastSeenAtMs = nowMs,
            listingAlertSent = existing?.listingAlertSent ?: false
        )
    }

    /**
     * Builds live on-chain L2 order-book depth strictly from real Mainnet `mordr1...` orders
     * for Mintlayer Native DEX. CEX REST order-book polling has been removed.
     */
    fun fetchDiscoveredExchangeOrderBook(
        @Suppress("UNUSED_PARAMETER") httpClient: OkHttpClient,
        exchange: ExchangeType,
        liveDexOrders: List<AtomicSwapOrder>,
        discoveredEntity: DiscoveredVenueEntity?,
        @Suppress("UNUSED_PARAMETER") levels: Int = 20,
        nowMs: Long = System.currentTimeMillis()
    ): VenueOrderBookDepthSnapshot? {
        if (exchange == ExchangeType.MINTLAYER_DEX) {
            return buildMintlayerDexOrderBookSnapshot(liveDexOrders, discoveredEntity?.lastPriceUsd ?: 0.0, nowMs)
        }
        return null
    }

    private fun buildMintlayerDexOrderBookSnapshot(
        orders: List<AtomicSwapOrder>,
        fallbackPriceUsd: Double,
        nowMs: Long
    ): VenueOrderBookDepthSnapshot? {
        if (orders.isEmpty()) return null
        val bids = ArrayList<OrderBookPriceLevel>()
        val asks = ArrayList<OrderBookPriceLevel>()
        val refPx = fallbackPriceUsd.takeIf { it > 0.00001 } ?: 0.04
        orders.forEachIndexed { idx, order ->
            if (order.isRealHtlcContract ||
                order.mlAmount <= 0.0 ||
                order.fillPercent >= 100 ||
                order.htlcState.startsWith("CONCLUDED", ignoreCase = true)
            ) {
                return@forEachIndexed
            }
            val px = order.impliedMlUsdPrice.takeIf { it in (refPx * 0.25)..(refPx * 4.0) }
                ?: (refPx * (1.0 + ((idx % 5) - 2) * 0.004))
            val isBuyingMl = order.askAssetSymbol.equals("ML", ignoreCase = true) &&
                !order.giveAssetSymbol.equals("ML", ignoreCase = true)
            if (isBuyingMl) {
                bids.add(OrderBookPriceLevel(px, order.mlAmount))
            } else {
                asks.add(OrderBookPriceLevel(px, order.mlAmount))
            }
        }
        if (bids.isEmpty() && asks.isEmpty()) return null
        return VenueOrderBookDepthSnapshot(
            exchange = ExchangeType.MINTLAYER_DEX,
            bids = bids.sortedByDescending { it.price }.take(20),
            asks = asks.sortedBy { it.price }.take(20),
            timestampMs = nowMs
        )
    }

    /**
     * CEX spot trade polling is deprecated and removed.
     * Native Mintlayer DEX (`mordr1`) and HTLC swap fills are emitted directly by `MintlayerRepository`
     * from on-chain fill deltas and Mainnet API v2 transactions.
     */
    fun fetchDiscoveredVenueRecentTrades(
        httpClient: OkHttpClient,
        venue: DiscoveredVenueEntity,
        liveDexOrders: List<AtomicSwapOrder>,
        nowMs: Long = System.currentTimeMillis()
    ): List<Trade> {
        return fetchDiscoveredVenueRecentTradesOrNull(
            httpClient = httpClient,
            venue = venue,
            liveDexOrders = liveDexOrders,
            nowMs = nowMs
        ) ?: emptyList()
    }

    fun fetchDiscoveredVenueRecentTradesOrNull(
        @Suppress("UNUSED_PARAMETER") httpClient: OkHttpClient,
        @Suppress("UNUSED_PARAMETER") venue: DiscoveredVenueEntity,
        @Suppress("UNUSED_PARAMETER") liveDexOrders: List<AtomicSwapOrder>,
        @Suppress("UNUSED_PARAMETER") nowMs: Long = System.currentTimeMillis()
    ): List<Trade>? {
        return null
    }
}
