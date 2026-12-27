package com.example.util

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import com.example.poolops.PoolOpsTransportGuard
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Contract for bounded in-memory caches that can silently shed cold entries under heap pressure.
 */
interface TrimmableCache {
    val size: Int
    fun isEmpty(): Boolean = size == 0
    fun isNotEmpty(): Boolean = size > 0
    fun trimToFraction(keepFraction: Float)
    fun clear()
}

/**
 * Thread-safe, access-ordered Least-Recently-Used (LRU) map with deterministic upper size bounds
 * and automatic registration with [MemoryGuardRegistry] for silent low-memory auto-trimming.
 */
class BoundedLruMap<K : Any, V : Any>(
    val maxEntries: Int,
    registerWithMemoryGuard: Boolean = true
) : TrimmableCache {
    private val safeMax = maxEntries.coerceAtLeast(4)
    private val lock = Any()
    private val delegate = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
            return size > safeMax
        }
    }

    init {
        if (registerWithMemoryGuard) {
            MemoryGuardRegistry.register(this)
        }
    }

    override val size: Int
        get() = synchronized(lock) { delegate.size }

    operator fun get(key: K): V? = synchronized(lock) { delegate[key] }

    operator fun set(key: K, value: V) {
        synchronized(lock) {
            delegate[key] = value
        }
    }

    fun put(key: K, value: V): V? = synchronized(lock) { delegate.put(key, value) }

    fun remove(key: K): V? = synchronized(lock) { delegate.remove(key) }

    fun containsKey(key: K): Boolean = synchronized(lock) { delegate.containsKey(key) }

    fun getOrPut(key: K, defaultValue: () -> V): V {
        synchronized(lock) {
            delegate[key]?.let { return it }
        }
        val computed = defaultValue()
        synchronized(lock) {
            val existing = delegate[key]
            if (existing != null) return existing
            delegate[key] = computed
            return computed
        }
    }

    fun computeIfPresent(key: K, remappingFunction: (K, V) -> V?): V? {
        synchronized(lock) {
            val current = delegate[key] ?: return null
            val updated = remappingFunction(key, current)
            if (updated == null) {
                delegate.remove(key)
            } else {
                delegate[key] = updated
            }
            return updated
        }
    }

    fun keysSnapshot(): List<K> = synchronized(lock) { ArrayList(delegate.keys) }

    fun valuesSnapshot(): List<V> = synchronized(lock) { ArrayList(delegate.values) }

    fun snapshotHashMap(): HashMap<K, V> = synchronized(lock) { HashMap(delegate) }

    override fun clear() {
        synchronized(lock) {
            delegate.clear()
        }
    }

    override fun trimToFraction(keepFraction: Float) {
        val targetSize = (safeMax * keepFraction.coerceIn(0f, 1f)).toInt().coerceAtLeast(0)
        synchronized(lock) {
            if (delegate.size <= targetSize) return
            val iterator = delegate.entries.iterator()
            while (delegate.size > targetSize && iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }
}

/**
 * Thread-safe, access-ordered Least-Recently-Used (LRU) set with deterministic upper bounds
 * and automatic registration with [MemoryGuardRegistry].
 */
class BoundedLruSet<E : Any>(
    val maxEntries: Int,
    registerWithMemoryGuard: Boolean = true
) : TrimmableCache {
    private val map = BoundedLruMap<E, Boolean>(
        maxEntries = maxEntries,
        registerWithMemoryGuard = false
    )

    init {
        if (registerWithMemoryGuard) {
            MemoryGuardRegistry.register(this)
        }
    }

    override val size: Int
        get() = map.size

    fun add(element: E): Boolean {
        val existed = map.put(element, true) != null
        return !existed
    }

    fun addAll(elements: Collection<E>) {
        elements.forEach { map[it] = true }
    }

    operator fun contains(element: E): Boolean = map.get(element) != null

    fun remove(element: E): Boolean = map.remove(element) != null

    override fun clear() {
        map.clear()
    }

    override fun trimToFraction(keepFraction: Float) {
        map.trimToFraction(keepFraction)
    }
}

/**
 * Global silent memory pressure coordinator.
 * Listens to Android OS [ComponentCallbacks2] trim signals and proactive JVM heap headroom checks,
 * evicting cold LRU cache entries silently without interrupting live streams or showing UI toasts.
 */
object MemoryGuardRegistry {
    private val caches = CopyOnWriteArrayList<WeakReference<TrimmableCache>>()
    @Volatile
    private var installedAppContextRef: WeakReference<Context>? = null
    private val lastAutoTrimTimestampMs = AtomicLong(0L)
    private val silentTrimEventsCount = AtomicLong(0L)

    val totalSilentTrims: Long
        get() = silentTrimEventsCount.get()

    fun register(cache: TrimmableCache) {
        purgeClearedReferences()
        caches.add(WeakReference(cache))
    }

    private fun purgeClearedReferences() {
        val stale = caches.filter { it.get() == null }
        if (stale.isNotEmpty()) {
            caches.removeAll(stale.toSet())
        }
    }

    fun trimAllSilently(keepFraction: Float) {
        val clamped = keepFraction.coerceIn(0f, 1f)
        val iterator = caches.iterator()
        val deadRefs = ArrayList<WeakReference<TrimmableCache>>()
        while (iterator.hasNext()) {
            val ref = iterator.next()
            val cache = ref.get()
            if (cache == null) {
                deadRefs.add(ref)
            } else {
                runCatching { cache.trimToFraction(clamped) }
            }
        }
        if (deadRefs.isNotEmpty()) {
            caches.removeAll(deadRefs.toSet())
        }
        silentTrimEventsCount.incrementAndGet()
    }

    /**
     * Proactively checks JVM heap utilization against [Runtime.maxMemory] and silently trims cold
     * caches before memory pressure can stall the main thread or starve native finalizers.
     */
    fun checkHeapAndAutoTrimIfNeeded(
        highWaterFraction: Float = 0.75f,
        criticalFraction: Float = 0.86f
    ): Boolean {
        val rt = Runtime.getRuntime()
        val maxMem = rt.maxMemory().coerceAtLeast(1L)
        val usedMem = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        val usedFraction = usedMem.toFloat() / maxMem.toFloat()
        val now = System.currentTimeMillis()

        return when {
            usedFraction >= criticalFraction -> {
                lastAutoTrimTimestampMs.set(now)
                trimAllSilently(keepFraction = 0.25f)
                true
            }
            usedFraction >= highWaterFraction && (now - lastAutoTrimTimestampMs.get()) >= 4_000L -> {
                lastAutoTrimTimestampMs.set(now)
                trimAllSilently(keepFraction = 0.50f)
                true
            }
            else -> false
        }
    }

    fun installComponentCallbacks(context: Context) {
        val appContext = context.applicationContext ?: return
        synchronized(this) {
            if (installedAppContextRef?.get() === appContext) return
            installedAppContextRef = WeakReference(appContext)
        }
        appContext.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                @Suppress("DEPRECATION")
                val keepFraction = when {
                    level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> 0.20f
                    level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                        level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> 0.45f
                    level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                        level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> 0.65f
                    else -> return
                }
                trimAllSilently(keepFraction)
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            override fun onLowMemory() {
                trimAllSilently(keepFraction = 0.20f)
            }
        })
    }
}

/**
 * Shared HTTP connection pool, bounded request dispatcher, and safe bounded UTF-8 body reader
 * preventing thread proliferation and unbounded multi-megabyte payload spikes.
 */
object SharedNetworkPool {
    const val DEFAULT_MAX_BODY_BYTES: Int = 2 * 1024 * 1024 // 2 MB ceiling per response

    val sharedConnectionPool = ConnectionPool(
        maxIdleConnections = 16,
        keepAliveDuration = 180L,
        timeUnit = TimeUnit.SECONDS
    )

    val sharedDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 48
        maxRequestsPerHost = 12
    }

    // Isolated dispatcher for background telemetry sweeps so /chain/tip & /order polling
    // never starve interactive HD wallet sync (and vice versa).
    val backgroundTelemetryDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 24
        maxRequestsPerHost = 6
    }

    // Dedicated HTTP/1.1 connection pool + dispatcher for long-lived SSE (/api/v2/stream)
    // so persistent event streams never coalesce onto or stall HTTP/2 REST sockets.
    val sseStreamDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 6
        maxRequestsPerHost = 2
    }

    val sseConnectionPool = ConnectionPool(
        maxIdleConnections = 4,
        keepAliveDuration = 60L,
        timeUnit = TimeUnit.SECONDS
    )

    // Prefer IPv4 records first on dual-stack/ULA Wi-Fi routers while keeping IPv6 intact as fallback.
    val ipv4PreferredDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).sortedBy { it is Inet6Address }
    }

    // SSRF-hardened DNS resolver for untrusted off-chain URLs (e.g., MLS-01 token icons/metadata):
    // rejects localhost, RFC1918 LAN, Tailscale CGNAT/.ts.net, link-local, ULA, and multicast targets.
    val publicOnlyDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val cleanHost = hostname.trim()
            if (cleanHost.isBlank() || PoolOpsTransportGuard.isPrivateOrTailscaleHost(cleanHost)) {
                throw UnknownHostException("Blocked non-public host: $cleanHost")
            }
            val resolved = Dns.SYSTEM.lookup(cleanHost)
            val publicOnly = resolved.filter { addr ->
                !addr.isAnyLocalAddress &&
                    !addr.isLoopbackAddress &&
                    !addr.isLinkLocalAddress &&
                    !addr.isSiteLocalAddress &&
                    !addr.isMulticastAddress &&
                    !PoolOpsTransportGuard.isPrivateOrTailscaleHost(addr.hostAddress.orEmpty())
            }.sortedBy { it is Inet6Address }
            if (publicOnly.isEmpty()) {
                throw UnknownHostException("Host resolved only to non-public IP: $cleanHost")
            }
            return publicOnly
        }
    }

    // Unconditionally blocks all cleartext http:// traffic (public internet, RFC1918 LAN,
    // Tailscale, and loopback). All endpoints including ML-PoolOps Companion require HTTPS (TLS).
    val publicCleartextBlockerInterceptor: Interceptor = Interceptor { chain ->
        val request = chain.request()
        val url = request.url
        if (!url.scheme.equals("https", ignoreCase = true)) {
            throw IOException(
                "Cleartext HTTP blocked for host '${url.host}'. Mintlayer AIO strictly requires HTTPS (TLS)."
            )
        }
        chain.proceed(request)
    }

    // Enforce TLS 1.2/1.3 only (matching network_security_config.xml); do not permit legacy TLS 1.0/1.1.
    val tlsOnlyConnectionSpecs: List<ConnectionSpec> = listOf(
        ConnectionSpec.MODERN_TLS
    )

    val baseHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(sharedDispatcher)
            .connectionPool(sharedConnectionPool)
            .dns(ipv4PreferredDns)
            .connectionSpecs(tlsOnlyConnectionSpecs)
            .followSslRedirects(false)
            .addInterceptor(publicCleartextBlockerInterceptor)
            .addNetworkInterceptor(publicCleartextBlockerInterceptor)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectTimeout(10L, TimeUnit.SECONDS)
            .readTimeout(25L, TimeUnit.SECONDS)
            .writeTimeout(12L, TimeUnit.SECONDS)
            .pingInterval(20L, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

/**
 * Null-safe Android `org.json.JSONObject` string reader: prevents Android's `optString()` from
 * converting JSON `null` (`JSONObject.NULL`) into the literal 4-character string `"null"`.
 */
fun JSONObject.optCleanString(key: String, fallback: String = ""): String {
    if (!has(key) || isNull(key)) return fallback
    val raw = optString(key, "").trim()
    return if (raw.isEmpty() || raw.equals("null", ignoreCase = true)) fallback else raw
}

/**
 * Safely reads up to [maxBytes] of UTF-8 text from an OkHttp [ResponseBody] without allocating
 * unbounded multi-megabyte buffers on anomalous upstream payloads.
 */
fun ResponseBody?.readBoundedUtf8(maxBytes: Int = SharedNetworkPool.DEFAULT_MAX_BODY_BYTES): String? {
    if (this == null) return null
    val src = source()
    src.request(maxBytes.toLong() + 1L)
    val available = src.buffer.size
    if (available > maxBytes.toLong()) {
        return src.buffer.readString(maxBytes.toLong(), StandardCharsets.UTF_8)
    }
    return src.readString(StandardCharsets.UTF_8)
}

/**
 * Strips heavy witness signatures, scripts, Merkle proofs, and unused metadata from raw
 * `/api/v2/transaction/{id}` JSON, retaining only the minimal fields required for deterministic
 * Mojito HD clustering and UTXO/delegation/DEX coin-flow accounting.
 */
fun compactMintlayerTransactionJson(raw: JSONObject): JSONObject {
    val out = JSONObject()
    val id = raw.optCleanString("id").ifEmpty { raw.optCleanString("tx_id") }
    if (id.isNotEmpty()) out.put("id", id)
    if (raw.has("confirmations") && !raw.isNull("confirmations")) out.put("confirmations", raw.opt("confirmations"))
    if (raw.has("block_height") && !raw.isNull("block_height")) out.put("block_height", raw.opt("block_height"))
    putIfNonEmpty(out, "block_id", raw.optCleanString("block_id"))
    raw.opt("timestamp")?.takeIf { it != JSONObject.NULL }?.let { out.put("timestamp", it) }
    raw.opt("block_timestamp")?.takeIf { it != JSONObject.NULL }?.let { out.put("block_timestamp", it) }
    compactAmountJson(raw.optJSONObject("fee"))?.let { out.put("fee", it) }

    val rawInputs = raw.optJSONArray("inputs")
    if (rawInputs != null) {
        val compactInputs = JSONArray()
        for (i in 0 until rawInputs.length()) {
            val inItem = rawInputs.optJSONObject(i) ?: continue
            val cIn = JSONObject()
            inItem.optJSONObject("input")?.let { inRef ->
                val cInRef = JSONObject()
                putIfNonEmpty(cInRef, "source_id", inRef.optCleanString("source_id"))
                putIfNonEmpty(cInRef, "source_type", inRef.optCleanString("source_type"))
                if (inRef.has("index") && !inRef.isNull("index")) cInRef.put("index", inRef.opt("index"))
                compactAccountMetaJson(inRef)?.let { meta ->
                    val keys = meta.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (!cInRef.has(k)) cInRef.put(k, meta.get(k))
                    }
                }
                if (cInRef.length() > 0) cIn.put("input", cInRef)
            }
            val utxoObj = inItem.optJSONObject("utxo")
            if (utxoObj != null) {
                val cUtxo = JSONObject()
                putIfNonEmpty(cUtxo, "type", utxoObj.optCleanString("type"))
                putIfNonEmpty(cUtxo, "destination", utxoObj.optCleanString("destination"))
                putIfNonEmpty(cUtxo, "spend_destination", utxoObj.optCleanString("spend_destination"))
                putIfNonEmpty(cUtxo, "decommission_destination", utxoObj.optCleanString("decommission_destination"))
                putIfNonEmpty(cUtxo, "decommission_key", utxoObj.optCleanString("decommission_key"))
                putIfNonEmpty(cUtxo, "delegation_id", utxoObj.optCleanString("delegation_id"))
                putIfNonEmpty(cUtxo, "pool_id", utxoObj.optCleanString("pool_id"))
                putIfNonEmpty(cUtxo, "order_id", utxoObj.optCleanString("order_id"))
                putIfNonEmpty(cUtxo, "token_id", utxoObj.optCleanString("token_id"))
                compactValueJson(utxoObj.optJSONObject("value"))?.let { cUtxo.put("value", it) }
                compactAmountJson(utxoObj.optJSONObject("amount"))?.let { cUtxo.put("amount", it) }
                utxoObj.optJSONObject("data")?.let { dataObj ->
                    val cData = JSONObject()
                    putIfNonEmpty(cData, "pool_id", dataObj.optCleanString("pool_id"))
                    putIfNonEmpty(cData, "decommission_key", dataObj.optCleanString("decommission_key"))
                    putIfNonEmpty(cData, "decommission_destination", dataObj.optCleanString("decommission_destination"))
                    compactAmountJson(dataObj.optJSONObject("amount"))?.let { cData.put("amount", it) }
                    compactAmountJson(dataObj.optJSONObject("pledge"))?.let { cData.put("pledge", it) }
                    if (cData.length() > 0) cUtxo.put("data", cData)
                }
                utxoObj.optJSONObject("htlc")?.let { htlcObj ->
                    val cHtlc = JSONObject()
                    putIfNonEmpty(cHtlc, "spend_key", htlcObj.optCleanString("spend_key"))
                    putIfNonEmpty(cHtlc, "refund_key", htlcObj.optCleanString("refund_key"))
                    htlcObj.optJSONObject("secret_hash")?.let { sh ->
                        val cSh = JSONObject()
                        putIfNonEmpty(cSh, "hex", sh.optCleanString("hex"))
                        if (cSh.length() > 0) cHtlc.put("secret_hash", cSh)
                    }
                    if (cHtlc.length() > 0) cUtxo.put("htlc", cHtlc)
                }
                cIn.put("utxo", cUtxo)
            } else {
                putIfNonEmpty(cIn, "account_type", inItem.optCleanString("account_type"))
                putIfNonEmpty(cIn, "input_type", inItem.optCleanString("input_type"))
                putIfNonEmpty(cIn, "type", inItem.optCleanString("type"))
                putIfNonEmpty(cIn, "command", inItem.optCleanString("command"))
                putIfNonEmpty(cIn, "command_type", inItem.optCleanString("command_type"))
                putIfNonEmpty(cIn, "delegation_id", inItem.optCleanString("delegation_id"))
                putIfNonEmpty(cIn, "pool_id", inItem.optCleanString("pool_id"))
                putIfNonEmpty(cIn, "order_id", inItem.optCleanString("order_id"))
                putIfNonEmpty(cIn, "destination", inItem.optCleanString("destination"))
                putIfNonEmpty(cIn, "authority", inItem.optCleanString("authority"))
                compactAmountJson(inItem.optJSONObject("amount"))?.let { cIn.put("amount", it) }
                compactValueJson(inItem.optJSONObject("fill"))?.let { cIn.put("fill", it) }
                compactAccountMetaJson(inItem.optJSONObject("account"))?.let { cIn.put("account", it) }
                compactAccountMetaJson(inItem.optJSONObject("account_spending"))?.let { cIn.put("account_spending", it) }
            }
            compactInputs.put(cIn)
        }
        out.put("inputs", compactInputs)
    }

    val rawOutputs = raw.optJSONArray("outputs")
    if (rawOutputs != null) {
        val compactOutputs = JSONArray()
        for (i in 0 until rawOutputs.length()) {
            val outObj = rawOutputs.optJSONObject(i) ?: continue
            val cOut = JSONObject()
            val outType = outObj.optCleanString("type")
            putIfNonEmpty(cOut, "type", outType)
            putIfNonEmpty(cOut, "destination", outObj.optCleanString("destination"))
            putIfNonEmpty(cOut, "spend_destination", outObj.optCleanString("spend_destination"))
            putIfNonEmpty(cOut, "conclude_destination", outObj.optCleanString("conclude_destination"))
            putIfNonEmpty(cOut, "conclude_key", outObj.optCleanString("conclude_key"))
            putIfNonEmpty(cOut, "decommission_key", outObj.optCleanString("decommission_key"))
            putIfNonEmpty(cOut, "decommission_destination", outObj.optCleanString("decommission_destination"))
            putIfNonEmpty(cOut, "delegation_id", outObj.optCleanString("delegation_id"))
            putIfNonEmpty(cOut, "pool_id", outObj.optCleanString("pool_id"))
            putIfNonEmpty(cOut, "order_id", outObj.optCleanString("order_id"))
            putIfNonEmpty(cOut, "token_id", outObj.optCleanString("token_id"))
            compactValueJson(outObj.optJSONObject("value"))?.let { cOut.put("value", it) }
            compactAmountJson(outObj.optJSONObject("amount"))?.let { cOut.put("amount", it) }
            compactValueJson(outObj.optJSONObject("give"))?.let { cOut.put("give", it) }
            compactValueJson(outObj.optJSONObject("give_value"))?.let { cOut.put("give_value", it) }
            compactValueJson(outObj.optJSONObject("ask"))?.let { cOut.put("ask", it) }
            compactValueJson(outObj.optJSONObject("fill"))?.let { cOut.put("fill", it) }
            val rawData = outObj.opt("data")
            if (rawData is JSONObject) {
                val cData = JSONObject()
                putIfNonEmpty(cData, "decommission_key", rawData.optCleanString("decommission_key"))
                putIfNonEmpty(cData, "decommission_destination", rawData.optCleanString("decommission_destination"))
                putIfNonEmpty(cData, "conclude_destination", rawData.optCleanString("conclude_destination"))
                putIfNonEmpty(cData, "conclude_key", rawData.optCleanString("conclude_key"))
                putIfNonEmpty(cData, "staker", rawData.optCleanString("staker"))
                putIfNonEmpty(cData, "order_id", rawData.optCleanString("order_id"))
                putIfNonEmpty(cData, "token_id", rawData.optCleanString("token_id"))
                compactAmountJson(rawData.optJSONObject("amount"))?.let { cData.put("amount", it) }
                compactAmountJson(rawData.optJSONObject("pledge"))?.let { cData.put("pledge", it) }
                compactValueJson(rawData.optJSONObject("give"))?.let { cData.put("give", it) }
                compactValueJson(rawData.optJSONObject("give_value"))?.let { cData.put("give_value", it) }
                compactValueJson(rawData.optJSONObject("give_balance"))?.let { cData.put("give_balance", it) }
                compactValueJson(rawData.optJSONObject("ask"))?.let { cData.put("ask", it) }
                if (cData.length() > 0) cOut.put("data", cData)
            } else if (rawData is String && rawData.isNotEmpty() && !rawData.equals("null", ignoreCase = true)) {
                cOut.put("data", rawData.take(1_024))
            }
            outObj.optJSONObject("htlc")?.let { htlcObj ->
                val cHtlc = JSONObject()
                putIfNonEmpty(cHtlc, "spend_key", htlcObj.optCleanString("spend_key"))
                putIfNonEmpty(cHtlc, "refund_key", htlcObj.optCleanString("refund_key"))
                compactLockJson(htlcObj.optJSONObject("refund_timelock"))?.let { cHtlc.put("refund_timelock", it) }
                htlcObj.optJSONObject("secret_hash")?.let { sh ->
                    val cSh = JSONObject()
                    putIfNonEmpty(cSh, "hex", sh.optCleanString("hex"))
                    if (cSh.length() > 0) cHtlc.put("secret_hash", cSh)
                }
                if (cHtlc.length() > 0) cOut.put("htlc", cHtlc)
            }
            compactLockJson(outObj.optJSONObject("lock"))?.let { cOut.put("lock", it) }
            compactLockJson(outObj.optJSONObject("time_lock"))?.let { cOut.put("time_lock", it) }
            compactLockJson(outObj.optJSONObject("timelock"))?.let { cOut.put("timelock", it) }
            compactOutputs.put(cOut)
        }
        out.put("outputs", compactOutputs)
    }

    return out
}

private fun putIfNonEmpty(target: JSONObject, key: String, value: String) {
    val clean = value.trim()
    if (clean.isNotEmpty() && !clean.equals("null", ignoreCase = true)) {
        target.put(key, clean)
    }
}

private fun compactAmountJson(amountObj: JSONObject?): JSONObject? {
    if (amountObj == null) return null
    val cAmt = JSONObject()
    putIfNonEmpty(cAmt, "atoms", amountObj.optCleanString("atoms"))
    putIfNonEmpty(cAmt, "decimal", amountObj.optCleanString("decimal"))
    return if (cAmt.length() > 0) cAmt else null
}

private fun compactValueJson(valObj: JSONObject?): JSONObject? {
    if (valObj == null) return null
    val cVal = JSONObject()
    putIfNonEmpty(cVal, "type", valObj.optCleanString("type"))
    putIfNonEmpty(cVal, "token_id", valObj.optCleanString("token_id"))
    putIfNonEmpty(cVal, "atoms", valObj.optCleanString("atoms"))
    putIfNonEmpty(cVal, "decimal", valObj.optCleanString("decimal"))
    compactAmountJson(valObj.optJSONObject("amount"))?.let { cVal.put("amount", it) }
    return if (cVal.length() > 0) cVal else null
}

private fun compactAccountMetaJson(metaObj: JSONObject?, depth: Int = 0): JSONObject? {
    if (metaObj == null || depth > 3) return null
    val cMeta = JSONObject()
    putIfNonEmpty(cMeta, "account_type", metaObj.optCleanString("account_type"))
    putIfNonEmpty(cMeta, "input_type", metaObj.optCleanString("input_type"))
    putIfNonEmpty(cMeta, "type", metaObj.optCleanString("type"))
    val cmdVal = metaObj.opt("command")
    if (cmdVal is JSONObject) {
        compactAccountMetaJson(cmdVal, depth + 1)?.let { cMeta.put("command", it) }
    } else if (cmdVal is String) {
        putIfNonEmpty(cMeta, "command", cmdVal)
    }
    putIfNonEmpty(cMeta, "command_type", metaObj.optCleanString("command_type"))
    putIfNonEmpty(cMeta, "delegation_id", metaObj.optCleanString("delegation_id"))
    putIfNonEmpty(cMeta, "pool_id", metaObj.optCleanString("pool_id"))
    putIfNonEmpty(cMeta, "order_id", metaObj.optCleanString("order_id"))
    putIfNonEmpty(cMeta, "destination", metaObj.optCleanString("destination"))
    putIfNonEmpty(cMeta, "authority", metaObj.optCleanString("authority"))
    compactAmountJson(metaObj.optJSONObject("amount"))?.let { cMeta.put("amount", it) }
    compactValueJson(metaObj.optJSONObject("fill"))?.let { cMeta.put("fill", it) }
    compactAccountMetaJson(metaObj.optJSONObject("account"), depth + 1)?.let { cMeta.put("account", it) }
    compactAccountMetaJson(metaObj.optJSONObject("account_spending"), depth + 1)?.let { cMeta.put("account_spending", it) }
    compactAccountMetaJson(metaObj.optJSONObject("content"), depth + 1)?.let { cMeta.put("content", it) }
    return if (cMeta.length() > 0) cMeta else null
}

private fun compactLockJson(lockObj: JSONObject?, depth: Int = 0): JSONObject? {
    if (lockObj == null || depth > 3) return null
    val cLock = JSONObject()
    putIfNonEmpty(cLock, "type", lockObj.optCleanString("type"))
    val scalarOrNestedKeys = listOf(
        "content",
        "count",
        "block_count",
        "height",
        "seconds",
        "timestamp",
        "ForBlockCount",
        "UntilHeight",
        "ForSeconds",
        "UntilTime",
        "for_block_count",
        "until_height",
        "for_seconds",
        "until_time"
    )
    for (k in scalarOrNestedKeys) {
        if (!lockObj.has(k) || lockObj.isNull(k)) continue
        when (val raw = lockObj.opt(k)) {
            is Number -> cLock.put(k, raw)
            is String -> putIfNonEmpty(cLock, k, raw)
            is JSONObject -> compactLockJson(raw, depth + 1)?.let { cLock.put(k, it) }
        }
    }
    return if (cLock.length() > 0) cLock else null
}

private val SHORT_UTC_MONTHS = arrayOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
)

/**
 * Zero-SimpleDateFormat, zero-Date UTC timestamp formatter using deterministic civil-from-days integer math.
 * [mode]: 0 = "HH:mm", 1 = "MM/dd HH:mm", 2 = "MMM dd"
 */
fun formatUtcTimestampFast(timestampMs: Long, mode: Int): String {
    val totalSeconds = Math.floorDiv(timestampMs, 1000L)
    val secondsOfDay = Math.floorMod(totalSeconds, 86_400L).toInt()
    val hour = secondsOfDay / 3_600
    val minute = (secondsOfDay % 3_600) / 60

    if (mode == 0) {
        return buildString(5) {
            appendTwoDigits(hour)
            append(':')
            appendTwoDigits(minute)
        }
    }

    // Howard Hinnant's proleptic Gregorian civil_from_days algorithm (days since 1970-01-01 UTC)
    val z = Math.floorDiv(totalSeconds, 86_400L) + 719_468L
    val era = if (z >= 0L) z / 146_097L else (z - 146_096L) / 146_097L
    val doe = (z - era * 146_097L).toInt()
    val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val day = doy - (153 * mp + 2) / 5 + 1
    val month = mp + (if (mp < 10) 3 else -9) // 1..12

    return if (mode == 2) {
        val mName = SHORT_UTC_MONTHS[(month - 1).coerceIn(0, 11)]
        buildString(6) {
            append(mName)
            append(' ')
            appendTwoDigits(day)
        }
    } else {
        buildString(11) {
            appendTwoDigits(month)
            append('/')
            appendTwoDigits(day)
            append(' ')
            appendTwoDigits(hour)
            append(':')
            appendTwoDigits(minute)
        }
    }
}

private fun StringBuilder.appendTwoDigits(value: Int) {
    val v = value.coerceIn(0, 99)
    append(('0'.code + (v / 10)).toChar())
    append(('0'.code + (v % 10)).toChar())
}
